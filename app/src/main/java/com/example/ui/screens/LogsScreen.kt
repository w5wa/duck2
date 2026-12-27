package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.NetworkUtils
import com.example.data.PacketLevel
import com.example.data.PacketLogEntry
import com.example.data.TransferDirection
import com.example.data.TransferKind
import com.example.data.TransferRecord
import com.example.data.TransferStatus
import com.example.ui.components.CyberOutlinedButton
import com.example.ui.components.CyberPanel
import com.example.ui.components.CyberStatusPill
import com.example.ui.theme.CyberAmber
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyberMint
import com.example.ui.theme.CyberRed
import com.example.ui.theme.CyberSurface
import com.example.ui.theme.CyberSurfaceRaised
import com.example.ui.theme.CyberTextMuted
import com.example.ui.theme.CyberTextPrimary
import com.example.ui.theme.CyberTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun LogsScreen(
  history: List<TransferRecord>,
  logs: List<PacketLogEntry>,
  onDeleteHistoryItem: (String) -> Unit,
  onClearHistory: () -> Unit,
  onClearLogs: () -> Unit,
  onNotify: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var selectedSegment by remember { mutableIntStateOf(0) } // 0 = Transfers, 1 = Net Log

  Column(modifier = modifier.fillMaxSize().testTag("logs_screen")) {
    // Segmented Switcher
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      SegmentButton(
        label = "TRANSFERS (${history.size})",
        icon = Icons.Default.History,
        selected = selectedSegment == 0,
        onClick = { selectedSegment = 0 },
        modifier = Modifier.weight(1f).testTag("logs_transfers_tab"),
      )
      SegmentButton(
        label = "NET LOG (${logs.size})",
        icon = Icons.Default.Terminal,
        selected = selectedSegment == 1,
        onClick = { selectedSegment = 1 },
        modifier = Modifier.weight(1f).testTag("logs_packets_tab"),
      )
    }

    if (selectedSegment == 0) {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (history.isNotEmpty()) {
          item {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.End,
            ) {
              CyberOutlinedButton(
                text = "Clear History",
                icon = Icons.Default.DeleteSweep,
                accentColor = CyberRed,
                onClick = onClearHistory,
                tag = "clear_history_button",
              )
            }
          }
          items(history, key = { it.id }) { record ->
            TransferRecordCard(
              record = record,
              onCopy = {
                val content = record.textContent ?: record.savedPathLabel ?: record.title
                val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clip?.setPrimaryClip(ClipData.newPlainText("Dukto", content))
                onNotify("Copied to clipboard")
              },
              onShare = {
                val text = record.textContent
                if (!text.isNullOrEmpty()) {
                  val intent =
                    Intent(Intent.ACTION_SEND).apply {
                      type = "text/plain"
                      putExtra(Intent.EXTRA_TEXT, text)
                    }
                  context.startActivity(Intent.createChooser(intent, "Share text snippet"))
                }
              },
              onDelete = { onDeleteHistoryItem(record.id) },
            )
          }
        } else {
          item {
            CyberPanel(
              accentColor = CyberCyan,
              borderColor = CyberBorder,
              padding = PaddingValues(24.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Default.History,
                  contentDescription = null,
                  tint = CyberTextMuted,
                  modifier = Modifier.size(34.dp),
                )
                Text(
                  text = "NO TRANSFERS YET",
                  style = MaterialTheme.typography.titleSmall,
                  color = CyberTextPrimary,
                )
                Text(
                  text = "Sent and received files or text snippets over TCP will appear here.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = CyberTextSecondary,
                )
              }
            }
          }
        }
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        if (logs.isNotEmpty()) {
          item {
            Row(
              modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              CyberOutlinedButton(
                text = "Copy Log",
                icon = Icons.Default.ContentCopy,
                accentColor = CyberCyan,
                onClick = {
                  val dump =
                    logs.joinToString("\n") {
                      "[${NetworkUtils.formatTimestamp(it.timestampMs)}] [${it.level}] ${it.tag}: ${it.message}"
                    }
                  val clip =
                    context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                  clip?.setPrimaryClip(ClipData.newPlainText("Dukto Net Log", dump))
                  onNotify("Packet log copied")
                },
                modifier = Modifier.weight(1f),
                tag = "copy_log_button",
              )
              CyberOutlinedButton(
                text = "Clear",
                icon = Icons.Default.DeleteSweep,
                accentColor = CyberRed,
                onClick = onClearLogs,
                modifier = Modifier.weight(0.75f),
                tag = "clear_log_button",
              )
            }
          }
          items(logs, key = { it.id }) { entry ->
            PacketLogRow(entry)
          }
        } else {
          item {
            CyberPanel(
              accentColor = CyberMint,
              borderColor = CyberBorder,
              padding = PaddingValues(24.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Default.Terminal,
                  contentDescription = null,
                  tint = CyberTextMuted,
                  modifier = Modifier.size(34.dp),
                )
                Text(
                  text = "PACKET CONSOLE IDLE",
                  style = MaterialTheme.typography.titleSmall,
                  color = CyberTextPrimary,
                )
                Text(
                  text = "Tap Scan LAN on the Radar tab to broadcast 0x04 HELLO packets.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = CyberTextSecondary,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SegmentButton(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val shape = CutCornerShape(8.dp)
  val accent = if (selected) CyberCyan else CyberBorder
  Surface(
    onClick = onClick,
    shape = shape,
    color = if (selected) CyberCyan.copy(alpha = 0.16f) else CyberSurface,
    contentColor = if (selected) CyberCyan else CyberTextSecondary,
    modifier = modifier.heightIn(min = 48.dp).border(1.dp, accent, shape),
  ) {
    Row(
      horizontalArrangement = Arrangement.Center,
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 8.dp),
    ) {
      Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
      Spacer(Modifier.width(6.dp))
      Text(
        text = label,
        fontFamily = JetBrainsMonoFamily,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun TransferRecordCard(
  record: TransferRecord,
  onCopy: () -> Unit,
  onShare: () -> Unit,
  onDelete: () -> Unit,
) {
  val dirColor = if (record.direction == TransferDirection.TX) CyberMagenta else CyberMint
  val statusColor =
    when (record.status) {
      TransferStatus.COMPLETED -> CyberMint
      TransferStatus.FAILED, TransferStatus.REJECTED -> CyberRed
      TransferStatus.CANCELLED -> CyberAmber
      TransferStatus.IN_PROGRESS -> CyberCyan
    }

  CyberPanel(
    cut = 10.dp,
    accentColor = dirColor,
    borderColor = CyberBorder,
    showBrackets = false,
    padding = PaddingValues(12.dp),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(
          modifier =
            Modifier
              .size(38.dp)
              .clip(CutCornerShape(6.dp))
              .background(dirColor.copy(alpha = 0.15f))
              .border(1.dp, dirColor.copy(alpha = 0.5f), CutCornerShape(6.dp)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector =
              if (record.direction == TransferDirection.TX) Icons.Default.ArrowUpward
              else Icons.Default.ArrowDownward,
            contentDescription = record.direction.name,
            tint = dirColor,
            modifier = Modifier.size(18.dp),
          )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = record.title,
            style = MaterialTheme.typography.titleMedium,
            color = CyberTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text =
              "${if (record.encrypted) "[AES] " else ""}${record.peerName} (${record.peerIp}) · ${NetworkUtils.formatBytes(record.totalBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = if (record.encrypted) CyberMint else CyberTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      if (!record.savedPathLabel.isNullOrBlank()) {
        Text(
          text = "SAVED: ${record.savedPathLabel}",
          style = MaterialTheme.typography.labelSmall,
          color = CyberCyan,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CyberStatusPill(label = record.status.name, color = statusColor)
          Text(
            text = NetworkUtils.formatDateTime(record.timestampMs),
            style = MaterialTheme.typography.labelSmall,
            color = CyberTextMuted,
          )
        }
        Row {
          IconButton(onClick = onCopy) {
            Icon(
              imageVector = Icons.Default.ContentCopy,
              contentDescription = "Copy",
              tint = CyberCyan,
              modifier = Modifier.size(18.dp),
            )
          }
          if (record.kind == TransferKind.TEXT && !record.textContent.isNullOrEmpty()) {
            IconButton(onClick = onShare) {
              Icon(
                imageVector = Icons.Default.Share,
                contentDescription = "Share text",
                tint = CyberMagenta,
                modifier = Modifier.size(18.dp),
              )
            }
          }
          IconButton(onClick = onDelete) {
            Icon(
              imageVector = Icons.Default.DeleteOutline,
              contentDescription = "Delete record",
              tint = CyberTextSecondary,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun PacketLogRow(entry: PacketLogEntry) {
  val levelColor =
    when (entry.level) {
      PacketLevel.UDP_TX -> CyberCyan
      PacketLevel.UDP_RX -> CyberMint
      PacketLevel.TCP_TX -> CyberMagenta
      PacketLevel.TCP_RX -> CyberMint
      PacketLevel.VOIP -> CyberMagenta
      PacketLevel.P2P -> CyberCyan
      PacketLevel.AUTH -> CyberAmber
      PacketLevel.SYS -> CyberAmber
      PacketLevel.ERR -> CyberRed
    }
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .clip(CutCornerShape(4.dp))
        .background(CyberSurfaceRaised.copy(alpha = 0.72f))
        .border(0.7.dp, CyberBorder, CutCornerShape(4.dp))
        .padding(horizontal = 10.dp, vertical = 7.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Text(
      text = NetworkUtils.formatTimestamp(entry.timestampMs),
      fontFamily = JetBrainsMonoFamily,
      fontSize = 10.sp,
      color = CyberTextMuted,
    )
    Spacer(Modifier.width(8.dp))
    Text(
      text = "[${entry.tag}]",
      fontFamily = JetBrainsMonoFamily,
      fontSize = 10.sp,
      fontWeight = FontWeight.Bold,
      color = levelColor,
    )
    Spacer(Modifier.width(8.dp))
    Text(
      text = entry.message,
      fontFamily = JetBrainsMonoFamily,
      fontSize = 10.sp,
      color = CyberTextPrimary,
      modifier = Modifier.weight(1f),
    )
  }
}
