package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.CallPhase
import com.example.data.DuktoRuntimeHolder
import com.example.data.PacketLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground Service keeping the Dukto LAN/Wi-Fi Direct node listening on UDP/TCP 4644
 * while the app is minimized or closed, so peers can discover this device, send files/text,
 * or place incoming VoIP calls in the background.
 */
class DuktoBackgroundService : Service() {

  companion object {
    const val CHANNEL_ID_NODE = "dukto_background_node"
    const val CHANNEL_ID_ALERTS = "dukto_incoming_alerts"
    const val NOTIFICATION_ID_NODE = 4644
    const val NOTIFICATION_ID_CALL_ALERT = 4646
    const val NOTIFICATION_ID_TRANSFER_ALERT = 4647

    const val ACTION_START = "com.example.action.BG_START"
    const val ACTION_SCAN = "com.example.action.BG_SCAN"
    const val ACTION_STOP = "com.example.action.BG_STOP"
    const val ACTION_UPDATE_WIFILOCK = "com.example.action.BG_UPDATE_WIFILOCK"
    const val EXTRA_KEEP_WIFI_LOCK = "extra_keep_wifi_lock"

    fun start(context: Context, keepWifiLock: Boolean) {
      val intent =
        Intent(context, DuktoBackgroundService::class.java).apply {
          action = ACTION_START
          putExtra(EXTRA_KEEP_WIFI_LOCK, keepWifiLock)
        }
      runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          context.startForegroundService(intent)
        } else {
          context.startService(intent)
        }
      }
    }

    fun updateWifiLock(context: Context, keepWifiLock: Boolean) {
      val intent =
        Intent(context, DuktoBackgroundService::class.java).apply {
          action = ACTION_UPDATE_WIFILOCK
          putExtra(EXTRA_KEEP_WIFI_LOCK, keepWifiLock)
        }
      runCatching { context.startService(intent) }
    }

    fun stop(context: Context) {
      runCatching {
        context.stopService(Intent(context, DuktoBackgroundService::class.java))
      }
    }
  }

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var observerJob: Job? = null
  private var wifiLock: WifiManager.WifiLock? = null
  private var transferWakeLock: PowerManager.WakeLock? = null
  private var lastCallAlertId: Int = 0
  private var lastTransferPromptId: String = ""
  private var keepWifiLockEnabled: Boolean = true

  override fun onCreate() {
    super.onCreate()
    ensureChannels()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val engine = DuktoRuntimeHolder.getEngine(this)
    val store = DuktoRuntimeHolder.getSettingsStore(this)

    when (intent?.action) {
      ACTION_STOP -> {
        DuktoRuntimeHolder.setBackgroundRunning(false)
        serviceScope.launch {
          store.updateBackgroundMode(false)
          releaseLocks()
          stopForeground(STOP_FOREGROUND_REMOVE)
          stopSelf()
          DuktoRuntimeHolder.shutdownIfIdle()
        }
        return START_NOT_STICKY
      }

      ACTION_SCAN -> {
        engine.broadcastHello()
        return START_STICKY
      }

      ACTION_UPDATE_WIFILOCK -> {
        keepWifiLockEnabled = intent.getBooleanExtra(EXTRA_KEEP_WIFI_LOCK, true)
        applyWifiLock(keepWifiLockEnabled)
        return START_STICKY
      }
    }

    keepWifiLockEnabled = intent?.getBooleanExtra(EXTRA_KEEP_WIFI_LOCK, true) ?: true

    val initialNotif = buildNodeNotification(
      title = "Dukto Cyber · Node Active",
      text = "Listening for LAN, Wi-Fi Direct & VoIP in background",
    )

    val startedForeground = runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        startForeground(
          NOTIFICATION_ID_NODE,
          initialNotif,
          ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
      } else {
        startForeground(NOTIFICATION_ID_NODE, initialNotif)
      }
      true
    }.getOrElse {
      DuktoRuntimeHolder.setBackgroundRunning(false)
      stopSelf()
      false
    }

    if (!startedForeground) return START_NOT_STICKY

    DuktoRuntimeHolder.setBackgroundRunning(true)
    applyWifiLock(keepWifiLockEnabled)
    startEngineAndObserve()
    return START_STICKY
  }

  private fun startEngineAndObserve() {
    if (observerJob?.isActive == true) return

    val engine = DuktoRuntimeHolder.getEngine(this)
    val store = DuktoRuntimeHolder.getSettingsStore(this)

    observerJob = serviceScope.launch {
      // Ensure engine & security config are active even if OS restarted the service without UI
      runCatching {
        store.ensureMachineIdentity()
        val cfg = store.settingsFlow.first()
        val sec = store.securityStateFlow.first()
        val pass = if (sec.passwordConfigured) store.loadUnsealedPassphrase() else null
        keepWifiLockEnabled = cfg.backgroundKeepWifiLock
        applyWifiLock(keepWifiLockEnabled)
        engine.updateSecurityConfig(
          mode = sec.mode,
          machineId = sec.machineId,
          passphrase = pass,
          trustedMachineIds = sec.trustedMachines.mapTo(mutableSetOf()) { it.machineId },
        )
        engine.setAutoAccept(cfg.autoAcceptIncoming)
        engine.startOrRestart(cfg.nodeAlias, cfg.port)
        engine.log(PacketLevel.SYS, "BG", "Background node service active on port ${cfg.port}")
      }

      // Live notification updates + background alerts for incoming calls / transfers
      launch {
        combine(
          engine.nodeInfo,
          engine.peers,
          store.securityStateFlow,
          engine.transferProgress,
        ) { info, peers, sec, prog ->
          val statusPrefix =
            when {
              prog.active -> "Transferring ${prog.currentFileName}"
              info.udpListening && info.tcpListening -> "LIVE :${info.port}"
              else -> info.statusMessage
            }
          val peerText = if (peers.size == 1) "1 peer" else "${peers.size} peers"
          "Dukto Cyber · ${info.alias}" to "$statusPrefix · ${sec.mode.shortBadge} · $peerText"
        }.collect { (title, text) ->
          val mgr = getSystemService(NotificationManager::class.java)
          mgr?.notify(NOTIFICATION_ID_NODE, buildNodeNotification(title, text))
        }
      }

      // Keep CPU awake strictly during active transfers or active calls
      launch {
        combine(engine.transferProgress, engine.callState) { prog, call ->
          prog.active || call.isActive
        }.collect { busy ->
          if (busy) acquireTransferWakeLock() else releaseTransferWakeLock()
        }
      }

      // Heads-up notification when an incoming call arrives while UI is detached/backgrounded
      launch {
        engine.callState.collect { st ->
          if (st.phase == CallPhase.INCOMING_RINGING && st.callId != lastCallAlertId) {
            lastCallAlertId = st.callId
            if (!DuktoRuntimeHolder.isUiAttached()) {
              postIncomingCallAlert(st.peerName, st.peerIp, st.encrypted)
            }
          } else if (st.phase != CallPhase.INCOMING_RINGING) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.cancel(NOTIFICATION_ID_CALL_ALERT)
          }
        }
      }

      // Heads-up notification when an approval-gated transfer arrives while UI is backgrounded
      launch {
        engine.incomingPrompt.collect { prompt ->
          if (prompt != null && prompt.id != lastTransferPromptId) {
            lastTransferPromptId = prompt.id
            if (!DuktoRuntimeHolder.isUiAttached()) {
              postIncomingTransferAlert(prompt.peerName, prompt.firstItemName, prompt.itemCount)
            }
          } else if (prompt == null) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.cancel(NOTIFICATION_ID_TRANSFER_ALERT)
          }
        }
      }
    }
  }

  private fun applyWifiLock(enabled: Boolean) {
    if (!enabled) {
      runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
      return
    }
    runCatching {
      val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
      if (wifiLock == null) {
        val mode =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
          } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
          }
        wifiLock = wm.createWifiLock(mode, "dukto_cyber_bg_wifi").apply {
          setReferenceCounted(false)
        }
      }
      wifiLock?.takeIf { !it.isHeld }?.acquire()
    }
  }

  private fun acquireTransferWakeLock() {
    runCatching {
      val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
      if (transferWakeLock == null) {
        transferWakeLock = pm.newWakeLock(
          PowerManager.PARTIAL_WAKE_LOCK,
          "dukto_cyber:active_transfer_or_call",
        ).apply {
          setReferenceCounted(false)
        }
      }
      // Safe bounded timeout (10 minutes) so battery is never leaked if something stalls
      transferWakeLock?.takeIf { !it.isHeld }?.acquire(10L * 60L * 1000L)
    }
  }

  private fun releaseTransferWakeLock() {
    runCatching { transferWakeLock?.takeIf { it.isHeld }?.release() }
  }

  private fun releaseLocks() {
    releaseTransferWakeLock()
    runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
  }

  private fun ensureChannels() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val mgr = getSystemService(NotificationManager::class.java) ?: return
      val nodeChannel =
        NotificationChannel(
          CHANNEL_ID_NODE,
          "Background Node Listener",
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = "Keeps Dukto discovery, file transfers, and VoIP reachable in the background"
          setShowBadge(false)
        }
      val alertChannel =
        NotificationChannel(
          CHANNEL_ID_ALERTS,
          "Incoming Calls & Transfers",
          NotificationManager.IMPORTANCE_HIGH,
        ).apply {
          description = "Alerts when a peer calls or sends files while the app is minimized"
        }
      mgr.createNotificationChannel(nodeChannel)
      mgr.createNotificationChannel(alertChannel)
    }
  }

  private fun openAppPendingIntent(reqCode: Int): PendingIntent =
    PendingIntent.getActivity(
      this,
      reqCode,
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

  private fun buildNodeNotification(title: String, text: String): Notification {
    val scanIntent =
      PendingIntent.getService(
        this,
        11,
        Intent(this, DuktoBackgroundService::class.java).apply { action = ACTION_SCAN },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val stopIntent =
      PendingIntent.getService(
        this,
        12,
        Intent(this, DuktoBackgroundService::class.java).apply { action = ACTION_STOP },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    return NotificationCompat.Builder(this, CHANNEL_ID_NODE)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(title)
      .setContentText(text)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setCategory(NotificationCompat.CATEGORY_SERVICE)
      .setContentIntent(openAppPendingIntent(10))
      .addAction(0, "Scan LAN", scanIntent)
      .addAction(0, "Stop", stopIntent)
      .build()
  }

  private fun postIncomingCallAlert(peerName: String, peerIp: String, encrypted: Boolean) {
    val secLabel = if (encrypted) "AES-256 Encrypted Call" else "LAN Voice Call"
    val notification =
      NotificationCompat.Builder(this, CHANNEL_ID_ALERTS)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("Incoming call from $peerName")
        .setContentText("$secLabel · $peerIp — tap to answer")
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setAutoCancel(true)
        .setContentIntent(openAppPendingIntent(20))
        .build()
    getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID_CALL_ALERT, notification)
  }

  private fun postIncomingTransferAlert(peerName: String, firstItemName: String, itemCount: Int) {
    val label = if (itemCount > 1) "$firstItemName (+${itemCount - 1})" else firstItemName
    val notification =
      NotificationCompat.Builder(this, CHANNEL_ID_ALERTS)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("Incoming transfer from $peerName")
        .setContentText("$label — tap to accept or reject")
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)
        .setContentIntent(openAppPendingIntent(21))
        .build()
    getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID_TRANSFER_ALERT, notification)
  }

  override fun onDestroy() {
    observerJob?.cancel()
    serviceScope.cancel()
    releaseLocks()
    DuktoRuntimeHolder.setBackgroundRunning(false)
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null
}
