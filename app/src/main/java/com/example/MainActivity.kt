package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.CallPhase
import com.example.data.DuktoRuntimeHolder
import com.example.data.Peer
import com.example.ui.DuktoTab
import com.example.ui.DuktoViewModel
import com.example.ui.TransferMode
import com.example.ui.components.CyberBackdrop
import com.example.ui.components.CyberStatusPill
import com.example.ui.screens.ActiveCallMiniBar
import com.example.ui.screens.ConfigScreen
import com.example.ui.screens.DirectIpDialog
import com.example.ui.screens.IncomingTransferDialog
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.PeerActionDialog
import com.example.ui.screens.PendingTrustDialog
import com.example.ui.screens.RadarScreen
import com.example.ui.screens.ReceivedTextDialog
import com.example.ui.screens.TransferScreen
import com.example.ui.screens.VoipCallOverlay
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyberSurface
import com.example.ui.theme.CyberSurfaceRaised
import com.example.ui.theme.CyberTextMuted
import com.example.ui.theme.CyberTextPrimary
import com.example.ui.theme.CyberVoid
import com.example.ui.theme.DuktoCyberTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.OrbitronFamily

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )
    setContent {
      DuktoCyberTheme {
        DuktoCyberApp()
      }
    }
  }
}

@Composable
fun DuktoCyberApp(vm: DuktoViewModel = viewModel()) {
  val context = LocalContext.current
  val settings by vm.settings.collectAsStateWithLifecycle()
  val securityState by vm.securityState.collectAsStateWithLifecycle()
  val peers by vm.peers.collectAsStateWithLifecycle()
  val nodeInfo by vm.nodeInfo.collectAsStateWithLifecycle()
  val transferProgress by vm.transferProgress.collectAsStateWithLifecycle()
  val history by vm.history.collectAsStateWithLifecycle()
  val logs by vm.logs.collectAsStateWithLifecycle()
  val currentTab by vm.currentTab.collectAsStateWithLifecycle()
  val selectedPeer by vm.selectedPeer.collectAsStateWithLifecycle()
  val transferMode by vm.transferMode.collectAsStateWithLifecycle()
  val stagedFiles by vm.stagedFiles.collectAsStateWithLifecycle()
  val textDraft by vm.textDraft.collectAsStateWithLifecycle()
  val incomingPrompt by vm.incomingPrompt.collectAsStateWithLifecycle()
  val pendingTrustPrompt by vm.pendingTrustPrompt.collectAsStateWithLifecycle()
  val latestReceivedText by vm.latestReceivedText.collectAsStateWithLifecycle()
  val callState by vm.callState.collectAsStateWithLifecycle()
  val callOverlayExpanded by vm.callOverlayExpanded.collectAsStateWithLifecycle()
  val wifiDirectState by vm.wifiDirectState.collectAsStateWithLifecycle()
  val backgroundServiceRunning by vm.backgroundServiceRunning.collectAsStateWithLifecycle()

  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> DuktoRuntimeHolder.setUiAttached(true)
        Lifecycle.Event.ON_STOP -> DuktoRuntimeHolder.setUiAttached(false)
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      DuktoRuntimeHolder.setUiAttached(false)
    }
  }

  val notifPermLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
      if (granted) {
        vm.notifyMessage("Background alerts enabled")
      } else {
        vm.notifyMessage("Notification permission denied — status bar icon may be hidden")
      }
    }

  val snackbarHostState = remember { SnackbarHostState() }
  var showDirectIpDialog by remember { mutableStateOf(false) }
  var peerActionTarget by remember { mutableStateOf<Peer?>(null) }

  // Pending actions waiting for runtime permission grant
  var pendingCallAction by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
  var pendingWifiDirectAction by remember { mutableStateOf<(() -> Unit)?>(null) }

  val callPermLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
      val hasMic =
        grants[Manifest.permission.RECORD_AUDIO] == true ||
          ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
      if (!hasMic) {
        vm.notifyMessage("Mic permission denied — starting call in listen-only mode")
      }
      val action = pendingCallAction
      pendingCallAction = null
      action?.invoke(hasMic)
    }

  val wifiDirectPermLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
      val required =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
          Manifest.permission.ACCESS_FINE_LOCATION
        }
      val granted =
        grants[required] == true ||
          ContextCompat.checkSelfPermission(context, required) == PackageManager.PERMISSION_GRANTED
      val action = pendingWifiDirectAction
      pendingWifiDirectAction = null
      if (granted) {
        action?.invoke()
      } else {
        vm.notifyMessage("Direct Wi-Fi permission required to scan or host")
      }
    }

  fun runWithCallPermissions(onReady: (hasMic: Boolean) -> Unit) {
    val hasMic =
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val needsNotif =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED

    if (hasMic && !needsNotif) {
      onReady(true)
    } else {
      val toRequest = buildList {
        if (!hasMic) add(Manifest.permission.RECORD_AUDIO)
        if (needsNotif) add(Manifest.permission.POST_NOTIFICATIONS)
      }
      pendingCallAction = onReady
      callPermLauncher.launch(toRequest.toTypedArray())
    }
  }

  fun runWithWifiDirectPermission(onReady: () -> Unit) {
    val required =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.NEARBY_WIFI_DEVICES
      } else {
        Manifest.permission.ACCESS_FINE_LOCATION
      }
    val granted =
      ContextCompat.checkSelfPermission(context, required) == PackageManager.PERMISSION_GRANTED
    if (granted) {
      onReady()
    } else {
      pendingWifiDirectAction = onReady
      wifiDirectPermLauncher.launch(arrayOf(required))
    }
  }

  LaunchedEffect(Unit) {
    vm.snackbarEvents.collect { msg ->
      snackbarHostState.showSnackbar(msg)
    }
  }

  // Minimize call overlay or return to Radar on Back
  BackHandler(enabled = callOverlayExpanded && callState.phase != CallPhase.IDLE) {
    if (callState.phase == CallPhase.ENDED) vm.setCallOverlayExpanded(false)
    else vm.setCallOverlayExpanded(false)
  }
  BackHandler(enabled = !callOverlayExpanded && currentTab != DuktoTab.RADAR) {
    vm.selectTab(DuktoTab.RADAR)
  }

  CyberBackdrop(
    gridEnabled = settings.gridBackdropEnabled,
    scanlinesEnabled = settings.scanlinesEnabled,
  ) {
    Scaffold(
      containerColor = Color.Transparent,
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      topBar = {
        Column {
          CyberTopBar(
            currentTab = currentTab,
            port = settings.port,
            isOnline = nodeInfo.udpListening && nodeInfo.tcpListening,
          )
          // Persistent compact call bar when minimized during an active call
          AnimatedVisibility(visible = callState.isActive && !callOverlayExpanded) {
            ActiveCallMiniBar(
              callState = callState,
              onExpand = { vm.setCallOverlayExpanded(true) },
              onHangup = vm::hangupCall,
            )
          }
        }
      },
      bottomBar = {
        CyberBottomDock(
          currentTab = currentTab,
          peerCount = peers.size,
          onTabSelected = vm::selectTab,
        )
      },
      snackbarHost = {
        SnackbarHost(hostState = snackbarHostState) { data ->
          Snackbar(
            snackbarData = data,
            containerColor = CyberSurfaceRaised,
            contentColor = CyberCyan,
            shape = CutCornerShape(8.dp),
            modifier =
              Modifier
                .padding(bottom = 8.dp)
                .border(1.dp, CyberCyan.copy(alpha = 0.6f), CutCornerShape(8.dp)),
          )
        }
      },
    ) { innerPadding ->
      Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        when (currentTab) {
          DuktoTab.RADAR ->
            RadarScreen(
              nodeInfo = nodeInfo,
              securityState = securityState,
              backgroundRunning = backgroundServiceRunning,
              peers = peers,
              wifiDirect = wifiDirectState,
              onScanClick = vm::scanLan,
              onDirectIpClick = { showDirectIpDialog = true },
              onLoopbackClick = vm::addLoopbackNodeAndTarget,
              onLoopbackCallClick = {
                runWithCallPermissions { hasMic -> vm.startLoopbackCall(hasMic) }
              },
              onPeerClick = { peer -> peerActionTarget = peer },
              onCallPeer = { peer ->
                runWithCallPermissions { hasMic -> vm.startCall(peer, hasMic) }
              },
              onWifiDirectScan = { runWithWifiDirectPermission { vm.discoverWifiDirectPeers() } },
              onWifiDirectHost = { runWithWifiDirectPermission { vm.hostWifiDirectGroup() } },
              onWifiDirectConnect = { dev ->
                runWithWifiDirectPermission { vm.connectWifiDirectDevice(dev) }
              },
              onWifiDirectDisconnect = vm::disconnectWifiDirect,
            )

          DuktoTab.TRANSFER ->
            TransferScreen(
              peers = peers,
              selectedPeer = selectedPeer,
              mode = transferMode,
              stagedFiles = stagedFiles,
              textDraft = textDraft,
              progress = transferProgress,
              onSelectPeer = { peer -> vm.selectTargetPeer(peer) },
              onCallPeer = { peer ->
                runWithCallPermissions { hasMic -> vm.startCall(peer, hasMic) }
              },
              onDirectIpClick = { showDirectIpDialog = true },
              onModeChange = vm::setTransferMode,
              onFilesPicked = vm::stageUris,
              onRemoveStagedFile = vm::removeStagedFile,
              onClearStagedFiles = vm::clearStagedFiles,
              onTextChange = vm::updateTextDraft,
              onSendFiles = vm::sendStagedFilesToSelected,
              onSendText = vm::sendTextToSelected,
              onCancelTransfer = vm::cancelTransfer,
              onNotify = vm::notifyMessage,
            )

          DuktoTab.LOGS ->
            LogsScreen(
              history = history,
              logs = logs,
              onDeleteHistoryItem = vm::deleteHistoryItem,
              onClearHistory = vm::clearHistory,
              onClearLogs = vm::clearLogs,
              onNotify = vm::notifyMessage,
            )

          DuktoTab.CONFIG ->
            ConfigScreen(
              settings = settings,
              securityState = securityState,
              nodeInfo = nodeInfo,
              backgroundServiceRunning = backgroundServiceRunning,
              onSaveAlias = vm::saveAlias,
              onSavePort = vm::savePort,
              onSetSecurityMode = vm::setSecurityMode,
              onSavePassphrase = vm::savePassphrase,
              onClearPassphrase = vm::clearPassphrase,
              onRotateMachineId = vm::rotateMachineId,
              onTrustMachine = { id, label -> vm.trustMachine(id, label) },
              onRevokeTrustedMachine = vm::revokeTrustedMachine,
              onToggleAutoAccept = vm::toggleAutoAccept,
              onToggleScanlines = vm::toggleScanlines,
              onToggleGridBackdrop = vm::toggleGridBackdrop,
              onToggleBackgroundMode = { enabled ->
                vm.toggleBackgroundMode(enabled)
                if (enabled &&
                  Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                  ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                  ) != PackageManager.PERMISSION_GRANTED
                ) {
                  notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
              },
              onToggleBackgroundWifiLock = vm::toggleBackgroundWifiLock,
              onRequestNotifications = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                  notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
              },
              onNotify = vm::notifyMessage,
            )
        }
      }
    }

    // Full-screen VoIP Phone Console Overlay
    AnimatedVisibility(
      visible = callOverlayExpanded && callState.phase != CallPhase.IDLE,
      enter = slideInVertically { it } + fadeIn(),
      exit = slideOutVertically { it } + fadeOut(),
    ) {
      VoipCallOverlay(
        callState = callState,
        onMinimize = { vm.setCallOverlayExpanded(false) },
        onAnswer = { runWithCallPermissions { hasMic -> vm.answerCall(hasMic) } },
        onReject = vm::rejectCall,
        onHangup = vm::hangupCall,
        onToggleMute = vm::toggleCallMute,
        onToggleSpeaker = vm::toggleCallSpeaker,
        onSendFileShortcut = vm::jumpToTransferDuringCall,
      )
    }
  }

  // Modal Dialogs
  if (showDirectIpDialog) {
    DirectIpDialog(
      defaultPort = settings.port,
      onDismiss = { showDirectIpDialog = false },
      onConfirm = { ip, port, alias ->
        vm.addManualPeer(ip, port, alias)
        vm.selectTab(DuktoTab.TRANSFER)
      },
    )
  }

  peerActionTarget?.let { peer ->
    val isTrusted =
      peer.machineId != null &&
        securityState.trustedMachines.any { it.machineId == peer.machineId }
    PeerActionDialog(
      peer = peer,
      isTrusted = isTrusted,
      onDismiss = { peerActionTarget = null },
      onCall = { runWithCallPermissions { hasMic -> vm.startCall(peer, hasMic) } },
      onSendFiles = { vm.selectTargetPeer(peer, jumpToTransfer = true, mode = TransferMode.FILES) },
      onSendText = { vm.selectTargetPeer(peer, jumpToTransfer = true, mode = TransferMode.TEXT) },
      onPing = { vm.pingPeer(peer) },
      onToggleTrust = {
        val mId = peer.machineId ?: return@PeerActionDialog
        if (isTrusted) vm.revokeTrustedMachine(mId)
        else vm.trustMachine(mId, peer.name, peer.ip)
      },
    )
  }

  pendingTrustPrompt?.let { prompt ->
    PendingTrustDialog(
      prompt = prompt,
      onTrust = { vm.trustMachine(prompt.machineId, prompt.peerName, prompt.peerIp) },
      onDismiss = vm::dismissPendingTrustPrompt,
    )
  }

  incomingPrompt?.let { prompt ->
    IncomingTransferDialog(
      prompt = prompt,
      onAccept = { vm.respondIncomingPrompt(true) },
      onReject = { vm.respondIncomingPrompt(false) },
    )
  }

  latestReceivedText?.let { record ->
    ReceivedTextDialog(
      record = record,
      onDismiss = vm::dismissLatestReceivedText,
      onCopied = { vm.notifyMessage("Received text copied to clipboard") },
    )
  }
}

@Composable
private fun CyberTopBar(
  currentTab: DuktoTab,
  port: Int,
  isOnline: Boolean,
) {
  Column(
    modifier =
      Modifier
        .fillMaxWidth()
        .background(CyberVoid.copy(alpha = 0.88f))
        .statusBarsPadding()
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          text = "DUKTO",
          fontFamily = OrbitronFamily,
          fontSize = 19.sp,
          fontWeight = FontWeight.Bold,
          letterSpacing = 2.sp,
          color = CyberCyan,
        )
        Spacer(Modifier.width(6.dp))
        Text(
          text = "CYBER",
          fontFamily = OrbitronFamily,
          fontSize = 19.sp,
          fontWeight = FontWeight.Bold,
          letterSpacing = 2.sp,
          color = CyberMagenta,
        )
      }
      CyberStatusPill(
        label = "${currentTab.name} · $port",
        color = if (isOnline) CyberCyan else CyberMagenta,
        pulsing = isOnline,
      )
    }
    Box(
      modifier =
        Modifier
          .fillMaxWidth()
          .height(1.dp)
          .background(
            Brush.horizontalGradient(
              listOf(CyberCyan.copy(alpha = 0.8f), CyberMagenta.copy(alpha = 0.6f), Color.Transparent)
            )
          )
    )
  }
}

@Composable
private fun CyberBottomDock(
  currentTab: DuktoTab,
  peerCount: Int,
  onTabSelected: (DuktoTab) -> Unit,
) {
  Column(
    modifier =
      Modifier
        .fillMaxWidth()
        .background(CyberSurface.copy(alpha = 0.96f))
        .navigationBarsPadding()
  ) {
    Box(
      modifier =
        Modifier
          .fillMaxWidth()
          .height(1.dp)
          .background(CyberBorder)
    )
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.SpaceEvenly,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      DockItem(
        label = if (peerCount > 0) "RADAR($peerCount)" else "RADAR",
        icon = Icons.Default.Radar,
        selected = currentTab == DuktoTab.RADAR,
        onClick = { onTabSelected(DuktoTab.RADAR) },
        modifier = Modifier.weight(1f).testTag("nav_radar"),
      )
      DockItem(
        label = "TRANSFER",
        icon = Icons.Default.SwapHoriz,
        selected = currentTab == DuktoTab.TRANSFER,
        onClick = { onTabSelected(DuktoTab.TRANSFER) },
        modifier = Modifier.weight(1f).testTag("nav_transfer"),
      )
      DockItem(
        label = "LOGS",
        icon = Icons.Default.Terminal,
        selected = currentTab == DuktoTab.LOGS,
        onClick = { onTabSelected(DuktoTab.LOGS) },
        modifier = Modifier.weight(1f).testTag("nav_logs"),
      )
      DockItem(
        label = "CONFIG",
        icon = Icons.Default.Tune,
        selected = currentTab == DuktoTab.CONFIG,
        onClick = { onTabSelected(DuktoTab.CONFIG) },
        modifier = Modifier.weight(1f).testTag("nav_config"),
      )
    }
  }
}

@Composable
private fun DockItem(
  label: String,
  icon: ImageVector,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val shape = CutCornerShape(8.dp)
  val fg = if (selected) CyberCyan else CyberTextMuted
  Surface(
    onClick = onClick,
    shape = shape,
    color = if (selected) CyberCyan.copy(alpha = 0.14f) else Color.Transparent,
    contentColor = fg,
    modifier =
      modifier
        .padding(horizontal = 3.dp)
        .then(if (selected) Modifier.border(1.dp, CyberCyan.copy(alpha = 0.55f), shape) else Modifier),
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = fg,
        modifier = Modifier.size(21.dp),
      )
      Spacer(Modifier.height(3.dp))
      Text(
        text = label,
        fontFamily = JetBrainsMonoFamily,
        fontSize = 9.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        color = if (selected) CyberTextPrimary else CyberTextMuted,
        maxLines = 1,
      )
    }
  }
}
