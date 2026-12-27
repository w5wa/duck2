package com.example.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.UUID
import javax.crypto.spec.SecretKeySpec
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Wire-compatible Dukto R6 UDP discovery and TCP file/text transfer engine.
 *
 * Protocol summary:
 * - UDP Discovery (default port 4644):
 *     0x01 + UTF-8 signature              -> HELLO broadcast (same port)
 *     0x02 + UTF-8 signature              -> HELLO unicast reply (same port)
 *     0x03                                -> GOODBYE
 *     0x04 + uint16 LE port + signature   -> HELLO broadcast with TCP port
 *     0x05 + uint16 LE port + signature   -> HELLO unicast reply with TCP port
 *
 * - TCP Transfer (default port 4644):
 *     int64 LE elementCount
 *     int64 LE totalBytes
 *     repeat elementCount times:
 *       null-terminated UTF-8 name ("___DUKTO___TEXT___" for text snippet)
 *       int64 LE elementSize (-1 for folder marker)
 *       raw payload bytes (elementSize bytes)
 */
class DuktoProtocolEngine(
  private val context: Context,
) {
  companion object {
    const val TEXT_MARKER = "___DUKTO___TEXT___"
    private const val OPCODE_HELLO_BCAST: Byte = 0x01
    private const val OPCODE_HELLO_REPLY: Byte = 0x02
    private const val OPCODE_GOODBYE: Byte = 0x03
    private const val OPCODE_HELLO_PORT_BCAST: Byte = 0x04
    private const val OPCODE_HELLO_PORT_REPLY: Byte = 0x05

    // Integrated VoIP signaling & real-time PCM audio opcodes (shared UDP port 4644)
    private const val OPCODE_CALL_INVITE: Byte = 0x10
    private const val OPCODE_CALL_RINGING: Byte = 0x11
    private const val OPCODE_CALL_ACCEPT: Byte = 0x12
    private const val OPCODE_CALL_REJECT: Byte = 0x13
    private const val OPCODE_CALL_HANGUP: Byte = 0x14
    private const val OPCODE_VOICE_FRAME: Byte = 0x15
    private const val OPCODE_CALL_PING: Byte = 0x16
    private const val OPCODE_CALL_PONG: Byte = 0x17

    private const val MAX_TEXT_BYTES = 2 * 1024 * 1024 // 2 MB guard
    private const val BUFFER_SIZE = 64 * 1024
    private const val MAX_LOG_ENTRIES = 250
    private const val MAX_HISTORY_ENTRIES = 120
    private const val PEER_STALE_TIMEOUT_MS = 90_000L
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val logIdGen = AtomicLong(1L)
  private val cancelTransferFlag = AtomicBoolean(false)
  private val voiceSeqGen = AtomicLong(1L)
  private val voipAudioEngine = VoipAudioEngine(context)

  private var udpSocket: DatagramSocket? = null
  private var tcpServerSocket: ServerSocket? = null
  private var multicastLock: WifiManager.MulticastLock? = null
  private var udpJob: Job? = null
  private var tcpJob: Job? = null
  private var pruneJob: Job? = null
  private var callTimerJob: Job? = null
  private var callPingJob: Job? = null
  private var callEndResetJob: Job? = null

  private var currentAlias: String = AppSettings.defaultAlias()
  private var currentPort: Int = AppSettings.DEFAULT_PORT
  @Volatile private var autoAcceptIncoming: Boolean = true
  @Volatile private var activeApprovalDeferred: CompletableDeferred<Boolean>? = null
  @Volatile private var activeCallMicPermission: Boolean = false

  // Security state mirrored from SettingsStore/ViewModel
  @Volatile private var securityMode: SecurityMode = SecurityMode.COMPAT
  @Volatile private var localMachineId: String = ""
  @Volatile private var activePassphrase: String? = null
  @Volatile private var activeUdpSessionKey: SecretKeySpec? = null
  @Volatile private var trustedIdsSet: Set<String> = emptySet()

  private val _peers = MutableStateFlow<List<Peer>>(emptyList())
  val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

  private val _nodeInfo = MutableStateFlow(LocalNodeInfo())
  val nodeInfo: StateFlow<LocalNodeInfo> = _nodeInfo.asStateFlow()

  private val _transferProgress = MutableStateFlow(TransferProgress())
  val transferProgress: StateFlow<TransferProgress> = _transferProgress.asStateFlow()

  private val _history = MutableStateFlow<List<TransferRecord>>(emptyList())
  val history: StateFlow<List<TransferRecord>> = _history.asStateFlow()

  private val _logs = MutableStateFlow<List<PacketLogEntry>>(emptyList())
  val logs: StateFlow<List<PacketLogEntry>> = _logs.asStateFlow()

  private val _incomingPrompt = MutableStateFlow<IncomingTransferPrompt?>(null)
  val incomingPrompt: StateFlow<IncomingTransferPrompt?> = _incomingPrompt.asStateFlow()

  private val _pendingTrustPrompt = MutableStateFlow<PendingTrustPrompt?>(null)
  val pendingTrustPrompt: StateFlow<PendingTrustPrompt?> = _pendingTrustPrompt.asStateFlow()

  private val _latestReceivedText = MutableStateFlow<TransferRecord?>(null)
  val latestReceivedText: StateFlow<TransferRecord?> = _latestReceivedText.asStateFlow()

  private val _callState = MutableStateFlow(VoipCallState())
  val callState: StateFlow<VoipCallState> = _callState.asStateFlow()

  private val deviceModelLabel: String =
    Build.MODEL?.trim().takeUnless { it.isNullOrEmpty() } ?: "Android"

  private fun buildSignature(): String {
    val base = "$currentAlias at $deviceModelLabel (Android)"
    val authSuffix = SecurityCrypto.buildDiscoveryAuthSuffix(localMachineId, activeUdpSessionKey)
    return base + authSuffix
  }

  fun updateSecurityConfig(
    mode: SecurityMode,
    machineId: String,
    passphrase: String?,
    trustedMachineIds: Set<String>,
  ) {
    val modeChanged = mode != securityMode
    val idChanged = machineId != localMachineId
    securityMode = mode
    localMachineId = machineId.trim().uppercase()
    activePassphrase = passphrase?.takeIf { it.isNotEmpty() }
    activeUdpSessionKey = activePassphrase?.let { SecurityCrypto.deriveSessionKey(it) }
    trustedIdsSet = trustedMachineIds.mapTo(mutableSetOf()) { it.trim().uppercase() }

    // Re-evaluate auth badge on known peers
    _peers.update { list ->
      list.map { p ->
        val mId = p.machineId
        val nextStatus =
          when {
            p.isLoopback -> PeerAuthStatus.TRUSTED
            mId != null && mId in trustedIdsSet -> PeerAuthStatus.TRUSTED
            mId != null && p.authStatus == PeerAuthStatus.TRUSTED -> PeerAuthStatus.AUTHENTICATED
            else -> p.authStatus
          }
        p.copy(authStatus = nextStatus)
      }
    }

    if (modeChanged || idChanged) {
      log(PacketLevel.AUTH, "SEC", "Mode=${mode.shortBadge} · ID=${localMachineId.take(14)}")
      broadcastHello()
    }
  }

  fun dismissPendingTrustPrompt() {
    _pendingTrustPrompt.value = null
  }

  private fun isMachineTrusted(machineId: String?): Boolean {
    if (machineId.isNullOrBlank()) return false
    val norm = machineId.trim().uppercase()
    return norm == localMachineId || norm in trustedIdsSet
  }

  fun setAutoAccept(enabled: Boolean) {
    autoAcceptIncoming = enabled
  }

  fun startOrRestart(alias: String, port: Int) {
    val sanitizedAlias = alias.trim().ifEmpty { AppSettings.defaultAlias() }
    val clampedPort = port.coerceIn(AppSettings.MIN_PORT, AppSettings.MAX_PORT)

    val needsRebind =
      clampedPort != currentPort || udpSocket == null || udpSocket?.isClosed == true || tcpServerSocket == null || tcpServerSocket?.isClosed == true

    val aliasChanged = sanitizedAlias != currentAlias
    currentAlias = sanitizedAlias

    if (!needsRebind) {
      _nodeInfo.update { it.copy(alias = currentAlias) }
      if (aliasChanged) {
        log(PacketLevel.SYS, "NODE", "Alias updated to $currentAlias — broadcasting")
        broadcastHello()
      }
      return
    }

    scope.launch {
      stopInternal(sendGoodbye = true)
      currentPort = clampedPort
      refreshNetworkState()
      acquireMulticastLock()
      startUdpListener(clampedPort)
      startTcpServer(clampedPort)
      startPruneLoop()
      delay(150)
      broadcastHello()
    }
  }

  private fun acquireMulticastLock() {
    runCatching {
      val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
      if (multicastLock == null) {
        multicastLock =
          wifiManager?.createMulticastLock("dukto_cyber_discovery")?.apply {
            setReferenceCounted(false)
          }
      }
      multicastLock?.takeIf { !it.isHeld }?.acquire()
    }
  }

  private fun releaseMulticastLock() {
    runCatching {
      multicastLock?.takeIf { it.isHeld }?.release()
    }
  }

  private fun refreshNetworkState(): NetworkUtils.NetworkSnapshot {
    val snap = NetworkUtils.inspectLocalNetworks()
    _nodeInfo.update {
      it.copy(
        alias = currentAlias,
        deviceModel = deviceModelLabel,
        port = currentPort,
        localIps = snap.localIps,
        broadcastTargets = snap.broadcastAddresses,
      )
    }
    return snap
  }

  private fun startUdpListener(port: Int) {
    try {
      val socket = DatagramSocket(null).apply {
        reuseAddress = true
        broadcast = true
        bind(InetSocketAddress(port))
      }
      udpSocket = socket
      _nodeInfo.update { it.copy(udpListening = true, statusMessage = "LISTENING") }
      log(PacketLevel.SYS, "UDP:$port", "Discovery listener bound on 0.0.0.0:$port")

      udpJob =
        scope.launch {
          val buffer = ByteArray(2048)
          while (isActive && !socket.isClosed) {
            try {
              val packet = DatagramPacket(buffer, buffer.size)
              socket.receive(packet)
              handleUdpPacket(packet)
            } catch (_: SocketException) {
              break
            } catch (e: Exception) {
              log(PacketLevel.ERR, "UDP_ERR", e.message ?: "UDP receive error")
            }
          }
        }
    } catch (e: Exception) {
      _nodeInfo.update { it.copy(udpListening = false, statusMessage = "UDP BIND ERROR") }
      log(PacketLevel.ERR, "UDP:$port", "Bind failed: ${e.message}")
    }
  }

  private fun handleUdpPacket(packet: DatagramPacket) {
    val length = packet.length
    if (length <= 0) return
    val data = packet.data
    val opcode = data[0]
    val senderIp = packet.address.hostAddress ?: return
    val senderPort = packet.port
    val localIps = _nodeInfo.value.localIps

    val isEncryptedUdp = opcode == SecurityCrypto.UDP_ENCRYPTED_OPCODE
    val isVoipOpcode = opcode in OPCODE_CALL_INVITE..OPCODE_CALL_PONG
    val isSelfIp = senderIp in localIps

    // Allow loopback VoIP/encrypted packets for real UDP self-test; ignore self LAN broadcasts
    if (isSelfIp && !isVoipOpcode && !isEncryptedUdp) return
    if (isSelfIp && (isVoipOpcode || isEncryptedUdp) && senderIp != "127.0.0.1") return

    if (isEncryptedUdp) {
      val sessionKey = activeUdpSessionKey
      if (sessionKey == null) {
        log(PacketLevel.AUTH, "ENC_RX", "Dropped encrypted UDP from $senderIp (no password set)")
        return
      }
      val decrypted = SecurityCrypto.decryptUdpPacket(data, length, sessionKey)
      if (decrypted == null) {
        log(PacketLevel.AUTH, "AUTH_FAIL", "Bad key/MAC on UDP packet from $senderIp")
        return
      }
      val (senderMachineId, inner) = decrypted
      if (securityMode == SecurityMode.TRUSTED_ONLY && !isMachineTrusted(senderMachineId)) {
        _pendingTrustPrompt.value =
          PendingTrustPrompt(
            machineId = senderMachineId,
            peerName = _peers.value.firstOrNull { it.ip == senderIp }?.name ?: senderIp,
            peerIp = senderIp,
            reason = "Encrypted VoIP packet from untrusted Machine ID",
          )
        log(PacketLevel.AUTH, "BLOCKED", "Untrusted ID $senderMachineId from $senderIp")
        return
      }
      if (inner.isNotEmpty() && inner[0] in OPCODE_CALL_INVITE..OPCODE_CALL_PONG) {
        handleVoipUdpPacket(
          opcode = inner[0],
          data = inner,
          length = inner.size,
          senderIp = senderIp,
          senderPort = senderPort,
          encrypted = true,
          senderMachineId = senderMachineId,
        )
      }
      return
    }

    if (isVoipOpcode) {
      if (securityMode != SecurityMode.COMPAT) {
        log(PacketLevel.AUTH, "BLOCKED", "Rejected unencrypted VoIP packet from $senderIp")
        return
      }
      handleVoipUdpPacket(
        opcode = opcode,
        data = data,
        length = length,
        senderIp = senderIp,
        senderPort = senderPort,
        encrypted = false,
        senderMachineId = null,
      )
      return
    }

    when (opcode) {
      OPCODE_HELLO_BCAST, OPCODE_HELLO_REPLY -> {
        val rawSig = String(data, 1, length - 1, StandardCharsets.UTF_8)
        val (cleanSig, peerMachineId, authTag) = SecurityCrypto.parseDiscoverySignature(rawSig)
        val (name, host) = NetworkUtils.parseDuktoSignature(cleanSig)
        val authStatus = evaluateDiscoveryAuth(peerMachineId, authTag)
        upsertPeer(
          ip = senderIp,
          port = currentPort,
          name = name,
          host = host,
          isLoopback = senderIp == "127.0.0.1",
          machineId = peerMachineId,
          authStatus = authStatus,
        )
        val opLabel = if (opcode == OPCODE_HELLO_BCAST) "0x01 HELLO" else "0x02 REPLY"
        log(
          PacketLevel.UDP_RX,
          opLabel,
          "$name @ $senderIp:$currentPort [${authStatus.label}]",
        )
        if (opcode == OPCODE_HELLO_BCAST && senderIp != "127.0.0.1") {
          sendUnicastHelloReply(senderIp, senderPort, includePort = false)
        }
      }

      OPCODE_HELLO_PORT_BCAST, OPCODE_HELLO_PORT_REPLY -> {
        if (length < 3) return
        val remotePort =
          ByteBuffer.wrap(data, 1, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
        val targetPort = if (remotePort in 1..65535) remotePort else currentPort
        val rawSig = String(data, 3, length - 3, StandardCharsets.UTF_8)
        val (cleanSig, peerMachineId, authTag) = SecurityCrypto.parseDiscoverySignature(rawSig)
        val (name, host) = NetworkUtils.parseDuktoSignature(cleanSig)
        val authStatus = evaluateDiscoveryAuth(peerMachineId, authTag)
        upsertPeer(
          ip = senderIp,
          port = targetPort,
          name = name,
          host = host,
          isLoopback = senderIp == "127.0.0.1",
          machineId = peerMachineId,
          authStatus = authStatus,
        )
        val opLabel = if (opcode == OPCODE_HELLO_PORT_BCAST) "0x04 HELLO_PORT" else "0x05 REPLY_PORT"
        log(
          PacketLevel.UDP_RX,
          opLabel,
          "$name @ $senderIp:$targetPort [${authStatus.label}]",
        )
        if (opcode == OPCODE_HELLO_PORT_BCAST && senderIp != "127.0.0.1") {
          sendUnicastHelloReply(senderIp, senderPort, includePort = true)
        }
      }

      OPCODE_GOODBYE -> {
        removePeerByIp(senderIp)
        log(PacketLevel.UDP_RX, "0x03 BYE", "Peer departed: $senderIp")
      }
    }
  }

  private fun evaluateDiscoveryAuth(machineId: String?, authTag: String?): PeerAuthStatus {
    if (machineId == null) return PeerAuthStatus.UNVERIFIED
    val key = activeUdpSessionKey
    val verified =
      if (key != null && !authTag.isNullOrBlank()) {
        SecurityCrypto.verifyDiscoveryTag(machineId, authTag, key)
      } else {
        null
      }
    return when {
      isMachineTrusted(machineId) && (verified == true || securityMode == SecurityMode.COMPAT) ->
        PeerAuthStatus.TRUSTED
      verified == true -> PeerAuthStatus.AUTHENTICATED
      verified == false && authTag != "OPEN" -> PeerAuthStatus.MISMATCH
      securityMode == SecurityMode.TRUSTED_ONLY && !isMachineTrusted(machineId) ->
        PeerAuthStatus.BLOCKED
      else -> PeerAuthStatus.ID_ONLY
    }
  }

  private fun buildHelloPayload(opcode: Byte, includePort: Boolean): ByteArray {
    val sigBytes = buildSignature().toByteArray(StandardCharsets.UTF_8)
    return if (includePort) {
      ByteBuffer.allocate(3 + sigBytes.size)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put(opcode)
        .putShort(currentPort.toShort())
        .put(sigBytes)
        .array()
    } else {
      ByteBuffer.allocate(1 + sigBytes.size)
        .put(opcode)
        .put(sigBytes)
        .array()
    }
  }

  fun broadcastHello() {
    scope.launch {
      val snap = refreshNetworkState()
      val sock = udpSocket ?: return@launch
      if (sock.isClosed) return@launch

      val payloadWithPort = buildHelloPayload(OPCODE_HELLO_PORT_BCAST, includePort = true)
      val payloadLegacy = buildHelloPayload(OPCODE_HELLO_BCAST, includePort = false)
      var sentCount = 0

      for (target in snap.broadcastAddresses) {
        runCatching {
          val addr = InetAddress.getByName(target)
          sock.send(DatagramPacket(payloadWithPort, payloadWithPort.size, addr, currentPort))
          sock.send(DatagramPacket(payloadLegacy, payloadLegacy.size, addr, currentPort))
          sentCount++
        }.onFailure { err ->
          log(PacketLevel.ERR, "UDP_TX", "Broadcast $target failed: ${err.message}")
        }
      }
      log(PacketLevel.UDP_TX, "0x04 HELLO", "Broadcast sent to $sentCount target(s) on port $currentPort")
    }
  }

  fun pingPeer(ip: String, port: Int = currentPort) {
    scope.launch {
      val sock = udpSocket ?: return@launch
      if (sock.isClosed) return@launch
      runCatching {
        val addr = InetAddress.getByName(ip.trim())
        val payload = buildHelloPayload(OPCODE_HELLO_PORT_BCAST, includePort = true)
        sock.send(DatagramPacket(payload, payload.size, addr, port))
        log(PacketLevel.UDP_TX, "0x04 PING", "Direct HELLO sent to $ip:$port")
      }.onFailure { err ->
        log(PacketLevel.ERR, "PING", "Failed to ping $ip:$port — ${err.message}")
      }
    }
  }

  private fun sendUnicastHelloReply(ip: String, port: Int, includePort: Boolean) {
    val sock = udpSocket ?: return
    if (sock.isClosed) return
    runCatching {
      val opcode = if (includePort) OPCODE_HELLO_PORT_REPLY else OPCODE_HELLO_REPLY
      val payload = buildHelloPayload(opcode, includePort)
      val addr = InetAddress.getByName(ip)
      sock.send(DatagramPacket(payload, payload.size, addr, port))
      log(PacketLevel.UDP_TX, if (includePort) "0x05 REPLY" else "0x02 REPLY", "Sent to $ip:$port")
    }
  }

  private fun sendGoodbye() {
    val sock = udpSocket ?: return
    if (sock.isClosed) return
    val bye = byteArrayOf(OPCODE_GOODBYE) + "Bye Bye".toByteArray(StandardCharsets.UTF_8)
    for (target in _nodeInfo.value.broadcastTargets) {
      runCatching {
        val addr = InetAddress.getByName(target)
        sock.send(DatagramPacket(bye, bye.size, addr, currentPort))
      }
    }
    log(PacketLevel.UDP_TX, "0x03 BYE", "Broadcasted departure signal")
  }

  private fun startTcpServer(port: Int) {
    try {
      val server = ServerSocket().apply {
        reuseAddress = true
        bind(InetSocketAddress(port))
      }
      tcpServerSocket = server
      _nodeInfo.update { it.copy(tcpListening = true, statusMessage = "LISTENING") }
      log(PacketLevel.SYS, "TCP:$port", "Transfer server bound on 0.0.0.0:$port")

      tcpJob =
        scope.launch {
          while (isActive && !server.isClosed) {
            try {
              val client = server.accept()
              client.soTimeout = 30_000
              scope.launch { handleIncomingTcpClient(client) }
            } catch (_: SocketException) {
              break
            } catch (e: Exception) {
              log(PacketLevel.ERR, "TCP_ERR", e.message ?: "TCP accept error")
            }
          }
        }
    } catch (e: Exception) {
      _nodeInfo.update { it.copy(tcpListening = false, statusMessage = "TCP BIND ERROR") }
      log(PacketLevel.ERR, "TCP:$port", "Bind failed: ${e.message}")
    }
  }

  private suspend fun handleIncomingTcpClient(socket: Socket) {
    val peerIp = socket.inetAddress?.hostAddress ?: "unknown"
    val matchedPeer = _peers.value.firstOrNull { it.ip == peerIp }
    val peerName = matchedPeer?.name ?: if (peerIp == "127.0.0.1") "LOOPBACK-SELF" else peerIp
    cancelTransferFlag.set(false)

    try {
      socket.use { sock ->
        val rawInput = BufferedInputStream(sock.getInputStream(), BUFFER_SIZE)
        val first8 = readExactly(rawInput, 8) ?: return
        val magic = String(first8, StandardCharsets.UTF_8)

        val input: InputStream
        var streamEncrypted = false
        var senderMachineId: String? = matchedPeer?.machineId

        if (magic == SecurityCrypto.TCP_MAGIC) {
          val pass = activePassphrase
          if (pass.isNullOrEmpty()) {
            log(PacketLevel.AUTH, "AUTH_FAIL", "Encrypted TCP from $peerIp rejected (no password configured)")
            return
          }
          val salt = readExactly(rawInput, 16) ?: return
          val iv = readExactly(rawInput, 12) ?: return
          val lenBytes = readExactly(rawInput, 4) ?: return
          val cipherLen = ByteBuffer.wrap(lenBytes).order(ByteOrder.LITTLE_ENDIAN).int
          if (cipherLen <= 16 || cipherLen > 50 * 1024 * 1024) {
            log(PacketLevel.AUTH, "AUTH_FAIL", "Invalid encrypted frame length ($cipherLen) from $peerIp")
            return
          }
          val cipherBytes = readExactly(rawInput, cipherLen) ?: return
          val decrypted = SecurityCrypto.decryptTcpEnvelope(salt, iv, cipherBytes, pass)
          if (decrypted == null) {
            log(PacketLevel.AUTH, "AUTH_FAIL", "Wrong passphrase or tampered payload from $peerIp")
            return
          }
          senderMachineId = decrypted.first
          streamEncrypted = true
          if (securityMode == SecurityMode.TRUSTED_ONLY && !isMachineTrusted(senderMachineId)) {
            _pendingTrustPrompt.value =
              PendingTrustPrompt(
                machineId = senderMachineId,
                peerName = peerName,
                peerIp = peerIp,
                reason = "Encrypted transfer from untrusted Machine ID",
              )
            log(PacketLevel.AUTH, "BLOCKED", "Untrusted Machine ID $senderMachineId from $peerIp")
            return
          }
          log(PacketLevel.AUTH, "AUTH_OK", "AES-256-GCM verified · ID=$senderMachineId")
          input = ByteArrayInputStream(decrypted.second)
        } else {
          if (securityMode != SecurityMode.COMPAT) {
            log(PacketLevel.AUTH, "BLOCKED", "Rejected unencrypted TCP transfer from $peerIp (${securityMode.shortBadge} active)")
            return
          }
          input = SequenceInputStream(ByteArrayInputStream(first8), rawInput)
        }

        val header = readExactly(input, 16) ?: return
        val headerBuf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val elementCount = headerBuf.long
        val totalBytes = headerBuf.long

        if (elementCount <= 0L || elementCount > 10_000L || totalBytes < 0L) {
          log(PacketLevel.ERR, "TCP_RX", "Invalid header from $peerIp (items=$elementCount bytes=$totalBytes)")
          return
        }

        val secTag = if (streamEncrypted) "AES-GCM" else "OPEN"
        log(PacketLevel.TCP_RX, "CONN", "Incoming [$secTag] from $peerName ($peerIp) — $elementCount item(s), ${NetworkUtils.formatBytes(totalBytes)}")

        var firstItemName = readNullTerminatedUtf8(input) ?: return
        val firstSizeBuf = readExactly(input, 8) ?: return
        var firstItemSize = ByteBuffer.wrap(firstSizeBuf).order(ByteOrder.LITTLE_ENDIAN).long
        val firstIsText = firstItemName == TEXT_MARKER

        // Approval prompt when auto-accept is off (skip prompt for explicit loopback self-test)
        if (!autoAcceptIncoming && peerIp != "127.0.0.1") {
          val deferred = CompletableDeferred<Boolean>()
          activeApprovalDeferred = deferred
          _incomingPrompt.value =
            IncomingTransferPrompt(
              id = UUID.randomUUID().toString(),
              peerIp = peerIp,
              peerName = peerName,
              firstItemName = if (firstIsText) "Text Snippet" else NetworkUtils.sanitizeFilename(firstItemName),
              itemCount = elementCount.toInt(),
              totalBytes = totalBytes,
              isText = firstIsText,
              senderMachineId = senderMachineId,
              encrypted = streamEncrypted,
            )
          val accepted = deferred.await()
          _incomingPrompt.value = null
          activeApprovalDeferred = null
          if (!accepted) {
            log(PacketLevel.SYS, "TCP_RX", "Rejected incoming transfer from $peerName ($peerIp)")
            addHistory(
              TransferRecord(
                id = UUID.randomUUID().toString(),
                direction = TransferDirection.RX,
                kind = if (firstIsText) TransferKind.TEXT else TransferKind.FILE,
                peerName = peerName,
                peerIp = peerIp,
                title = if (firstIsText) "Text snippet (rejected)" else NetworkUtils.sanitizeFilename(firstItemName),
                totalBytes = totalBytes,
                status = TransferStatus.REJECTED,
                timestampMs = System.currentTimeMillis(),
                itemCount = elementCount.toInt(),
              )
            )
            return
          }
        }

        var receivedTotal = 0L
        val startMs = System.currentTimeMillis()
        var lastSpeedTickMs = startMs

        for (index in 0 until elementCount.toInt()) {
          val rawName: String
          val itemSize: Long
          if (index == 0) {
            rawName = firstItemName
            itemSize = firstItemSize
          } else {
            rawName = readNullTerminatedUtf8(input) ?: break
            val sizeBytes = readExactly(input, 8) ?: break
            itemSize = ByteBuffer.wrap(sizeBytes).order(ByteOrder.LITTLE_ENDIAN).long
          }

          if (itemSize < 0L) {
            // Directory marker — Dukto sends -1 for folders
            log(PacketLevel.TCP_RX, "DIR", "Skipping directory marker: $rawName")
            continue
          }

          val isText = rawName == TEXT_MARKER
          val displayLabel =
            if (isText) "Text Snippet" else NetworkUtils.sanitizeFilename(rawName)

          _transferProgress.value =
            TransferProgress(
              active = true,
              direction = TransferDirection.RX,
              peerName = peerName,
              peerIp = peerIp,
              currentFileName = displayLabel,
              bytesTransferred = receivedTotal,
              totalBytes = totalBytes,
              completedItems = index,
              totalItems = elementCount.toInt(),
            )

          if (isText) {
            val capped = itemSize.coerceAtMost(MAX_TEXT_BYTES.toLong()).toInt()
            val out = ByteArrayOutputStream(capped)
            var remaining = itemSize
            val buf = ByteArray(8192)
            while (remaining > 0L) {
              if (cancelTransferFlag.get()) {
                log(PacketLevel.SYS, "TCP_RX", "Receive cancelled by user")
                return
              }
              val toRead = minOf(buf.size.toLong(), remaining).toInt()
              val r = input.read(buf, 0, toRead)
              if (r <= 0) throw SocketException("Stream ended unexpectedly")
              if (out.size() < MAX_TEXT_BYTES) {
                val keep = minOf(r, MAX_TEXT_BYTES - out.size())
                out.write(buf, 0, keep)
              }
              remaining -= r
              receivedTotal += r
            }
            val text = String(out.toByteArray(), StandardCharsets.UTF_8)
            val record =
              TransferRecord(
                id = UUID.randomUUID().toString(),
                direction = TransferDirection.RX,
                kind = TransferKind.TEXT,
                peerName = peerName,
                peerIp = peerIp,
                title = text.replace('\n', ' ').take(90),
                textContent = text,
                totalBytes = itemSize,
                status = TransferStatus.COMPLETED,
                timestampMs = System.currentTimeMillis(),
              )
            addHistory(record)
            _latestReceivedText.value = record
            _nodeInfo.update { it.copy(totalRxBytes = it.totalRxBytes + itemSize) }
            log(PacketLevel.TCP_RX, "TEXT", "Received ${itemSize} B from $peerName")
          } else {
            val safeName = NetworkUtils.sanitizeFilename(rawName)
            val saved = saveIncomingFile(safeName, input, itemSize) { deltaBytes ->
              receivedTotal += deltaBytes
              val now = System.currentTimeMillis()
              if (now - lastSpeedTickMs >= 120L) {
                val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                val speed = (receivedTotal / elapsedSec).toLong()
                lastSpeedTickMs = now
                _transferProgress.update {
                  it.copy(bytesTransferred = receivedTotal, speedBytesPerSec = speed)
                }
              }
            }
            if (saved == null) {
              // Cancelled
              addHistory(
                TransferRecord(
                  id = UUID.randomUUID().toString(),
                  direction = TransferDirection.RX,
                  kind = TransferKind.FILE,
                  peerName = peerName,
                  peerIp = peerIp,
                  title = safeName,
                  totalBytes = itemSize,
                  status = TransferStatus.CANCELLED,
                  timestampMs = System.currentTimeMillis(),
                )
              )
              return
            }
            addHistory(
              TransferRecord(
                id = UUID.randomUUID().toString(),
                direction = TransferDirection.RX,
                kind = TransferKind.FILE,
                peerName = peerName,
                peerIp = peerIp,
                title = safeName,
                savedUri = saved.first,
                savedPathLabel = saved.second,
                totalBytes = itemSize,
                status = TransferStatus.COMPLETED,
                timestampMs = System.currentTimeMillis(),
              )
            )
            _nodeInfo.update { it.copy(totalRxBytes = it.totalRxBytes + itemSize) }
            log(PacketLevel.TCP_RX, "FILE", "Saved $safeName (${NetworkUtils.formatBytes(itemSize)}) -> ${saved.second}")
          }
        }
      }
    } catch (e: Exception) {
      log(PacketLevel.ERR, "TCP_RX", "Receive failed from $peerIp: ${e.message}")
      addHistory(
        TransferRecord(
          id = UUID.randomUUID().toString(),
          direction = TransferDirection.RX,
          kind = TransferKind.FILE,
          peerName = peerName,
          peerIp = peerIp,
          title = "Incoming transfer error",
          totalBytes = 0L,
          status = TransferStatus.FAILED,
          timestampMs = System.currentTimeMillis(),
          errorMessage = e.message,
        )
      )
    } finally {
      _transferProgress.value = TransferProgress(active = false)
    }
  }

  private fun saveIncomingFile(
    safeName: String,
    input: InputStream,
    expectedSize: Long,
    onBytes: (Long) -> Unit,
  ): Pair<Uri?, String>? {
    var outUri: Uri? = null
    var pathLabel = "Downloads/Dukto/$safeName"
    val output: OutputStream =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values =
          ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Dukto")
            put(MediaStore.Downloads.IS_PENDING, 1)
          }
        val uri =
          context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
          outUri = uri
          pathLabel = "Downloads/Dukto/$safeName"
          context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Cannot open MediaStore output stream")
        } else {
          val dir =
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Dukto")
              .apply { mkdirs() }
          val file = uniqueFile(dir, safeName)
          outUri = Uri.fromFile(file)
          pathLabel = file.absolutePath
          FileOutputStream(file)
        }
      } else {
        val dir =
          File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Dukto")
            .apply { mkdirs() }
        val file = uniqueFile(dir, safeName)
        outUri = Uri.fromFile(file)
        pathLabel = file.absolutePath
        FileOutputStream(file)
      }

    var completed = false
    try {
      output.use { stream ->
        val buf = ByteArray(BUFFER_SIZE)
        var remaining = expectedSize
        while (remaining > 0L) {
          if (cancelTransferFlag.get()) {
            return null
          }
          val toRead = minOf(buf.size.toLong(), remaining).toInt()
          val r = input.read(buf, 0, toRead)
          if (r <= 0) throw SocketException("Stream ended before EOF ($remaining bytes left)")
          stream.write(buf, 0, r)
          remaining -= r
          onBytes(r.toLong())
        }
        stream.flush()
      }
      completed = true
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && outUri?.scheme == "content") {
        val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        context.contentResolver.update(outUri, done, null, null)
      }
      return outUri to pathLabel
    } finally {
      if (!completed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && outUri?.scheme == "content") {
        runCatching { context.contentResolver.delete(outUri, null, null) }
      }
    }
  }

  private fun uniqueFile(dir: File, safeName: String): File {
    var candidate = File(dir, safeName)
    if (!candidate.exists()) return candidate
    val dot = safeName.lastIndexOf('.')
    val base = if (dot > 0) safeName.substring(0, dot) else safeName
    val ext = if (dot > 0) safeName.substring(dot) else ""
    var counter = 1
    while (candidate.exists() && counter < 999) {
      candidate = File(dir, "${base}_($counter)$ext")
      counter++
    }
    return candidate
  }

  /** Sends a UTF-8 text snippet over a real TCP socket using the Dukto TEXT marker. */
  suspend fun sendText(
    targetIp: String,
    targetPort: Int,
    peerName: String,
    text: String,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    if (text.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Text is empty"))
    cancelTransferFlag.set(false)
    val payload = text.toByteArray(StandardCharsets.UTF_8)
    val nameBytes = (TEXT_MARKER + "\u0000").toByteArray(StandardCharsets.UTF_8)

    _transferProgress.value =
      TransferProgress(
        active = true,
        direction = TransferDirection.TX,
        peerName = peerName,
        peerIp = targetIp,
        currentFileName = "Text Snippet",
        bytesTransferred = 0L,
        totalBytes = payload.size.toLong(),
        completedItems = 0,
        totalItems = 1,
      )

    val useEnc = securityMode != SecurityMode.COMPAT
    val pass = activePassphrase
    if (useEnc && pass.isNullOrEmpty()) {
      return@withContext Result.failure(IllegalStateException("Set a shared password in Config before sending in encrypted mode"))
    }

    try {
      val rawStream = ByteArrayOutputStream(24 + nameBytes.size + payload.size)
      rawStream.write(
        ByteBuffer.allocate(16)
          .order(ByteOrder.LITTLE_ENDIAN)
          .putLong(1L)
          .putLong(payload.size.toLong())
          .array()
      )
      rawStream.write(nameBytes)
      rawStream.write(
        ByteBuffer.allocate(8)
          .order(ByteOrder.LITTLE_ENDIAN)
          .putLong(payload.size.toLong())
          .array()
      )
      rawStream.write(payload)
      val wireBytes =
        if (useEnc && pass != null) {
          SecurityCrypto.buildEncryptedTcpEnvelope(rawStream.toByteArray(), localMachineId, pass)
        } else {
          rawStream.toByteArray()
        }

      Socket().use { socket ->
        socket.connect(InetSocketAddress(targetIp.trim(), targetPort), 6_000)
        socket.soTimeout = 15_000
        val out = BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE)
        out.write(wireBytes)
        out.flush()
      }
      addHistory(
        TransferRecord(
          id = UUID.randomUUID().toString(),
          direction = TransferDirection.TX,
          kind = TransferKind.TEXT,
          peerName = peerName,
          peerIp = targetIp,
          title = text.replace('\n', ' ').take(90),
          textContent = text,
          totalBytes = payload.size.toLong(),
          status = TransferStatus.COMPLETED,
          timestampMs = System.currentTimeMillis(),
          encrypted = useEnc,
          senderMachineId = localMachineId,
        )
      )
      _nodeInfo.update { it.copy(totalTxBytes = it.totalTxBytes + payload.size) }
      log(
        PacketLevel.TCP_TX,
        if (useEnc) "ENC_TEXT" else "TEXT",
        "Sent ${payload.size} B -> $peerName ($targetIp:$targetPort)",
      )
      Result.success(Unit)
    } catch (e: Exception) {
      log(PacketLevel.ERR, "TCP_TX", "Text send failed to $targetIp:$targetPort — ${e.message}")
      addHistory(
        TransferRecord(
          id = UUID.randomUUID().toString(),
          direction = TransferDirection.TX,
          kind = TransferKind.TEXT,
          peerName = peerName,
          peerIp = targetIp,
          title = text.replace('\n', ' ').take(90),
          textContent = text,
          totalBytes = payload.size.toLong(),
          status = TransferStatus.FAILED,
          timestampMs = System.currentTimeMillis(),
          errorMessage = e.message,
        )
      )
      Result.failure(e)
    } finally {
      _transferProgress.value = TransferProgress(active = false)
    }
  }

  /** Sends one or more selected files over a real TCP socket using the Dukto binary format. */
  suspend fun sendFiles(
    targetIp: String,
    targetPort: Int,
    peerName: String,
    files: List<PickedFileItem>,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    if (files.isEmpty()) return@withContext Result.failure(IllegalArgumentException("No files selected"))
    cancelTransferFlag.set(false)
    val totalBytes = files.sumOf { it.sizeBytes }
    val startMs = System.currentTimeMillis()
    var lastSpeedTickMs = startMs
    var sentTotal = 0L

    _transferProgress.value =
      TransferProgress(
        active = true,
        direction = TransferDirection.TX,
        peerName = peerName,
        peerIp = targetIp,
        currentFileName = files.first().displayName,
        bytesTransferred = 0L,
        totalBytes = totalBytes,
        completedItems = 0,
        totalItems = files.size,
      )

    val useEnc = securityMode != SecurityMode.COMPAT
    val pass = activePassphrase
    if (useEnc && pass.isNullOrEmpty()) {
      _transferProgress.value = TransferProgress(active = false)
      return@withContext Result.failure(IllegalStateException("Set a shared password in Config before sending in encrypted mode"))
    }
    if (useEnc && totalBytes > 48L * 1024L * 1024L) {
      _transferProgress.value = TransferProgress(active = false)
      return@withContext Result.failure(IllegalStateException("Encrypted envelope limit is 48 MB"))
    }

    try {
      Socket().use { socket ->
        socket.connect(InetSocketAddress(targetIp.trim(), targetPort), 6_000)
        socket.soTimeout = 30_000
        val out = BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE)
        val targetOut: OutputStream = if (useEnc) ByteArrayOutputStream() else out
        val header =
          ByteBuffer.allocate(16)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putLong(files.size.toLong())
            .putLong(totalBytes)
            .array()
        targetOut.write(header)

        val buf = ByteArray(BUFFER_SIZE)
        files.forEachIndexed { index, item ->
          _transferProgress.update {
            it.copy(currentFileName = item.displayName, completedItems = index)
          }
          val nameBytes =
            (NetworkUtils.sanitizeFilename(item.displayName) + "\u0000")
              .toByteArray(StandardCharsets.UTF_8)
          val sizeBytes =
            ByteBuffer.allocate(8)
              .order(ByteOrder.LITTLE_ENDIAN)
              .putLong(item.sizeBytes)
              .array()
          targetOut.write(nameBytes)
          targetOut.write(sizeBytes)

          val input =
            context.contentResolver.openInputStream(item.uri)
              ?: throw IllegalStateException("Cannot open ${item.displayName}")
          input.use { stream ->
            var remaining = item.sizeBytes
            while (remaining > 0L) {
              if (cancelTransferFlag.get()) {
                log(PacketLevel.SYS, "TCP_TX", "Transfer cancelled by user")
                addHistory(
                  TransferRecord(
                    id = UUID.randomUUID().toString(),
                    direction = TransferDirection.TX,
                    kind = TransferKind.FILE,
                    peerName = peerName,
                    peerIp = targetIp,
                    title = if (files.size == 1) item.displayName else "${item.displayName} (+${files.size - 1})",
                    totalBytes = totalBytes,
                    status = TransferStatus.CANCELLED,
                    timestampMs = System.currentTimeMillis(),
                    itemCount = files.size,
                    encrypted = useEnc,
                  )
                )
                return@withContext Result.failure(IllegalStateException("Cancelled"))
              }
              val toRead = minOf(buf.size.toLong(), remaining).toInt()
              val r = stream.read(buf, 0, toRead)
              if (r <= 0) break
              targetOut.write(buf, 0, r)
              remaining -= r
              sentTotal += r
              val now = System.currentTimeMillis()
              if (now - lastSpeedTickMs >= 100L) {
                val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                val speed = (sentTotal / elapsedSec).toLong()
                lastSpeedTickMs = now
                _transferProgress.update {
                  it.copy(bytesTransferred = sentTotal, speedBytesPerSec = speed)
                }
              }
            }
          }
        }
        if (useEnc && pass != null && targetOut is ByteArrayOutputStream) {
          val envelope =
            SecurityCrypto.buildEncryptedTcpEnvelope(targetOut.toByteArray(), localMachineId, pass)
          out.write(envelope)
        }
        out.flush()
      }

      val title =
        if (files.size == 1) files.first().displayName
        else "${files.first().displayName} (+${files.size - 1} more)"
      addHistory(
        TransferRecord(
          id = UUID.randomUUID().toString(),
          direction = TransferDirection.TX,
          kind = TransferKind.FILE,
          peerName = peerName,
          peerIp = targetIp,
          title = title,
          totalBytes = totalBytes,
          status = TransferStatus.COMPLETED,
          timestampMs = System.currentTimeMillis(),
          itemCount = files.size,
          encrypted = useEnc,
          senderMachineId = localMachineId,
        )
      )
      _nodeInfo.update { it.copy(totalTxBytes = it.totalTxBytes + sentTotal) }
      log(
        PacketLevel.TCP_TX,
        if (useEnc) "ENC_FILE" else "FILE",
        "Sent ${files.size} file(s) (${NetworkUtils.formatBytes(totalBytes)}) -> $peerName",
      )
      Result.success(Unit)
    } catch (e: Exception) {
      log(PacketLevel.ERR, "TCP_TX", "File send failed to $targetIp:$targetPort — ${e.message}")
      addHistory(
        TransferRecord(
          id = UUID.randomUUID().toString(),
          direction = TransferDirection.TX,
          kind = TransferKind.FILE,
          peerName = peerName,
          peerIp = targetIp,
          title = files.first().displayName,
          totalBytes = totalBytes,
          status = TransferStatus.FAILED,
          timestampMs = System.currentTimeMillis(),
          errorMessage = e.message,
          itemCount = files.size,
        )
      )
      Result.failure(e)
    } finally {
      _transferProgress.value = TransferProgress(active = false)
    }
  }

  fun respondIncomingPrompt(accept: Boolean) {
    activeApprovalDeferred?.complete(accept)
  }

  fun dismissLatestReceivedText() {
    _latestReceivedText.value = null
  }

  fun cancelActiveTransfer() {
    cancelTransferFlag.set(true)
  }

  fun addManualPeer(ip: String, port: Int, alias: String = "MANUAL NODE") {
    val cleanIp = ip.trim()
    upsertPeer(
      ip = cleanIp,
      port = port,
      name = alias.ifBlank { cleanIp },
      host = if (cleanIp == "127.0.0.1") "Loopback Self" else "Direct TCP",
      isManual = true,
      isLoopback = cleanIp == "127.0.0.1",
    )
    log(PacketLevel.SYS, "PEER", "Added direct target $cleanIp:$port")
  }

  fun registerWifiDirectPeer(groupOwnerIp: String, isGroupOwner: Boolean) {
    val cleanIp = groupOwnerIp.trim()
    val alias = if (isGroupOwner) "P2P-GROUP-HOST" else "P2P-OWNER"
    upsertPeer(
      ip = cleanIp,
      port = currentPort,
      name = alias,
      host = "Wi-Fi Direct (P2P)",
      isManual = true,
      isLoopback = false,
      isWifiDirect = true,
    )
    refreshNetworkState()
    if (!isGroupOwner) {
      pingPeer(cleanIp, currentPort)
    }
    log(PacketLevel.P2P, "SYNC", "Registered Wi-Fi Direct endpoint $cleanIp:$currentPort")
  }

  fun clearWifiDirectPeers() {
    _peers.update { list -> list.filterNot { it.isWifiDirect } }
    refreshNetworkState()
  }

  // ── Integrated VoIP Phone Engine (shared UDP port 4644) ────────────────────

  fun startVoipCall(peer: Peer, hasMicPermission: Boolean) {
    if (_callState.value.isActive) return
    callEndResetJob?.cancel()
    activeCallMicPermission = hasMicPermission
    val callId = ((System.currentTimeMillis() and 0x7FFFFFFF).toInt()).coerceAtLeast(1)

    val isEncrypted = securityMode != SecurityMode.COMPAT && activeUdpSessionKey != null
    _callState.value =
      VoipCallState(
        phase = CallPhase.OUTGOING_RINGING,
        callId = callId,
        peerName = peer.name,
        peerIp = peer.ip,
        peerPort = peer.port,
        isIncoming = false,
        isLoopback = peer.isLoopback || peer.ip == "127.0.0.1",
        isWifiDirect = peer.isWifiDirect,
        isMuted = false,
        isSpeakerOn = true,
        micAvailable = hasMicPermission,
        statusDetail = if (isEncrypted) "AES-256-GCM DIALING..." else "CALLING UDP:${peer.port}...",
        encrypted = isEncrypted,
        peerMachineId = peer.machineId ?: if (peer.isLoopback) localMachineId else null,
      )

    log(PacketLevel.VOIP, "0x10 INVITE", "Dialing ${peer.name} @ ${peer.ip}:${peer.port}")

    scope.launch {
      sendCallInvite(peer.ip, peer.port, callId)
      if (peer.isLoopback || peer.ip == "127.0.0.1") {
        // Real loopback UDP self-test auto-answers after short ringback so audio & RTT run live
        delay(650)
        if (_callState.value.callId == callId && _callState.value.phase == CallPhase.OUTGOING_RINGING) {
          transitionToConnected(callId, peer.ip, peer.port, hasMicPermission, isLoopbackEcho = true)
        }
      }
    }
  }

  fun answerVoipCall(hasMicPermission: Boolean) {
    val current = _callState.value
    if (current.phase != CallPhase.INCOMING_RINGING) return
    activeCallMicPermission = hasMicPermission
    scope.launch {
      sendCallControl(OPCODE_CALL_ACCEPT, current.peerIp, current.peerPort, current.callId)
      log(PacketLevel.VOIP, "0x12 ACCEPT", "Answered call from ${current.peerName}")
      transitionToConnected(
        callId = current.callId,
        ip = current.peerIp,
        port = current.peerPort,
        hasMicPermission = hasMicPermission,
        isLoopbackEcho = current.isLoopback,
      )
    }
  }

  fun rejectVoipCall() {
    val current = _callState.value
    if (current.phase != CallPhase.INCOMING_RINGING) return
    scope.launch {
      sendCallControl(OPCODE_CALL_REJECT, current.peerIp, current.peerPort, current.callId)
    }
    log(PacketLevel.VOIP, "0x13 REJECT", "Declined call from ${current.peerName}")
    addHistory(
      TransferRecord(
        id = UUID.randomUUID().toString(),
        direction = TransferDirection.RX,
        kind = TransferKind.CALL,
        peerName = current.peerName,
        peerIp = current.peerIp,
        title = "Declined voice call",
        totalBytes = 0L,
        status = TransferStatus.REJECTED,
        timestampMs = System.currentTimeMillis(),
      )
    )
    endCallInternal("DECLINED", clearAfterMs = 900)
  }

  fun hangupVoipCall() {
    val current = _callState.value
    if (!current.isActive) return
    scope.launch {
      sendCallControl(OPCODE_CALL_HANGUP, current.peerIp, current.peerPort, current.callId)
    }
    log(PacketLevel.VOIP, "0x14 HANGUP", "Ended call with ${current.peerName} (${current.durationSec}s)")
    if (current.phase == CallPhase.CONNECTED || current.phase == CallPhase.OUTGOING_RINGING) {
      addHistory(
        TransferRecord(
          id = UUID.randomUUID().toString(),
          direction = if (current.isIncoming) TransferDirection.RX else TransferDirection.TX,
          kind = TransferKind.CALL,
          peerName = current.peerName,
          peerIp = current.peerIp,
          title = "Voice call · ${formatDuration(current.durationSec)}",
          totalBytes = current.packetsSent * VoipAudioEngine.FRAME_BYTES,
          status = if (current.durationSec > 0) TransferStatus.COMPLETED else TransferStatus.CANCELLED,
          timestampMs = System.currentTimeMillis(),
        )
      )
    }
    endCallInternal("CALL ENDED", clearAfterMs = 1100)
  }

  fun toggleCallMute() {
    val next = !_callState.value.isMuted
    voipAudioEngine.setMuted(next)
    _callState.update { it.copy(isMuted = next, txLevel = if (next) 0f else it.txLevel) }
  }

  fun toggleCallSpeaker() {
    val next = !_callState.value.isSpeakerOn
    voipAudioEngine.setSpeakerphone(next)
    _callState.update { it.copy(isSpeakerOn = next) }
  }

  fun dismissEndedCall() {
    if (_callState.value.phase == CallPhase.ENDED) {
      _callState.value = VoipCallState()
    }
  }

  private fun transitionToConnected(
    callId: Int,
    ip: String,
    port: Int,
    hasMicPermission: Boolean,
    isLoopbackEcho: Boolean,
  ) {
    _callState.update {
      it.copy(
        phase = CallPhase.CONNECTED,
        durationSec = 0L,
        micAvailable = hasMicPermission,
        statusDetail = if (isLoopbackEcho) "LOOPBACK ECHO LIVE" else "PCM 16kHz LIVE",
      )
    }
    startCallLoops(callId, ip, port)
    voipAudioEngine.start(
      speakerOn = _callState.value.isSpeakerOn,
      hasMicPermission = hasMicPermission,
      onOutgoingFrame = { pcm, level ->
        if (pcm.isNotEmpty()) {
          sendVoiceFrame(ip, port, callId, pcm)
          _callState.update { st ->
            st.copy(txLevel = level, packetsSent = st.packetsSent + 1)
          }
        } else {
          _callState.update { st -> st.copy(txLevel = 0f) }
        }
      },
      onMicStatusChanged = { available, note ->
        _callState.update { it.copy(micAvailable = available, statusDetail = note) }
        log(PacketLevel.VOIP, "AUDIO", note)
      },
    )
  }

  private fun startCallLoops(callId: Int, ip: String, port: Int) {
    callTimerJob?.cancel()
    callPingJob?.cancel()
    callTimerJob =
      scope.launch {
        while (isActive && _callState.value.phase == CallPhase.CONNECTED && _callState.value.callId == callId) {
          delay(1_000L)
          _callState.update { it.copy(durationSec = it.durationSec + 1L) }
        }
      }
    callPingJob =
      scope.launch {
        while (isActive && _callState.value.phase == CallPhase.CONNECTED && _callState.value.callId == callId) {
          sendCallPing(ip, port, callId)
          delay(2_000L)
        }
      }
  }

  private fun endCallInternal(reason: String, clearAfterMs: Long) {
    callTimerJob?.cancel()
    callPingJob?.cancel()
    voipAudioEngine.stop()
    _callState.update {
      it.copy(
        phase = CallPhase.ENDED,
        txLevel = 0f,
        rxLevel = 0f,
        statusDetail = reason,
      )
    }
    callEndResetJob?.cancel()
    callEndResetJob =
      scope.launch {
        delay(clearAfterMs)
        if (_callState.value.phase == CallPhase.ENDED) {
          _callState.value = VoipCallState()
        }
      }
  }

  private fun handleVoipUdpPacket(
    opcode: Byte,
    data: ByteArray,
    length: Int,
    senderIp: String,
    senderPort: Int,
    encrypted: Boolean,
    senderMachineId: String?,
  ) {
    if (length < 5) return
    val callId = ByteBuffer.wrap(data, 1, 4).order(ByteOrder.LITTLE_ENDIAN).int
    val current = _callState.value

    when (opcode) {
      OPCODE_CALL_INVITE -> {
        if (length < 7) return
        // Ignore our own loopback invite since startVoipCall handles loopback self-answer
        if (senderIp == "127.0.0.1" && current.callId == callId && current.phase == CallPhase.OUTGOING_RINGING) {
          return
        }
        val remotePort =
          ByteBuffer.wrap(data, 5, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
        val targetPort = if (remotePort in 1..65535) remotePort else currentPort
        val callerName =
          if (length > 7) String(data, 7, length - 7, StandardCharsets.UTF_8).trim().ifEmpty { senderIp }
          else senderIp

        if (current.isActive) {
          scope.launch { sendCallControl(OPCODE_CALL_REJECT, senderIp, targetPort, callId) }
          log(PacketLevel.VOIP, "BUSY", "Auto-declined concurrent call from $callerName")
          return
        }

        val matchedPeer = _peers.value.firstOrNull { it.ip == senderIp }
        _callState.value =
          VoipCallState(
            phase = CallPhase.INCOMING_RINGING,
            callId = callId,
            peerName = matchedPeer?.name ?: callerName,
            peerIp = senderIp,
            peerPort = targetPort,
            isIncoming = true,
            isLoopback = senderIp == "127.0.0.1",
            isWifiDirect = matchedPeer?.isWifiDirect == true,
            statusDetail = if (encrypted) "AES-256 INCOMING" else "INCOMING UDP:$targetPort",
            encrypted = encrypted,
            peerMachineId = senderMachineId ?: matchedPeer?.machineId,
          )
        scope.launch { sendCallControl(OPCODE_CALL_RINGING, senderIp, targetPort, callId) }
        log(PacketLevel.VOIP, "0x10 RING", "Incoming call from $callerName ($senderIp:$targetPort)")
      }

      OPCODE_CALL_RINGING -> {
        if (current.callId == callId && current.phase == CallPhase.OUTGOING_RINGING) {
          _callState.update { it.copy(statusDetail = "RINGING REMOTE...") }
          log(PacketLevel.VOIP, "0x11 RING", "Remote peer ringing")
        }
      }

      OPCODE_CALL_ACCEPT -> {
        if (current.callId == callId && current.phase == CallPhase.OUTGOING_RINGING) {
          log(PacketLevel.VOIP, "0x12 ACCEPT", "${current.peerName} answered")
          transitionToConnected(
            callId = callId,
            ip = current.peerIp,
            port = current.peerPort,
            hasMicPermission = activeCallMicPermission,
            isLoopbackEcho = current.isLoopback,
          )
        }
      }

      OPCODE_CALL_REJECT -> {
        if (current.callId == callId && current.isActive) {
          log(PacketLevel.VOIP, "0x13 REJECT", "Call rejected by ${current.peerName}")
          endCallInternal("REJECTED", clearAfterMs = 1200)
        }
      }

      OPCODE_CALL_HANGUP -> {
        if (current.callId == callId && current.isActive) {
          log(PacketLevel.VOIP, "0x14 HANGUP", "${current.peerName} hung up")
          addHistory(
            TransferRecord(
              id = UUID.randomUUID().toString(),
              direction = if (current.isIncoming) TransferDirection.RX else TransferDirection.TX,
              kind = TransferKind.CALL,
              peerName = current.peerName,
              peerIp = current.peerIp,
              title = "Voice call · ${formatDuration(current.durationSec)}",
              totalBytes = current.packetsReceived * VoipAudioEngine.FRAME_BYTES,
              status = TransferStatus.COMPLETED,
              timestampMs = System.currentTimeMillis(),
            )
          )
          endCallInternal("REMOTE ENDED", clearAfterMs = 1200)
        }
      }

      OPCODE_VOICE_FRAME -> {
        if (current.callId != callId || current.phase != CallPhase.CONNECTED) return
        if (length <= 9) return
        val pcm = data.copyOfRange(9, length)
        val level = voipAudioEngine.playIncomingFrame(pcm)
        _callState.update { it.copy(rxLevel = level, packetsReceived = it.packetsReceived + 1) }
      }

      OPCODE_CALL_PING -> {
        if (length < 13) return
        val ts = ByteBuffer.wrap(data, 5, 8).order(ByteOrder.LITTLE_ENDIAN).long
        sendCallPong(senderIp, senderPort, callId, ts)
      }

      OPCODE_CALL_PONG -> {
        if (current.callId != callId || length < 13) return
        val ts = ByteBuffer.wrap(data, 5, 8).order(ByteOrder.LITTLE_ENDIAN).long
        val rtt = (System.currentTimeMillis() - ts).coerceIn(0L, 9999L).toInt()
        _callState.update { it.copy(rttMs = rtt) }
      }
    }
  }

  private fun sendUdpVoip(ip: String, port: Int, rawPayload: ByteArray) {
    val sock = udpSocket ?: return
    if (sock.isClosed) return
    val key = activeUdpSessionKey
    val wire =
      if (securityMode != SecurityMode.COMPAT && key != null) {
        SecurityCrypto.encryptUdpPacket(rawPayload, localMachineId, key)
      } else {
        rawPayload
      }
    runCatching { sock.send(DatagramPacket(wire, wire.size, InetAddress.getByName(ip), port)) }
  }

  private fun sendCallInvite(ip: String, port: Int, callId: Int) {
    val aliasBytes = currentAlias.toByteArray(StandardCharsets.UTF_8)
    val payload =
      ByteBuffer.allocate(7 + aliasBytes.size)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put(OPCODE_CALL_INVITE)
        .putInt(callId)
        .putShort(currentPort.toShort())
        .put(aliasBytes)
        .array()
    sendUdpVoip(ip, port, payload)
  }

  private fun sendCallControl(opcode: Byte, ip: String, port: Int, callId: Int) {
    val payload =
      ByteBuffer.allocate(5)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put(opcode)
        .putInt(callId)
        .array()
    sendUdpVoip(ip, port, payload)
  }

  private fun sendVoiceFrame(ip: String, port: Int, callId: Int, pcm: ByteArray) {
    val seq = voiceSeqGen.getAndIncrement().toInt()
    val payload =
      ByteBuffer.allocate(9 + pcm.size)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put(OPCODE_VOICE_FRAME)
        .putInt(callId)
        .putInt(seq)
        .put(pcm)
        .array()
    sendUdpVoip(ip, port, payload)
  }

  private fun sendCallPing(ip: String, port: Int, callId: Int) {
    val payload =
      ByteBuffer.allocate(13)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put(OPCODE_CALL_PING)
        .putInt(callId)
        .putLong(System.currentTimeMillis())
        .array()
    sendUdpVoip(ip, port, payload)
  }

  private fun sendCallPong(ip: String, port: Int, callId: Int, ts: Long) {
    val payload =
      ByteBuffer.allocate(13)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put(OPCODE_CALL_PONG)
        .putInt(callId)
        .putLong(ts)
        .array()
    sendUdpVoip(ip, port, payload)
  }

  private fun formatDuration(sec: Long): String {
    val m = sec / 60
    val s = sec % 60
    return "%02d:%02d".format(m, s)
  }

  fun clearLogs() {
    _logs.value = emptyList()
  }

  fun clearHistory() {
    _history.value = emptyList()
  }

  fun deleteHistoryItem(id: String) {
    _history.update { list -> list.filterNot { it.id == id } }
  }

  private fun upsertPeer(
    ip: String,
    port: Int,
    name: String,
    host: String,
    isManual: Boolean = false,
    isLoopback: Boolean = false,
    isWifiDirect: Boolean = false,
    machineId: String? = null,
    authStatus: PeerAuthStatus? = null,
  ) {
    val id = "$ip:$port"
    val now = System.currentTimeMillis()
    _peers.update { list ->
      val existing = list.find { it.id == id }
      val resolvedMachineId = machineId ?: existing?.machineId ?: if (isLoopback) localMachineId else null
      val resolvedAuth =
        authStatus
          ?: when {
            isLoopback -> PeerAuthStatus.TRUSTED
            resolvedMachineId != null && isMachineTrusted(resolvedMachineId) -> PeerAuthStatus.TRUSTED
            else -> existing?.authStatus ?: PeerAuthStatus.UNVERIFIED
          }
      val updated =
        Peer(
          id = id,
          name = name,
          host = host,
          os = host,
          ip = ip,
          port = port,
          lastSeenMs = now,
          isManual = isManual || existing?.isManual == true,
          isLoopback = isLoopback || existing?.isLoopback == true,
          isWifiDirect = isWifiDirect || existing?.isWifiDirect == true,
          machineId = resolvedMachineId,
          authStatus = resolvedAuth,
        )
      if (existing != null) {
        list.map { if (it.id == id) updated else it }
      } else {
        list + updated
      }
    }
  }

  private fun removePeerByIp(ip: String) {
    _peers.update { list -> list.filterNot { it.ip == ip && !it.isManual && !it.isWifiDirect } }
  }

  private fun startPruneLoop() {
    pruneJob =
      scope.launch {
        while (isActive) {
          delay(20_000L)
          val cutoff = System.currentTimeMillis() - PEER_STALE_TIMEOUT_MS
          _peers.update { list ->
            list.filter { it.isManual || it.isLoopback || it.isWifiDirect || it.lastSeenMs >= cutoff }
          }
        }
      }
  }

  private fun addHistory(record: TransferRecord) {
    _history.update { (listOf(record) + it).take(MAX_HISTORY_ENTRIES) }
  }

  fun log(level: PacketLevel, tag: String, message: String) {
    val entry =
      PacketLogEntry(
        id = logIdGen.getAndIncrement(),
        timestampMs = System.currentTimeMillis(),
        level = level,
        tag = tag,
        message = message,
      )
    _logs.update { (listOf(entry) + it).take(MAX_LOG_ENTRIES) }
  }

  private fun readExactly(input: InputStream, count: Int): ByteArray? {
    val out = ByteArray(count)
    var offset = 0
    while (offset < count) {
      val r = input.read(out, offset, count - offset)
      if (r < 0) return null
      offset += r
    }
    return out
  }

  private fun readNullTerminatedUtf8(input: InputStream): String? {
    val out = ByteArrayOutputStream(128)
    while (out.size() < 4096) {
      val b = input.read()
      if (b < 0) return null
      if (b == 0) break
      out.write(b)
    }
    return String(out.toByteArray(), StandardCharsets.UTF_8)
  }

  private suspend fun stopInternal(sendGoodbye: Boolean) {
    callTimerJob?.cancel()
    callPingJob?.cancel()
    voipAudioEngine.stop()
    if (sendGoodbye) runCatching { sendGoodbye() }
    pruneJob?.cancelAndJoin()
    udpSocket?.close()
    tcpServerSocket?.close()
    udpJob?.cancelAndJoin()
    tcpJob?.cancelAndJoin()
    udpSocket = null
    tcpServerSocket = null
    releaseMulticastLock()
    _nodeInfo.update { it.copy(udpListening = false, tcpListening = false) }
  }

  fun shutdown() {
    voipAudioEngine.stop()
    scope.launch { stopInternal(sendGoodbye = true) }
  }
}
