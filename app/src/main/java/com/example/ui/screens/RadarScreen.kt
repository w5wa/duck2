package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.LocalNodeInfo
import com.example.data.NetworkUtils
import com.example.data.Peer
import com.example.data.PeerAuthStatus
import com.example.data.SecurityMode
import com.example.data.SecurityState
import com.example.data.WifiDirectDeviceItem
import com.example.data.WifiDirectState
import com.example.ui.components.CyberOutlinedButton
import com.example.ui.components.CyberPanel
import com.example.ui.components.CyberPrimaryButton
import com.example.ui.components.CyberRadarCanvas
import com.example.ui.components.CyberSectionHeader
import com.example.ui.components.CyberStatusPill
import com.example.ui.components.tacticalCutShape
import com.example.ui.theme.CyberAmber
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberBorderBright
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyberMint
import com.example.ui.theme.CyberRed
import com.example.ui.theme.CyberSurfaceRaised
import com.example.ui.theme.CyberTextMuted
import com.example.ui.theme.CyberTextPrimary
import com.example.ui.theme.CyberTextSecondary
import com.example.ui.theme.CyberVoid
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun RadarScreen(
  nodeInfo: LocalNodeInfo,
  securityState: SecurityState,
  backgroundRunning: Boolean,
  peers: List<Peer>,
  wifiDirect: WifiDirectState,
  onScanClick: () -> Unit,
  onDirectIpClick: () -> Unit,
  onLoopbackClick: () -> Unit,
  onLoopbackCallClick: () -> Unit,
  onPeerClick: (Peer) -> Unit,
  onCallPeer: (Peer) -> Unit,
  onWifiDirectScan: () -> Unit,
  onWifiDirectHost: () -> Unit,
  onWifiDirectConnect: (WifiDirectDeviceItem) -> Unit,
  onWifiDirectDisconnect: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val heroPreviewPainter =
    if (LocalInspectionMode.current) painterResource(R.drawable.img_cyber_hero) else null
  val corePreviewPainter =
    if (LocalInspectionMode.current) painterResource(R.drawable.img_node_core) else null

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("radar_screen"),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // ── Hero Cyber Node Banner ─────────────────────────────────────────────
    item {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 8.5f)
            .clip(tacticalCutShape(16.dp))
            .border(1.dp, CyberCyan.copy(alpha = 0.55f), tacticalCutShape(16.dp))
      ) {
        AsyncImage(
          model = R.drawable.img_cyber_hero,
          contentDescription = "Cyberpunk network mesh banner",
          placeholder = heroPreviewPainter,
          error = heroPreviewPainter,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
        Box(
          modifier =
            Modifier
              .fillMaxSize()
              .background(
                Brush.horizontalGradient(
                  listOf(
                    CyberVoid.copy(alpha = 0.94f),
                    CyberVoid.copy(alpha = 0.72f),
                    CyberVoid.copy(alpha = 0.25f),
                  )
                )
              )
        )
        Column(
          modifier = Modifier.fillMaxSize().padding(16.dp),
          verticalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val isLive = nodeInfo.udpListening && nodeInfo.tcpListening
            CyberStatusPill(
              label = if (isLive) "LIVE // ${nodeInfo.port}" else nodeInfo.statusMessage,
              color = if (isLive) CyberMint else CyberRed,
              pulsing = isLive,
            )
            Row(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              CyberStatusPill(
                label = if (backgroundRunning) "BG LIVE" else "FG ONLY",
                color = if (backgroundRunning) CyberMint else CyberTextSecondary,
              )
              CyberStatusPill(
                label = securityState.mode.shortBadge,
                color =
                  when (securityState.mode) {
                    SecurityMode.COMPAT -> CyberAmber
                    SecurityMode.PASSWORD_ENC -> CyberCyan
                    SecurityMode.TRUSTED_ONLY -> CyberMint
                  },
              )
            }
          }
          Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
              text = nodeInfo.alias,
              style = MaterialTheme.typography.headlineLarge,
              color = CyberTextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (securityState.machineId.isNotBlank()) {
              Text(
                text = "ID // ${securityState.machineId}",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = CyberMint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            val ipText =
              if (nodeInfo.localIps.isEmpty()) "No LAN IPv4 (use Wi-Fi Direct or 127.0.0.1)"
              else nodeInfo.localIps.joinToString(" · ")
            Text(
              text = ipText,
              fontFamily = JetBrainsMonoFamily,
              fontSize = 12.sp,
              color = CyberCyan,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }

    // ── Live Telemetry Readout Row ─────────────────────────────────────────
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        TelemetryMiniCard(
          label = "UDP/TCP/VOIP",
          value = "${nodeInfo.port}",
          accent = CyberCyan,
          modifier = Modifier.weight(1f),
        )
        TelemetryMiniCard(
          label = "TX TOTAL",
          value = NetworkUtils.formatBytes(nodeInfo.totalTxBytes),
          accent = CyberMagenta,
          modifier = Modifier.weight(1f),
        )
        TelemetryMiniCard(
          label = "RX TOTAL",
          value = NetworkUtils.formatBytes(nodeInfo.totalRxBytes),
          accent = CyberMint,
          modifier = Modifier.weight(1f),
        )
      }
    }

    // ── Primary Action Strip ───────────────────────────────────────────────
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        CyberPrimaryButton(
          text = "Scan LAN",
          icon = Icons.Default.Refresh,
          onClick = onScanClick,
          modifier = Modifier.weight(1.1f),
          tag = "scan_lan_button",
        )
        CyberOutlinedButton(
          text = "Direct IP",
          icon = Icons.Default.AddLink,
          accentColor = CyberMagenta,
          onClick = onDirectIpClick,
          modifier = Modifier.weight(1f),
          tag = "direct_ip_button",
        )
      }
    }

    // ── Wi-Fi Direct (Router-Free P2P) Panel ───────────────────────────────
    item {
      CyberPanel(
        accentColor = if (wifiDirect.connected) CyberMint else CyberCyan,
        borderColor = if (wifiDirect.connected) CyberMint.copy(alpha = 0.7f) else CyberBorderBright,
        padding = PaddingValues(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("wifi_direct_panel"),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Default.WifiTethering,
                contentDescription = "Wi-Fi Direct",
                tint = if (wifiDirect.connected) CyberMint else CyberCyan,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = "DIRECT WIFI (P2P)",
                style = MaterialTheme.typography.titleSmall,
                color = CyberTextPrimary,
                fontWeight = FontWeight.Bold,
              )
            }
            CyberStatusPill(
              label = wifiDirect.statusMessage,
              color =
                when {
                  wifiDirect.connected -> CyberMint
                  wifiDirect.discovering -> CyberCyan
                  !wifiDirect.supported -> CyberAmber
                  else -> CyberTextSecondary
                },
              pulsing = wifiDirect.discovering || wifiDirect.connected,
            )
          }

          if (wifiDirect.connected && !wifiDirect.groupOwnerIp.isNullOrBlank()) {
            Text(
              text =
                "${if (wifiDirect.isGroupOwner) "Hosting P2P Group" else "Linked to Group Owner"} @ ${wifiDirect.groupOwnerIp} · Files, Text & VoIP share this link",
              style = MaterialTheme.typography.bodySmall,
              color = CyberMint,
            )
            CyberOutlinedButton(
              text = "Disconnect Direct Wi-Fi",
              icon = Icons.Default.LinkOff,
              accentColor = CyberRed,
              onClick = onWifiDirectDisconnect,
              modifier = Modifier.fillMaxWidth(),
              tag = "wifi_direct_disconnect_button",
            )
          } else {
            Text(
              text =
                if (wifiDirect.supported)
                  "Create a direct device-to-device Wi-Fi link with no router needed for Dukto transfers & VoIP calls."
                else
                  "Wi-Fi Direct radio is unavailable on this device/emulator.",
              style = MaterialTheme.typography.bodyMedium,
              color = CyberTextSecondary,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              CyberOutlinedButton(
                text = "Scan P2P",
                icon = Icons.Default.Wifi,
                accentColor = CyberCyan,
                enabled = wifiDirect.supported,
                onClick = onWifiDirectScan,
                modifier = Modifier.weight(1f),
                tag = "wifi_direct_scan_button",
              )
              CyberOutlinedButton(
                text = "Host Group",
                icon = Icons.Default.WifiTethering,
                accentColor = CyberMint,
                enabled = wifiDirect.supported,
                onClick = onWifiDirectHost,
                modifier = Modifier.weight(1f),
                tag = "wifi_direct_host_button",
              )
            }
          }

          if (wifiDirect.devices.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              wifiDirect.devices.forEach { dev ->
                Row(
                  modifier =
                    Modifier
                      .fillMaxWidth()
                      .clip(CutCornerShape(6.dp))
                      .background(CyberSurfaceRaised)
                      .border(1.dp, CyberBorder, CutCornerShape(6.dp))
                      .padding(horizontal = 10.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = dev.deviceName,
                      style = MaterialTheme.typography.bodyMedium,
                      color = CyberTextPrimary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "${dev.deviceAddress} · ${dev.statusLabel}",
                      style = MaterialTheme.typography.labelSmall,
                      color = CyberCyan,
                    )
                  }
                  Spacer(Modifier.width(8.dp))
                  CyberOutlinedButton(
                    text = "Pair",
                    accentColor = CyberMint,
                    onClick = { onWifiDirectConnect(dev) },
                  )
                }
              }
            }
          }
        }
      }
    }

    // ── Radar Scanner Panel ────────────────────────────────────────────────
    item {
      CyberPanel(
        accentColor = CyberCyan,
        borderColor = CyberBorderBright,
        padding = PaddingValues(14.dp),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Default.Radar,
                contentDescription = null,
                tint = CyberCyan,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = "SUBNET RADAR // 0x04 · 0x10 VOIP",
                style = MaterialTheme.typography.labelMedium,
                color = CyberTextSecondary,
              )
            }
            Text(
              text = "${nodeInfo.broadcastTargets.size} BCAST",
              style = MaterialTheme.typography.labelSmall,
              color = CyberCyan,
            )
          }
          Spacer(Modifier.height(10.dp))
          Box(
            modifier = Modifier.size(188.dp),
            contentAlignment = Alignment.Center,
          ) {
            CyberRadarCanvas(
              peers = peers,
              listening = nodeInfo.udpListening,
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
      }
    }

    // ── Discovered Peers Header ────────────────────────────────────────────
    item {
      CyberSectionHeader(
        title = "Connected & LAN Peers",
        trailing = "${peers.size} ACTIVE",
      )
    }

    if (peers.isEmpty()) {
      item {
        CyberPanel(
          accentColor = CyberMagenta,
          borderColor = CyberBorder,
          padding = PaddingValues(16.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            AsyncImage(
              model = R.drawable.img_node_core,
              contentDescription = "Idle local data core",
              placeholder = corePreviewPainter,
              error = corePreviewPainter,
              contentScale = ContentScale.Crop,
              modifier =
                Modifier
                  .size(72.dp)
                  .clip(CutCornerShape(10.dp))
                  .border(1.dp, CyberCyan.copy(alpha = 0.4f), CutCornerShape(10.dp)),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
              Text(
                text = "AWAITING PEER SIGNAL",
                style = MaterialTheme.typography.titleSmall,
                color = CyberTextPrimary,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text =
                  "Pair via Direct Wi-Fi, run Dukto on the same LAN (${nodeInfo.port}), target an IP, or test loopback file/voice echo.",
                style = MaterialTheme.typography.bodyMedium,
                color = CyberTextSecondary,
              )
            }
          }
        }
      }
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CyberOutlinedButton(
            text = "Loopback File",
            icon = Icons.Default.SyncAlt,
            accentColor = CyberCyan,
            onClick = onLoopbackClick,
            modifier = Modifier.weight(1f),
            tag = "loopback_test_button",
          )
          CyberOutlinedButton(
            text = "Loopback Call",
            icon = Icons.Default.Call,
            accentColor = CyberMint,
            onClick = onLoopbackCallClick,
            modifier = Modifier.weight(1f),
            tag = "loopback_call_button",
          )
        }
      }
    } else {
      items(peers, key = { it.id }) { peer ->
        AnimatedVisibility(
          visible = true,
          enter = fadeIn() + slideInVertically { it / 4 },
        ) {
          PeerCard(
            peer = peer,
            onClick = { onPeerClick(peer) },
            onCallClick = { onCallPeer(peer) },
          )
        }
      }
    }
  }
}

@Composable
private fun TelemetryMiniCard(
  label: String,
  value: String,
  accent: Color,
  modifier: Modifier = Modifier,
) {
  CyberPanel(
    modifier = modifier,
    cut = 8.dp,
    accentColor = accent,
    borderColor = CyberBorder,
    showBrackets = false,
    padding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = CyberTextMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = value,
        fontFamily = JetBrainsMonoFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        color = accent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun PeerCard(
  peer: Peer,
  onClick: () -> Unit,
  onCallClick: () -> Unit,
) {
  val accent = when {
    peer.isWifiDirect -> CyberMint
    peer.isLoopback -> CyberMint
    peer.isManual -> CyberMagenta
    else -> CyberCyan
  }
  val icon = when {
    peer.isWifiDirect -> Icons.Default.WifiTethering
    peer.isLoopback -> Icons.Default.SyncAlt
    peer.host.contains("Android", ignoreCase = true) -> Icons.Default.PhoneAndroid
    peer.isManual -> Icons.Default.Router
    peer.host.contains("LAN", ignoreCase = true) -> Icons.Default.Lan
    else -> Icons.Default.Computer
  }

  CyberPanel(
    accentColor = accent,
    borderColor = accent.copy(alpha = 0.48f),
    onClick = onClick,
    padding = PaddingValues(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
    modifier = Modifier.fillMaxWidth().testTag("peer_card_${peer.ip}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier
            .size(44.dp)
            .clip(CutCornerShape(8.dp))
            .background(CyberSurfaceRaised)
            .border(1.dp, accent.copy(alpha = 0.6f), CutCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = icon,
          contentDescription = "Peer device icon",
          tint = accent,
          modifier = Modifier.size(22.dp),
        )
      }
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = peer.name,
            style = MaterialTheme.typography.titleMedium,
            color = CyberTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          Spacer(Modifier.width(6.dp))
          val tag = when {
            peer.isWifiDirect -> "P2P"
            peer.isLoopback -> "SELF"
            peer.isManual -> "DIRECT"
            else -> "LAN"
          }
          Text(
            text = tag,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 9.sp,
            color = accent,
            modifier =
              Modifier
                .clip(CutCornerShape(3.dp))
                .background(accent.copy(alpha = 0.14f))
                .padding(horizontal = 5.dp, vertical = 2.dp),
          )
        }
        Text(
          text = "${peer.ip}:${peer.port}",
          fontFamily = JetBrainsMonoFamily,
          fontSize = 12.sp,
          color = accent,
          maxLines = 1,
        )
        Text(
          text =
            if (!peer.machineId.isNullOrBlank()) "${peer.authStatus.label} · ${peer.machineId}"
            else "${peer.authStatus.label} · ${peer.host}",
          style = MaterialTheme.typography.labelSmall,
          color =
            when (peer.authStatus) {
              PeerAuthStatus.TRUSTED -> CyberMint
              PeerAuthStatus.AUTHENTICATED -> CyberCyan
              PeerAuthStatus.MISMATCH, PeerAuthStatus.BLOCKED -> CyberRed
              else -> CyberTextMuted
            },
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      IconButton(
        onClick = onCallClick,
        modifier = Modifier.testTag("call_peer_${peer.ip}"),
      ) {
        Icon(
          imageVector = Icons.Default.Call,
          contentDescription = "Voice call peer",
          tint = CyberMint,
          modifier = Modifier.size(22.dp),
        )
      }
      Icon(
        imageVector = Icons.AutoMirrored.Filled.Send,
        contentDescription = "Send to peer",
        tint = accent,
        modifier = Modifier.size(18.dp).padding(end = 2.dp),
      )
      Spacer(Modifier.width(6.dp))
    }
  }
}
