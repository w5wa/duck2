package com.example.data

import android.net.Uri

/** Discovered or manually targeted Dukto peer node on the LAN or Wi-Fi Direct link. */
data class Peer(
  val id: String, // "ip:port"
  val name: String,
  val host: String,
  val os: String,
  val ip: String,
  val port: Int,
  val lastSeenMs: Long,
  val isManual: Boolean = false,
  val isLoopback: Boolean = false,
  val isWifiDirect: Boolean = false,
  val machineId: String? = null,
  val authStatus: PeerAuthStatus = PeerAuthStatus.UNVERIFIED,
)

enum class TransferDirection {
  TX,
  RX,
}

enum class TransferKind {
  FILE,
  TEXT,
  CALL,
}

enum class TransferStatus {
  IN_PROGRESS,
  COMPLETED,
  FAILED,
  CANCELLED,
  REJECTED,
}

/** Historical record of a sent/received file, text snippet, or voice call. */
data class TransferRecord(
  val id: String,
  val direction: TransferDirection,
  val kind: TransferKind,
  val peerName: String,
  val peerIp: String,
  val title: String,
  val textContent: String? = null,
  val savedUri: Uri? = null,
  val savedPathLabel: String? = null,
  val totalBytes: Long,
  val status: TransferStatus,
  val timestampMs: Long,
  val errorMessage: String? = null,
  val itemCount: Int = 1,
  val encrypted: Boolean = false,
  val senderMachineId: String? = null,
)

/** Live progress snapshot for an active TCP stream. */
data class TransferProgress(
  val active: Boolean = false,
  val direction: TransferDirection = TransferDirection.TX,
  val peerName: String = "",
  val peerIp: String = "",
  val currentFileName: String = "",
  val bytesTransferred: Long = 0L,
  val totalBytes: Long = 0L,
  val speedBytesPerSec: Long = 0L,
  val completedItems: Int = 0,
  val totalItems: Int = 0,
) {
  val fraction: Float
    get() =
      if (totalBytes <= 0L) 0f
      else (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

/** Real-time integrated VoIP call state sharing the same Dukto UDP port/connection. */
enum class CallPhase {
  IDLE,
  OUTGOING_RINGING,
  INCOMING_RINGING,
  CONNECTED,
  ENDED,
}

data class VoipCallState(
  val phase: CallPhase = CallPhase.IDLE,
  val callId: Int = 0,
  val peerName: String = "",
  val peerIp: String = "",
  val peerPort: Int = AppSettings.DEFAULT_PORT,
  val isIncoming: Boolean = false,
  val isLoopback: Boolean = false,
  val isWifiDirect: Boolean = false,
  val isMuted: Boolean = false,
  val isSpeakerOn: Boolean = true,
  val micAvailable: Boolean = true,
  val durationSec: Long = 0L,
  val rttMs: Int? = null,
  val txLevel: Float = 0f,
  val rxLevel: Float = 0f,
  val statusDetail: String = "",
  val packetsSent: Long = 0L,
  val packetsReceived: Long = 0L,
  val encrypted: Boolean = false,
  val peerMachineId: String? = null,
) {
  val isActive: Boolean
    get() =
      phase == CallPhase.OUTGOING_RINGING ||
        phase == CallPhase.INCOMING_RINGING ||
        phase == CallPhase.CONNECTED
}

/** Discovered physical Wi-Fi Direct peer device from WifiP2pManager. */
data class WifiDirectDeviceItem(
  val deviceName: String,
  val deviceAddress: String,
  val statusCode: Int,
  val statusLabel: String,
  val isGroupOwner: Boolean = false,
)

/** Live Wi-Fi Direct (P2P) radio & group state. */
data class WifiDirectState(
  val supported: Boolean = true,
  val p2pEnabled: Boolean = false,
  val discovering: Boolean = false,
  val connected: Boolean = false,
  val isGroupOwner: Boolean = false,
  val groupOwnerIp: String? = null,
  val thisDeviceName: String = "",
  val statusMessage: String = "READY",
  val devices: List<WifiDirectDeviceItem> = emptyList(),
)

enum class PacketLevel {
  UDP_TX,
  UDP_RX,
  TCP_TX,
  TCP_RX,
  VOIP,
  P2P,
  AUTH,
  SYS,
  ERR,
}

/** Real-time protocol event entry for the terminal net log console. */
data class PacketLogEntry(
  val id: Long,
  val timestampMs: Long,
  val level: PacketLevel,
  val tag: String,
  val message: String,
)

/** Information about this device's active LAN node bindings. */
data class LocalNodeInfo(
  val alias: String = "CYBER-NODE",
  val deviceModel: String = "Android",
  val port: Int = 4644,
  val localIps: List<String> = emptyList(),
  val broadcastTargets: List<String> = emptyList(),
  val udpListening: Boolean = false,
  val tcpListening: Boolean = false,
  val statusMessage: String = "INITIALIZING",
  val totalTxBytes: Long = 0L,
  val totalRxBytes: Long = 0L,
)

/** User-configurable Dukto node & cyberpunk UI settings. */
data class AppSettings(
  val nodeAlias: String = defaultAlias(),
  val port: Int = 4644,
  val autoAcceptIncoming: Boolean = true,
  val scanlinesEnabled: Boolean = true,
  val gridBackdropEnabled: Boolean = true,
  val backgroundModeEnabled: Boolean = true,
  val backgroundKeepWifiLock: Boolean = true,
) {
  companion object {
    const val DEFAULT_PORT = 4644
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535

    fun defaultAlias(): String {
      val model = android.os.Build.MODEL.orEmpty().replace(" ", "_").take(14)
      return if (model.isBlank()) "NODE-ANDROID" else model.uppercase()
    }
  }
}

/** Prompt shown when auto-accept is disabled and a peer connects over TCP. */
data class IncomingTransferPrompt(
  val id: String,
  val peerIp: String,
  val peerName: String,
  val firstItemName: String,
  val itemCount: Int,
  val totalBytes: Long,
  val isText: Boolean,
  val senderMachineId: String? = null,
  val encrypted: Boolean = false,
)

/** Prompt shown in STRICT_TRUST mode when an authenticated peer presents an unknown Machine ID. */
data class PendingTrustPrompt(
  val machineId: String,
  val peerName: String,
  val peerIp: String,
  val reason: String,
)

/** Local file metadata resolved via ContentResolver from SAF/Photo Picker Uri. */
data class PickedFileItem(
  val uri: Uri,
  val displayName: String,
  val sizeBytes: Long,
  val mimeType: String,
)
