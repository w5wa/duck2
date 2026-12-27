package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.IncomingTransferPrompt
import com.example.data.NetworkUtils
import com.example.data.Peer
import com.example.data.PeerAuthStatus
import com.example.data.PendingTrustPrompt
import com.example.data.TransferRecord
import com.example.ui.components.CyberOutlinedButton
import com.example.ui.components.CyberPanel
import com.example.ui.components.CyberPrimaryButton
import com.example.ui.components.CyberStatusPill
import com.example.ui.theme.CyberAmber
import com.example.ui.theme.CyberBorderBright
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyberMint
import com.example.ui.theme.CyberRed
import com.example.ui.theme.CyberSurface
import com.example.ui.theme.CyberTextPrimary
import com.example.ui.theme.CyberTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun DirectIpDialog(
  defaultPort: Int,
  onDismiss: () -> Unit,
  onConfirm: (ip: String, port: Int, alias: String) -> Unit,
) {
  var ip by remember { mutableStateOf("") }
  var port by remember { mutableStateOf(defaultPort.toString()) }
  var alias by remember { mutableStateOf("") }

  Dialog(onDismissRequest = onDismiss) {
    CyberPanel(
      accentColor = CyberMagenta,
      borderColor = CyberMagenta.copy(alpha = 0.7f),
      padding = PaddingValues(18.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          text = "DIRECT IP TARGET",
          style = MaterialTheme.typography.headlineMedium,
          color = CyberTextPrimary,
        )
        Text(
          text = "Connect straight to any Dukto node IPv4 address over TCP.",
          style = MaterialTheme.typography.bodyMedium,
          color = CyberTextSecondary,
        )
        OutlinedTextField(
          value = ip,
          onValueChange = { ip = it },
          label = { Text("IPv4 ADDRESS", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
          placeholder = { Text("192.168.1.42", fontFamily = JetBrainsMonoFamily) },
          singleLine = true,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = CyberCyan,
              unfocusedBorderColor = CyberBorderBright,
              focusedContainerColor = CyberSurface,
              unfocusedContainerColor = CyberSurface,
            ),
          shape = CutCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth().testTag("direct_ip_input"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = port,
            onValueChange = { port = it.filter(Char::isDigit).take(5) },
            label = { Text("PORT", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyberMagenta,
                unfocusedBorderColor = CyberBorderBright,
                focusedContainerColor = CyberSurface,
                unfocusedContainerColor = CyberSurface,
              ),
            shape = CutCornerShape(8.dp),
            modifier = Modifier.weight(0.45f),
          )
          OutlinedTextField(
            value = alias,
            onValueChange = { alias = it.take(24) },
            label = { Text("ALIAS", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
            singleLine = true,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyberCyan,
                unfocusedBorderColor = CyberBorderBright,
                focusedContainerColor = CyberSurface,
                unfocusedContainerColor = CyberSurface,
              ),
            shape = CutCornerShape(8.dp),
            modifier = Modifier.weight(0.55f),
          )
        }
        CyberOutlinedButton(
          text = "Fill 127.0.0.1 Loopback",
          icon = Icons.Default.SyncAlt,
          accentColor = CyberMint,
          onClick = {
            ip = "127.0.0.1"
            alias = "LOOPBACK-SELF"
          },
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          CyberOutlinedButton(
            text = "Cancel",
            accentColor = CyberTextSecondary,
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
          )
          CyberPrimaryButton(
            text = "Lock Target",
            accentColor = CyberMagenta,
            onClick = {
              val parsedPort = port.toIntOrNull() ?: defaultPort
              onConfirm(ip, parsedPort, alias)
              onDismiss()
            },
            enabled = NetworkUtils.isValidIpv4(ip),
            modifier = Modifier.weight(1f),
            tag = "direct_ip_confirm_button",
          )
        }
      }
    }
  }
}

@Composable
fun PeerActionDialog(
  peer: Peer,
  isTrusted: Boolean,
  onDismiss: () -> Unit,
  onCall: () -> Unit,
  onSendFiles: () -> Unit,
  onSendText: () -> Unit,
  onPing: () -> Unit,
  onToggleTrust: () -> Unit,
) {
  Dialog(onDismissRequest = onDismiss) {
    CyberPanel(
      accentColor = CyberCyan,
      borderColor = CyberCyan.copy(alpha = 0.7f),
      padding = PaddingValues(18.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          CyberStatusPill(
            label =
              when {
                peer.isWifiDirect -> "WIFI-DIRECT"
                peer.isLoopback -> "LOOPBACK"
                peer.isManual -> "DIRECT TCP"
                else -> "LAN NODE"
              },
            color = if (peer.isLoopback || peer.isWifiDirect) CyberMint else CyberCyan,
          )
          CyberStatusPill(
            label = peer.authStatus.label,
            color =
              when (peer.authStatus) {
                PeerAuthStatus.TRUSTED -> CyberMint
                PeerAuthStatus.AUTHENTICATED -> CyberCyan
                PeerAuthStatus.MISMATCH, PeerAuthStatus.BLOCKED -> CyberRed
                else -> CyberTextSecondary
              },
          )
        }
        Text(
          text = peer.name,
          style = MaterialTheme.typography.headlineMedium,
          color = CyberTextPrimary,
        )
        Text(
          text = "${peer.ip}:${peer.port} · ${peer.host}",
          fontFamily = JetBrainsMonoFamily,
          fontSize = 12.sp,
          color = CyberCyan,
        )
        if (!peer.machineId.isNullOrBlank()) {
          Text(
            text = "AUTH ID: ${peer.machineId}",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (isTrusted) CyberMint else CyberTextSecondary,
          )
          CyberOutlinedButton(
            text = if (isTrusted) "Revoke Trusted ID" else "Trust Machine ID",
            accentColor = if (isTrusted) CyberRed else CyberMint,
            onClick = {
              onToggleTrust()
              onDismiss()
            },
            modifier = Modifier.fillMaxWidth(),
            tag = "peer_dialog_trust_button",
          )
        }
        Spacer(Modifier.height(2.dp))
        CyberPrimaryButton(
          text = "Voice Call (VoIP)",
          icon = Icons.Default.Call,
          accentColor = CyberMint,
          onClick = {
            onCall()
            onDismiss()
          },
          modifier = Modifier.fillMaxWidth(),
          tag = "peer_dialog_call_button",
        )
        CyberPrimaryButton(
          text = "Send Files",
          icon = Icons.Default.FolderOpen,
          onClick = {
            onSendFiles()
            onDismiss()
          },
          modifier = Modifier.fillMaxWidth(),
        )
        CyberOutlinedButton(
          text = "Send Text Snippet",
          icon = Icons.Default.TextSnippet,
          accentColor = CyberMagenta,
          onClick = {
            onSendText()
            onDismiss()
          },
          modifier = Modifier.fillMaxWidth(),
        )
        CyberOutlinedButton(
          text = "Ping (0x04 HELLO)",
          icon = Icons.Default.Radar,
          accentColor = CyberMint,
          onClick = {
            onPing()
            onDismiss()
          },
          modifier = Modifier.fillMaxWidth(),
        )
        CyberOutlinedButton(
          text = "Close",
          accentColor = CyberTextSecondary,
          onClick = onDismiss,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }
}

@Composable
fun PendingTrustDialog(
  prompt: PendingTrustPrompt,
  onTrust: () -> Unit,
  onDismiss: () -> Unit,
) {
  Dialog(onDismissRequest = onDismiss) {
    CyberPanel(
      accentColor = CyberAmber,
      borderColor = CyberAmber,
      padding = PaddingValues(18.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CyberStatusPill(label = "UNKNOWN MACHINE ID", color = CyberAmber, pulsing = true)
        Text(
          text = prompt.peerName,
          style = MaterialTheme.typography.headlineMedium,
          color = CyberTextPrimary,
        )
        Text(
          text = prompt.reason,
          style = MaterialTheme.typography.bodyMedium,
          color = CyberTextSecondary,
        )
        Text(
          text = "${prompt.machineId}\nIP: ${prompt.peerIp}",
          fontFamily = JetBrainsMonoFamily,
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold,
          color = CyberCyan,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          CyberOutlinedButton(
            text = "Block",
            accentColor = CyberRed,
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
          )
          CyberPrimaryButton(
            text = "Trust ID",
            accentColor = CyberMint,
            onClick = onTrust,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@Composable
fun IncomingTransferDialog(
  prompt: IncomingTransferPrompt,
  onAccept: () -> Unit,
  onReject: () -> Unit,
) {
  Dialog(onDismissRequest = onReject) {
    CyberPanel(
      accentColor = CyberMint,
      borderColor = CyberMint,
      padding = PaddingValues(18.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CyberStatusPill(label = "INCOMING STREAM", color = CyberMint, pulsing = true)
        Text(
          text = prompt.peerName,
          style = MaterialTheme.typography.headlineMedium,
          color = CyberTextPrimary,
        )
        Text(
          text = "${prompt.peerIp} wants to send ${prompt.itemCount} item(s) (${NetworkUtils.formatBytes(prompt.totalBytes)})",
          style = MaterialTheme.typography.bodyMedium,
          color = CyberTextSecondary,
        )
        Text(
          text = prompt.firstItemName,
          fontFamily = JetBrainsMonoFamily,
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold,
          color = CyberCyan,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          CyberOutlinedButton(
            text = "Reject",
            accentColor = CyberRed,
            onClick = onReject,
            modifier = Modifier.weight(1f),
          )
          CyberPrimaryButton(
            text = "Accept",
            accentColor = CyberMint,
            onClick = onAccept,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@Composable
fun ReceivedTextDialog(
  record: TransferRecord,
  onDismiss: () -> Unit,
  onCopied: () -> Unit,
) {
  val context = LocalContext.current
  val text = record.textContent.orEmpty()

  Dialog(onDismissRequest = onDismiss) {
    CyberPanel(
      accentColor = CyberCyan,
      borderColor = CyberCyan,
      padding = PaddingValues(18.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CyberStatusPill(label = "RX TEXT // ${record.peerName}", color = CyberCyan)
        Text(
          text = text,
          fontFamily = JetBrainsMonoFamily,
          fontSize = 13.sp,
          color = CyberTextPrimary,
          modifier = Modifier.padding(vertical = 4.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          CyberOutlinedButton(
            text = "Share",
            icon = Icons.Default.Share,
            accentColor = CyberMagenta,
            onClick = {
              val intent =
                Intent(Intent.ACTION_SEND).apply {
                  type = "text/plain"
                  putExtra(Intent.EXTRA_TEXT, text)
                }
              context.startActivity(Intent.createChooser(intent, "Share received text"))
            },
            modifier = Modifier.weight(1f),
          )
          CyberPrimaryButton(
            text = "Copy",
            icon = Icons.Default.ContentCopy,
            onClick = {
              val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
              clip?.setPrimaryClip(ClipData.newPlainText("Dukto Text", text))
              onCopied()
              onDismiss()
            },
            modifier = Modifier.weight(1f),
          )
        }
        CyberOutlinedButton(
          text = "Close",
          accentColor = CyberTextSecondary,
          onClick = onDismiss,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }
}
