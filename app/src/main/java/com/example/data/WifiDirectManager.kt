package com.example.data

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Manages real Android Wi-Fi Direct (P2P) peer discovery, group hosting, and connection
 * so Dukto file transfer, text messaging, and VoIP calls share the exact same router-free link.
 */
class WifiDirectManager(
  private val context: Context,
  private val onLog: (PacketLevel, String, String) -> Unit,
  private val onGroupConnected: (groupOwnerIp: String, isGroupOwner: Boolean) -> Unit,
  private val onGroupDisconnected: () -> Unit,
) {
  private val manager: WifiP2pManager? =
    context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
  private val channel: WifiP2pManager.Channel? =
    runCatching { manager?.initialize(context, Looper.getMainLooper(), null) }.getOrNull()

  private val _state =
    MutableStateFlow(
      WifiDirectState(
        supported = manager != null && channel != null,
        statusMessage = if (manager != null && channel != null) "IDLE" else "UNSUPPORTED",
      )
    )
  val state: StateFlow<WifiDirectState> = _state.asStateFlow()

  private var receiverRegistered = false

  private val receiver =
    object : BroadcastReceiver() {
      @Suppress("DEPRECATION")
      @SuppressLint("MissingPermission")
      override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
          WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
            val status = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
            val enabled = status == WifiP2pManager.WIFI_P2P_STATE_ENABLED
            _state.update {
              it.copy(
                p2pEnabled = enabled,
                statusMessage = if (enabled) "P2P READY" else "WIFI P2P OFF",
              )
            }
            onLog(PacketLevel.P2P, "P2P", if (enabled) "Wi-Fi Direct enabled" else "Wi-Fi Direct disabled")
          }

          WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
            requestPeersSafe()
          }

          WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
            val networkInfo =
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
              } else {
                intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
              }
            if (networkInfo?.isConnected == true) {
              manager?.requestConnectionInfo(channel) { info: WifiP2pInfo? ->
                val goIp = info?.groupOwnerAddress?.hostAddress
                val isGo = info?.isGroupOwner == true
                if (!goIp.isNullOrBlank()) {
                  _state.update {
                    it.copy(
                      connected = true,
                      isGroupOwner = isGo,
                      groupOwnerIp = goIp,
                      discovering = false,
                      statusMessage = if (isGo) "HOST · $goIp" else "LINKED · $goIp",
                    )
                  }
                  onLog(
                    PacketLevel.P2P,
                    "LINK",
                    if (isGo) "Hosting Wi-Fi Direct group @ $goIp" else "Connected to Group Owner @ $goIp",
                  )
                  onGroupConnected(goIp, isGo)
                }
              }
            } else {
              val wasConnected = _state.value.connected
              _state.update {
                it.copy(
                  connected = false,
                  isGroupOwner = false,
                  groupOwnerIp = null,
                  statusMessage = if (it.p2pEnabled) "P2P READY" else "DISCONNECTED",
                )
              }
              if (wasConnected) {
                onLog(PacketLevel.P2P, "LINK", "Wi-Fi Direct group disconnected")
                onGroupDisconnected()
              }
            }
          }

          WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
            val device =
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE, WifiP2pDevice::class.java)
              } else {
                intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE)
              }
            if (device != null) {
              _state.update { it.copy(thisDeviceName = device.deviceName.orEmpty()) }
            }
          }
        }
      }
    }

  fun register() {
    if (receiverRegistered || manager == null || channel == null) return
    val filter =
      IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
      }
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
      } else {
        context.registerReceiver(receiver, filter)
      }
      receiverRegistered = true
    }
  }

  fun unregister() {
    if (!receiverRegistered) return
    runCatching { context.unregisterReceiver(receiver) }
    receiverRegistered = false
  }

  @SuppressLint("MissingPermission")
  fun discoverPeers(onResult: (Result<Unit>) -> Unit) {
    val mgr = manager
    val ch = channel
    if (mgr == null || ch == null) {
      onResult(Result.failure(IllegalStateException("Wi-Fi Direct unavailable on this device")))
      return
    }
    _state.update { it.copy(discovering = true, statusMessage = "SCANNING P2P...") }
    mgr.discoverPeers(
      ch,
      object : WifiP2pManager.ActionListener {
        override fun onSuccess() {
          onLog(PacketLevel.P2P, "SCAN", "Wi-Fi Direct peer discovery started")
          onResult(Result.success(Unit))
        }

        override fun onFailure(reason: Int) {
          val msg = p2pReasonLabel(reason)
          _state.update { it.copy(discovering = false, statusMessage = msg) }
          onLog(PacketLevel.ERR, "P2P", "Discovery failed: $msg")
          onResult(Result.failure(IllegalStateException(msg)))
        }
      },
    )
  }

  @SuppressLint("MissingPermission")
  private fun requestPeersSafe() {
    val mgr = manager ?: return
    val ch = channel ?: return
    runCatching {
      mgr.requestPeers(ch) { list ->
        val mapped =
          list.deviceList.map { d ->
            WifiDirectDeviceItem(
              deviceName = d.deviceName?.ifBlank { d.deviceAddress } ?: d.deviceAddress,
              deviceAddress = d.deviceAddress,
              statusCode = d.status,
              statusLabel = deviceStatusLabel(d.status),
              isGroupOwner = d.isGroupOwner,
            )
          }
        _state.update { it.copy(devices = mapped) }
        onLog(PacketLevel.P2P, "PEERS", "Found ${mapped.size} Wi-Fi Direct device(s)")
      }
    }
  }

  @SuppressLint("MissingPermission")
  fun createGroup(onResult: (Result<Unit>) -> Unit) {
    val mgr = manager
    val ch = channel
    if (mgr == null || ch == null) {
      onResult(Result.failure(IllegalStateException("Wi-Fi Direct unavailable")))
      return
    }
    mgr.createGroup(
      ch,
      object : WifiP2pManager.ActionListener {
        override fun onSuccess() {
          _state.update { it.copy(statusMessage = "STARTING GROUP...") }
          onLog(PacketLevel.P2P, "GROUP", "Creating Wi-Fi Direct host group")
          onResult(Result.success(Unit))
        }

        override fun onFailure(reason: Int) {
          val msg = p2pReasonLabel(reason)
          _state.update { it.copy(statusMessage = msg) }
          onLog(PacketLevel.ERR, "P2P", "Create group failed: $msg")
          onResult(Result.failure(IllegalStateException(msg)))
        }
      },
    )
  }

  @SuppressLint("MissingPermission")
  fun connectToDevice(device: WifiDirectDeviceItem, onResult: (Result<Unit>) -> Unit) {
    val mgr = manager
    val ch = channel
    if (mgr == null || ch == null) {
      onResult(Result.failure(IllegalStateException("Wi-Fi Direct unavailable")))
      return
    }
    val config =
      WifiP2pConfig().apply {
        deviceAddress = device.deviceAddress
        wps.setup = WpsInfo.PBC
      }
    mgr.connect(
      ch,
      config,
      object : WifiP2pManager.ActionListener {
        override fun onSuccess() {
          _state.update { it.copy(statusMessage = "PAIRING ${device.deviceName}...") }
          onLog(PacketLevel.P2P, "CONNECT", "Pairing with ${device.deviceName} (${device.deviceAddress})")
          onResult(Result.success(Unit))
        }

        override fun onFailure(reason: Int) {
          val msg = p2pReasonLabel(reason)
          _state.update { it.copy(statusMessage = msg) }
          onLog(PacketLevel.ERR, "P2P", "Connect failed: $msg")
          onResult(Result.failure(IllegalStateException(msg)))
        }
      },
    )
  }

  fun disconnect(onResult: (Result<Unit>) -> Unit) {
    val mgr = manager
    val ch = channel
    if (mgr == null || ch == null) {
      onResult(Result.success(Unit))
      return
    }
    mgr.removeGroup(
      ch,
      object : WifiP2pManager.ActionListener {
        override fun onSuccess() {
          _state.update {
            it.copy(
              connected = false,
              isGroupOwner = false,
              groupOwnerIp = null,
              discovering = false,
              statusMessage = "P2P READY",
            )
          }
          onLog(PacketLevel.P2P, "GROUP", "Wi-Fi Direct group removed")
          onGroupDisconnected()
          onResult(Result.success(Unit))
        }

        override fun onFailure(reason: Int) {
          val msg = p2pReasonLabel(reason)
          onResult(Result.failure(IllegalStateException(msg)))
        }
      },
    )
  }

  private fun deviceStatusLabel(status: Int): String =
    when (status) {
      WifiP2pDevice.AVAILABLE -> "AVAILABLE"
      WifiP2pDevice.INVITED -> "INVITED"
      WifiP2pDevice.CONNECTED -> "CONNECTED"
      WifiP2pDevice.FAILED -> "FAILED"
      WifiP2pDevice.UNAVAILABLE -> "UNAVAILABLE"
      else -> "UNKNOWN"
    }

  private fun p2pReasonLabel(reason: Int): String =
    when (reason) {
      WifiP2pManager.P2P_UNSUPPORTED -> "P2P UNSUPPORTED"
      WifiP2pManager.BUSY -> "RADIO BUSY"
      WifiP2pManager.ERROR -> "P2P ERROR"
      else -> "CODE $reason"
    }
}
