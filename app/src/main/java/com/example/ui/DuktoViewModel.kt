package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppSettings
import com.example.data.CallPhase
import com.example.data.DuktoProtocolEngine
import com.example.data.DuktoRuntimeHolder
import com.example.data.IncomingTransferPrompt
import com.example.data.LocalNodeInfo
import com.example.data.NetworkUtils
import com.example.data.PacketLevel
import com.example.data.PacketLogEntry
import com.example.data.Peer
import com.example.data.PendingTrustPrompt
import com.example.data.PickedFileItem
import com.example.data.SecurityMode
import com.example.data.SecurityState
import com.example.data.SettingsStore
import com.example.data.TransferProgress
import com.example.data.TransferRecord
import com.example.data.TrustedMachine
import com.example.data.VoipCallState
import com.example.data.WifiDirectDeviceItem
import com.example.data.WifiDirectManager
import com.example.data.WifiDirectState
import com.example.service.CallActionBus
import com.example.service.DuktoBackgroundService
import com.example.service.VoipCallService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DuktoTab {
  RADAR,
  TRANSFER,
  LOGS,
  CONFIG,
}

enum class TransferMode {
  FILES,
  MEDIA,
  TEXT,
}

class DuktoViewModel(application: Application) : AndroidViewModel(application) {
  private val settingsStore: SettingsStore = DuktoRuntimeHolder.getSettingsStore(application)
  private val engine: DuktoProtocolEngine = DuktoRuntimeHolder.getEngine(application)
  private val wifiDirectManager =
    WifiDirectManager(
      context = application,
      onLog = { level, tag, msg -> engine.log(level, tag, msg) },
      onGroupConnected = { goIp, isGo ->
        engine.registerWifiDirectPeer(goIp, isGo)
        _snackbarEvents.tryEmit("Wi-Fi Direct linked: $goIp")
      },
      onGroupDisconnected = {
        engine.clearWifiDirectPeers()
      },
    )

  val settings: StateFlow<AppSettings> =
    settingsStore.settingsFlow.stateIn(
      scope = viewModelScope,
      started = SharingStarted.Eagerly,
      initialValue = AppSettings(),
    )

  val securityState: StateFlow<SecurityState> =
    settingsStore.securityStateFlow.stateIn(
      scope = viewModelScope,
      started = SharingStarted.Eagerly,
      initialValue = SecurityState(),
    )

  val peers: StateFlow<List<Peer>> = engine.peers
  val nodeInfo: StateFlow<LocalNodeInfo> = engine.nodeInfo
  val transferProgress: StateFlow<TransferProgress> = engine.transferProgress
  val history: StateFlow<List<TransferRecord>> = engine.history
  val logs: StateFlow<List<PacketLogEntry>> = engine.logs
  val incomingPrompt: StateFlow<IncomingTransferPrompt?> = engine.incomingPrompt
  val pendingTrustPrompt: StateFlow<PendingTrustPrompt?> = engine.pendingTrustPrompt
  val latestReceivedText: StateFlow<TransferRecord?> = engine.latestReceivedText
  val callState: StateFlow<VoipCallState> = engine.callState
  val wifiDirectState: StateFlow<WifiDirectState> = wifiDirectManager.state
  val backgroundServiceRunning: StateFlow<Boolean> = DuktoRuntimeHolder.isBackgroundRunning

  private val _currentTab = MutableStateFlow(DuktoTab.RADAR)
  val currentTab: StateFlow<DuktoTab> = _currentTab.asStateFlow()

  private val _selectedPeer = MutableStateFlow<Peer?>(null)
  val selectedPeer: StateFlow<Peer?> = _selectedPeer.asStateFlow()

  private val _transferMode = MutableStateFlow(TransferMode.FILES)
  val transferMode: StateFlow<TransferMode> = _transferMode.asStateFlow()

  private val _stagedFiles = MutableStateFlow<List<PickedFileItem>>(emptyList())
  val stagedFiles: StateFlow<List<PickedFileItem>> = _stagedFiles.asStateFlow()

  private val _textDraft = MutableStateFlow("")
  val textDraft: StateFlow<String> = _textDraft.asStateFlow()

  private val _callOverlayExpanded = MutableStateFlow(false)
  val callOverlayExpanded: StateFlow<Boolean> = _callOverlayExpanded.asStateFlow()

  private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
  val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

  init {
    wifiDirectManager.register()

    viewModelScope.launch {
      settingsStore.ensureMachineIdentity()
      securityState.collect { sec ->
        val pass = if (sec.passwordConfigured) settingsStore.loadUnsealedPassphrase() else null
        engine.updateSecurityConfig(
          mode = sec.mode,
          machineId = sec.machineId,
          passphrase = pass,
          trustedMachineIds = sec.trustedMachines.mapTo(mutableSetOf()) { it.machineId },
        )
      }
    }

    viewModelScope.launch {
      settings.collect { cfg ->
        engine.setAutoAccept(cfg.autoAcceptIncoming)
        engine.startOrRestart(cfg.nodeAlias, cfg.port)
        if (cfg.backgroundModeEnabled) {
          DuktoBackgroundService.start(getApplication(), cfg.backgroundKeepWifiLock)
        } else {
          DuktoBackgroundService.stop(getApplication())
        }
      }
    }

    // Automatically manage VoipCallService foreground lifecycle & overlay expansion
    viewModelScope.launch {
      var wasActive = false
      engine.callState.collect { st ->
        if (st.phase == CallPhase.INCOMING_RINGING && !wasActive) {
          _callOverlayExpanded.value = true
        }
        if (st.phase == CallPhase.CONNECTED) {
          VoipCallService.start(
            context = getApplication(),
            peerName = st.peerName,
            peerIp = st.peerIp,
            status = st.statusDetail.ifBlank { "Connected · UDP ${st.peerPort}" },
          )
        } else if (st.phase == CallPhase.IDLE || st.phase == CallPhase.ENDED) {
          VoipCallService.stop(getApplication())
          if (st.phase == CallPhase.IDLE) {
            _callOverlayExpanded.value = false
          }
        }
        wasActive = st.isActive
      }
    }

    // Listen to Hang Up taps from the ongoing call notification
    viewModelScope.launch {
      CallActionBus.hangupEvents.collect {
        engine.hangupVoipCall()
      }
    }
  }

  fun selectTab(tab: DuktoTab) {
    _currentTab.value = tab
  }

  fun setTransferMode(mode: TransferMode) {
    _transferMode.value = mode
  }

  fun selectTargetPeer(peer: Peer, jumpToTransfer: Boolean = false, mode: TransferMode? = null) {
    _selectedPeer.value = peer
    if (mode != null) _transferMode.value = mode
    if (jumpToTransfer) _currentTab.value = DuktoTab.TRANSFER
  }

  fun scanLan() {
    engine.broadcastHello()
    _snackbarEvents.tryEmit("Broadcast HELLO sent on UDP ${settings.value.port}")
  }

  fun addManualPeer(ip: String, port: Int, alias: String) {
    val cleanIp = ip.trim()
    if (!NetworkUtils.isValidIpv4(cleanIp)) {
      _snackbarEvents.tryEmit("Invalid IPv4 address")
      return
    }
    val validPort = port.coerceIn(AppSettings.MIN_PORT, AppSettings.MAX_PORT)
    engine.addManualPeer(cleanIp, validPort, alias.trim())
    val peer =
      Peer(
        id = "$cleanIp:$validPort",
        name = alias.trim().ifEmpty { cleanIp },
        host = if (cleanIp == "127.0.0.1") "Loopback Self" else "Direct TCP",
        os = "LAN",
        ip = cleanIp,
        port = validPort,
        lastSeenMs = System.currentTimeMillis(),
        isManual = true,
        isLoopback = cleanIp == "127.0.0.1",
      )
    _selectedPeer.value = peer
    _snackbarEvents.tryEmit("Target locked: $cleanIp:$validPort")
  }

  fun addLoopbackNodeAndTarget() {
    val port = settings.value.port
    addManualPeer("127.0.0.1", port, "LOOPBACK-SELF")
    _transferMode.value = TransferMode.TEXT
    if (_textDraft.value.isBlank()) {
      _textDraft.value = "PING // Dukto Cyber local TCP:$port loopback verified."
    }
    _currentTab.value = DuktoTab.TRANSFER
  }

  fun pingPeer(peer: Peer) {
    engine.pingPeer(peer.ip, peer.port)
    _snackbarEvents.tryEmit("Ping sent to ${peer.name}")
  }

  // ── VoIP Call Actions ──────────────────────────────────────────────────────

  fun startCall(peer: Peer, hasMicPermission: Boolean) {
    _selectedPeer.value = peer
    _callOverlayExpanded.value = true
    engine.startVoipCall(peer, hasMicPermission)
  }

  fun startLoopbackCall(hasMicPermission: Boolean) {
    val port = settings.value.port
    val selfPeer =
      Peer(
        id = "127.0.0.1:$port",
        name = "LOOPBACK-SELF",
        host = "Loopback Echo",
        os = "Android",
        ip = "127.0.0.1",
        port = port,
        lastSeenMs = System.currentTimeMillis(),
        isManual = true,
        isLoopback = true,
      )
    engine.addManualPeer("127.0.0.1", port, "LOOPBACK-SELF")
    startCall(selfPeer, hasMicPermission)
  }

  fun answerCall(hasMicPermission: Boolean) {
    _callOverlayExpanded.value = true
    engine.answerVoipCall(hasMicPermission)
  }

  fun rejectCall() {
    engine.rejectVoipCall()
  }

  fun hangupCall() {
    engine.hangupVoipCall()
  }

  fun toggleCallMute() {
    engine.toggleCallMute()
  }

  fun toggleCallSpeaker() {
    engine.toggleCallSpeaker()
  }

  fun setCallOverlayExpanded(expanded: Boolean) {
    _callOverlayExpanded.value = expanded
  }

  fun jumpToTransferDuringCall() {
    val st = engine.callState.value
    if (st.peerIp.isNotBlank()) {
      val existing = peers.value.firstOrNull { it.ip == st.peerIp }
      _selectedPeer.value =
        existing
          ?: Peer(
            id = "${st.peerIp}:${st.peerPort}",
            name = st.peerName,
            host = if (st.isWifiDirect) "Wi-Fi Direct (P2P)" else "Active Call Peer",
            os = "LAN",
            ip = st.peerIp,
            port = st.peerPort,
            lastSeenMs = System.currentTimeMillis(),
            isManual = true,
            isLoopback = st.isLoopback,
            isWifiDirect = st.isWifiDirect,
          )
    }
    _callOverlayExpanded.value = false
    _transferMode.value = TransferMode.FILES
    _currentTab.value = DuktoTab.TRANSFER
  }

  // ── Wi-Fi Direct Actions ───────────────────────────────────────────────────

  fun discoverWifiDirectPeers() {
    wifiDirectManager.discoverPeers { res ->
      if (res.isFailure) {
        _snackbarEvents.tryEmit("Wi-Fi Direct: ${res.exceptionOrNull()?.message}")
      } else {
        _snackbarEvents.tryEmit("Scanning Wi-Fi Direct peers...")
      }
    }
  }

  fun hostWifiDirectGroup() {
    wifiDirectManager.createGroup { res ->
      if (res.isFailure) {
        _snackbarEvents.tryEmit("Host failed: ${res.exceptionOrNull()?.message}")
      } else {
        _snackbarEvents.tryEmit("Creating router-free Wi-Fi Direct group...")
      }
    }
  }

  fun connectWifiDirectDevice(device: WifiDirectDeviceItem) {
    wifiDirectManager.connectToDevice(device) { res ->
      if (res.isFailure) {
        _snackbarEvents.tryEmit("P2P connect failed: ${res.exceptionOrNull()?.message}")
      } else {
        _snackbarEvents.tryEmit("Connecting to ${device.deviceName}...")
      }
    }
  }

  fun disconnectWifiDirect() {
    wifiDirectManager.disconnect { res ->
      if (res.isFailure) {
        _snackbarEvents.tryEmit("P2P disconnect failed: ${res.exceptionOrNull()?.message}")
      } else {
        _snackbarEvents.tryEmit("Wi-Fi Direct disconnected")
      }
    }
  }

  // ── File & Text Transfer Actions ───────────────────────────────────────────

  fun updateTextDraft(value: String) {
    _textDraft.value = value
  }

  fun stageUris(uris: List<Uri>) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      val resolved =
        withContext(Dispatchers.IO) {
          uris.mapNotNull { uri -> NetworkUtils.resolvePickedFile(getApplication(), uri) }
        }
      if (resolved.isEmpty()) {
        _snackbarEvents.tryEmit("Could not read selected file(s)")
        return@launch
      }
      _stagedFiles.update { current ->
        val existingUris = current.mapTo(mutableSetOf()) { it.uri }
        current + resolved.filter { it.uri !in existingUris }
      }
      _snackbarEvents.tryEmit("Staged ${resolved.size} item(s)")
    }
  }

  fun removeStagedFile(uri: Uri) {
    _stagedFiles.update { list -> list.filterNot { it.uri == uri } }
  }

  fun clearStagedFiles() {
    _stagedFiles.value = emptyList()
  }

  fun sendTextToSelected() {
    val target = _selectedPeer.value
    if (target == null) {
      _snackbarEvents.tryEmit("Select or add a target IP first")
      return
    }
    val payload = _textDraft.value.trim()
    if (payload.isEmpty()) {
      _snackbarEvents.tryEmit("Enter a text snippet to transmit")
      return
    }
    viewModelScope.launch {
      val res = engine.sendText(target.ip, target.port, target.name, payload)
      if (res.isSuccess) {
        _snackbarEvents.tryEmit("Text transmitted to ${target.name}")
      } else {
        _snackbarEvents.tryEmit("TX failed: ${res.exceptionOrNull()?.message ?: "Unknown error"}")
      }
    }
  }

  fun sendStagedFilesToSelected() {
    val target = _selectedPeer.value
    if (target == null) {
      _snackbarEvents.tryEmit("Select or add a target IP first")
      return
    }
    val files = _stagedFiles.value
    if (files.isEmpty()) {
      _snackbarEvents.tryEmit("Select at least one file or media item")
      return
    }
    viewModelScope.launch {
      val res = engine.sendFiles(target.ip, target.port, target.name, files)
      if (res.isSuccess) {
        _stagedFiles.value = emptyList()
        _snackbarEvents.tryEmit("Sent ${files.size} item(s) to ${target.name}")
      } else {
        _snackbarEvents.tryEmit("TX failed: ${res.exceptionOrNull()?.message ?: "Cancelled"}")
      }
    }
  }

  fun cancelTransfer() {
    engine.cancelActiveTransfer()
  }

  fun respondIncomingPrompt(accept: Boolean) {
    engine.respondIncomingPrompt(accept)
  }

  fun dismissLatestReceivedText() {
    engine.dismissLatestReceivedText()
  }

  fun deleteHistoryItem(id: String) {
    engine.deleteHistoryItem(id)
  }

  fun clearHistory() {
    engine.clearHistory()
    _snackbarEvents.tryEmit("Transfer history cleared")
  }

  fun clearLogs() {
    engine.clearLogs()
  }

  // ── Security, Password & Machine Auth ID Actions ───────────────────────────

  fun setSecurityMode(mode: SecurityMode) {
    if (mode != SecurityMode.COMPAT && !securityState.value.passwordConfigured) {
      _snackbarEvents.tryEmit("Set a shared passphrase first to enable ${mode.shortBadge}")
      return
    }
    viewModelScope.launch {
      settingsStore.updateSecurityMode(mode)
      _snackbarEvents.tryEmit("Security mode: ${mode.label}")
    }
  }

  fun savePassphrase(passphrase: String) {
    val clean = passphrase.trim()
    if (clean.length < 4) {
      _snackbarEvents.tryEmit("Passphrase must be at least 4 characters")
      return
    }
    viewModelScope.launch {
      val ok = settingsStore.savePassphrase(clean)
      if (ok) {
        _snackbarEvents.tryEmit("Passphrase sealed in Android Keystore")
      } else {
        _snackbarEvents.tryEmit("Failed to seal passphrase")
      }
    }
  }

  fun clearPassphrase() {
    viewModelScope.launch {
      settingsStore.clearPassphrase()
      _snackbarEvents.tryEmit("Passphrase cleared — reverted to Open LAN")
    }
  }

  fun rotateMachineId() {
    viewModelScope.launch {
      val (newId, _) = settingsStore.rotateMachineIdentity()
      _snackbarEvents.tryEmit("New Machine Auth ID: $newId")
    }
  }

  fun trustMachine(machineId: String, label: String, lastIp: String = "") {
    val norm = machineId.trim().uppercase()
    if (!com.example.data.SecurityCrypto.isValidMachineId(norm)) {
      _snackbarEvents.tryEmit("ID format must be DKT-XXXX-XXXX-XXXX-XXXX")
      return
    }
    viewModelScope.launch {
      settingsStore.addOrUpdateTrustedMachine(
        TrustedMachine(
          machineId = norm,
          label = label.trim().ifEmpty { norm },
          lastIp = lastIp,
          trustedAtMs = System.currentTimeMillis(),
        )
      )
      engine.dismissPendingTrustPrompt()
      _snackbarEvents.tryEmit("Trusted Machine ID: $norm")
    }
  }

  fun revokeTrustedMachine(machineId: String) {
    viewModelScope.launch {
      settingsStore.removeTrustedMachine(machineId)
      _snackbarEvents.tryEmit("Revoked trust for $machineId")
    }
  }

  fun dismissPendingTrustPrompt() {
    engine.dismissPendingTrustPrompt()
  }

  fun saveAlias(alias: String) {
    viewModelScope.launch {
      settingsStore.updateNodeAlias(alias)
      _snackbarEvents.tryEmit("Node alias updated")
    }
  }

  fun savePort(portText: String) {
    val parsed = portText.trim().toIntOrNull()
    if (parsed == null || parsed !in AppSettings.MIN_PORT..AppSettings.MAX_PORT) {
      _snackbarEvents.tryEmit("Port must be ${AppSettings.MIN_PORT}–${AppSettings.MAX_PORT}")
      return
    }
    viewModelScope.launch {
      settingsStore.updatePort(parsed)
      engine.log(PacketLevel.SYS, "CONFIG", "Port updated to $parsed")
      _snackbarEvents.tryEmit("Rebinding listeners on port $parsed")
    }
  }

  fun toggleAutoAccept(enabled: Boolean) {
    viewModelScope.launch { settingsStore.updateAutoAccept(enabled) }
  }

  fun toggleScanlines(enabled: Boolean) {
    viewModelScope.launch { settingsStore.updateScanlines(enabled) }
  }

  fun toggleGridBackdrop(enabled: Boolean) {
    viewModelScope.launch { settingsStore.updateGridBackdrop(enabled) }
  }

  fun toggleBackgroundMode(enabled: Boolean) {
    viewModelScope.launch {
      settingsStore.updateBackgroundMode(enabled)
      if (enabled) {
        DuktoBackgroundService.start(getApplication(), settings.value.backgroundKeepWifiLock)
        engine.log(PacketLevel.SYS, "BG", "Background node listening enabled")
        _snackbarEvents.tryEmit("Background work enabled — node stays live")
      } else {
        DuktoBackgroundService.stop(getApplication())
        engine.log(PacketLevel.SYS, "BG", "Background node listening disabled")
        _snackbarEvents.tryEmit("Background work disabled")
      }
    }
  }

  fun toggleBackgroundWifiLock(enabled: Boolean) {
    viewModelScope.launch {
      settingsStore.updateBackgroundKeepWifiLock(enabled)
      if (settings.value.backgroundModeEnabled) {
        DuktoBackgroundService.updateWifiLock(getApplication(), enabled)
      }
      _snackbarEvents.tryEmit(
        if (enabled) "Low-latency Wi-Fi lock active" else "Wi-Fi lock released (battery saver)"
      )
    }
  }

  fun notifyMessage(message: String) {
    _snackbarEvents.tryEmit(message)
  }

  override fun onCleared() {
    wifiDirectManager.unregister()
    val keepAlive = settings.value.backgroundModeEnabled || callState.value.isActive
    if (!keepAlive) {
      VoipCallService.stop(getApplication())
      DuktoBackgroundService.stop(getApplication())
      DuktoRuntimeHolder.setUiAttached(false)
      DuktoRuntimeHolder.shutdownIfIdle()
    }
    super.onCleared()
  }
}
