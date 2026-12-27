package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Action bus connecting notification Hang Up taps back to DuktoViewModel. */
object CallActionBus {
  private val _hangupEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
  val hangupEvents: SharedFlow<Unit> = _hangupEvents.asSharedFlow()

  fun requestHangup() {
    _hangupEvents.tryEmit(Unit)
  }
}

/**
 * Foreground Service keeping an active Dukto VoIP call alive with microphone FGS type
 * and an ongoing notification featuring a direct Hang Up action.
 */
class VoipCallService : Service() {

  companion object {
    const val CHANNEL_ID = "dukto_voip_calls"
    const val NOTIFICATION_ID = 4645
    const val ACTION_START = "com.example.action.VOIP_START"
    const val ACTION_UPDATE = "com.example.action.VOIP_UPDATE"
    const val ACTION_HANGUP = "com.example.action.VOIP_HANGUP"
    const val EXTRA_PEER_NAME = "extra_peer_name"
    const val EXTRA_PEER_IP = "extra_peer_ip"
    const val EXTRA_STATUS = "extra_status"

    fun start(
      context: Context,
      peerName: String,
      peerIp: String,
      status: String = "Active LAN Call",
    ) {
      val intent =
        Intent(context, VoipCallService::class.java).apply {
          action = ACTION_START
          putExtra(EXTRA_PEER_NAME, peerName)
          putExtra(EXTRA_PEER_IP, peerIp)
          putExtra(EXTRA_STATUS, status)
        }
      runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          context.startForegroundService(intent)
        } else {
          context.startService(intent)
        }
      }
    }

    fun stop(context: Context) {
      runCatching { context.stopService(Intent(context, VoipCallService::class.java)) }
    }
  }

  override fun onCreate() {
    super.onCreate()
    ensureChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_HANGUP -> {
        CallActionBus.requestHangup()
        stopSelf()
        return START_NOT_STICKY
      }

      ACTION_START, ACTION_UPDATE -> {
        val peerName = intent.getStringExtra(EXTRA_PEER_NAME) ?: "Peer"
        val peerIp = intent.getStringExtra(EXTRA_PEER_IP) ?: ""
        val status = intent.getStringExtra(EXTRA_STATUS) ?: "Active Call"
        val notification = buildNotification(peerName, peerIp, status)
        runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
              NOTIFICATION_ID,
              notification,
              ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
          } else {
            startForeground(NOTIFICATION_ID, notification)
          }
        }.onFailure {
          stopSelf()
        }
      }
    }
    return START_NOT_STICKY
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel =
        NotificationChannel(
          CHANNEL_ID,
          "Dukto VoIP Calls",
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = "Ongoing LAN and Wi-Fi Direct voice calls"
          setShowBadge(false)
        }
      val mgr = getSystemService(NotificationManager::class.java)
      mgr?.createNotificationChannel(channel)
    }
  }

  private fun buildNotification(
    peerName: String,
    peerIp: String,
    status: String,
  ): Notification {
    val openAppIntent =
      PendingIntent.getActivity(
        this,
        1,
        Intent(this, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val hangupIntent =
      PendingIntent.getService(
        this,
        2,
        Intent(this, VoipCallService::class.java).apply { action = ACTION_HANGUP },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val contentLine = if (peerIp.isNotEmpty()) "$status · $peerIp" else status

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("Dukto Call · $peerName")
      .setContentText(contentLine)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setCategory(NotificationCompat.CATEGORY_CALL)
      .setContentIntent(openAppIntent)
      .addAction(0, "Hang Up", hangupIntent)
      .build()
  }
}
