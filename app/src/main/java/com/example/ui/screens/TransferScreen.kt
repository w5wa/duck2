package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.data.Peer
import com.example.data.PickedFileItem
import com.example.data.TransferDirection
import com.example.data.TransferProgress
import com.example.ui.TransferMode
import com.example.ui.components.CyberOutlinedButton
import com.example.ui.components.CyberPanel
import com.example.ui.components.CyberPrimaryButton
import com.example.ui.components.CyberProgressBar
import com.example.ui.components.CyberSectionHeader
import com.example.ui.components.CyberStatusPill
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberBorderBright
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
fun TransferScreen(
  peers: List<Peer>,
  selectedPeer: Peer?,
  mode: TransferMode,
  stagedFiles: List<PickedFileItem>,
  textDraft: String,
  progress: TransferProgress,
  onSelectPeer: (Peer) -> Unit,
  onCallPeer: (Peer) -> Unit,
  onDirectIpClick: () -> Unit,
  onModeChange: (TransferMode) -> Unit,
  onFilesPicked: (List<Uri>) -> Unit,
  onRemoveStagedFile: (Uri) -> Unit,
  onClearStagedFiles: () -> Unit,
  onTextChange: (String) -> Unit,
  onSendFiles: () -> Unit,
  onSendText: () -> Unit,
  onCancelTransfer: () -> Unit,
  onNotify: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current

  // Zero-permission SAF document picker (Play Policy compliant)
  val filePickerLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
      if (uris.isNotEmpty()) onFilesPicked(uris)
    }

  // Zero-permission Android Photo Picker (Play Policy compliant)
  val mediaPickerLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
      if (uris.isNotEmpty()) onFilesPicked(uris)
    }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("transfer_screen"),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // ── Active Transfer HUD ────────────────────────────────────────────────
    if (progress.active) {
      item {
        val accent = if (progress.direction == TransferDirection.TX) CyberCyan else CyberMint
        CyberPanel(
          accentColor = accent,
          borderColor = accent,
          padding = PaddingValues(14.dp),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              CyberStatusPill(
                label = if (progress.direction == TransferDirection.TX) "TX STREAM" else "RX STREAM",
                color = accent,
                pulsing = true,
              )
              Text(
                text = NetworkUtils.formatSpeed(progress.speedBytesPerSec),
                fontFamily = JetBrainsMonoFamily,
                fontSize = 12.sp,
                color = accent,
                fontWeight = FontWeight.Bold,
              )
            }
            Text(
              text = progress.currentFileName,
              style = MaterialTheme.typography.titleMedium,
              color = CyberTextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            CyberProgressBar(progress = progress.fraction, accentColor = accent)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text =
                  "${NetworkUtils.formatBytes(progress.bytesTransferred)} / ${NetworkUtils.formatBytes(progress.totalBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = CyberTextSecondary,
              )
              CyberOutlinedButton(
                text = "Cancel",
                icon = Icons.Default.Cancel,
                accentColor = CyberRed,
                onClick = onCancelTransfer,
                tag = "cancel_transfer_button",
              )
            }
          }
        }
      }
    }

    // ── Target Peer Selector ───────────────────────────────────────────────
    item {
      CyberSectionHeader(
        title = "Target Node",
        accentColor = CyberMagenta,
        trailing = if (selectedPeer != null) "LOCKED" else "UNSET",
      )
    }

    item {
      CyberPanel(
        accentColor = if (selectedPeer != null) CyberMagenta else CyberBorder,
        borderColor = if (selectedPeer != null) CyberMagenta.copy(alpha = 0.6f) else CyberBorder,
        padding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          if (selectedPeer != null) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = selectedPeer.name,
                  style = MaterialTheme.typography.titleMedium,
                  color = CyberTextPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "${selectedPeer.ip}:${selectedPeer.port}",
                  fontFamily = JetBrainsMonoFamily,
                  fontSize = 12.sp,
                  color = CyberMagenta,
                )
              }
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                IconButton(
                  onClick = { onCallPeer(selectedPeer) },
                  modifier = Modifier.testTag("transfer_call_peer_button"),
                ) {
                  Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = "Voice call target peer",
                    tint = CyberMint,
                    modifier = Modifier.size(22.dp),
                  )
                }
                CyberOutlinedButton(
                  text = "Target IP",
                  icon = Icons.Default.AddLink,
                  accentColor = CyberCyan,
                  onClick = onDirectIpClick,
                  tag = "transfer_direct_ip_button",
                )
              }
            }
          } else {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "No peer selected",
                style = MaterialTheme.typography.bodyLarge,
                color = CyberTextSecondary,
              )
              CyberPrimaryButton(
                text = "Set IP",
                icon = Icons.Default.AddLink,
                accentColor = CyberMagenta,
                onClick = onDirectIpClick,
                tag = "transfer_set_ip_button",
              )
            }
          }

          if (peers.isNotEmpty()) {
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              peers.forEach { peer ->
                val isSelected = selectedPeer?.id == peer.id
                val chipShape = CutCornerShape(6.dp)
                val chipColor = if (isSelected) CyberCyan else CyberBorderBright
                Box(
                  modifier =
                    Modifier
                      .heightIn(min = 48.dp)
                      .clip(chipShape)
                      .background(
                        if (isSelected) CyberCyan.copy(alpha = 0.2f) else CyberSurfaceRaised
                      )
                      .border(1.dp, chipColor, chipShape)
                      .clickable { onSelectPeer(peer) }
                      .padding(horizontal = 12.dp),
                  contentAlignment = Alignment.Center,
                ) {
                  Text(
                    text = peer.name,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) CyberCyan else CyberTextSecondary,
                    maxLines = 1,
                  )
                }
              }
            }
          }
        }
      }
    }

    // ── Payload Mode Switcher ──────────────────────────────────────────────
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        ModeTabButton(
          label = "FILES",
          icon = Icons.Default.FolderOpen,
          selected = mode == TransferMode.FILES,
          onClick = { onModeChange(TransferMode.FILES) },
          modifier = Modifier.weight(1f).testTag("mode_files_tab"),
        )
        ModeTabButton(
          label = "MEDIA",
          icon = Icons.Default.PermMedia,
          selected = mode == TransferMode.MEDIA,
          onClick = { onModeChange(TransferMode.MEDIA) },
          modifier = Modifier.weight(1f).testTag("mode_media_tab"),
        )
        ModeTabButton(
          label = "TEXT",
          icon = Icons.Default.TextSnippet,
          selected = mode == TransferMode.TEXT,
          onClick = { onModeChange(TransferMode.TEXT) },
          modifier = Modifier.weight(1f).testTag("mode_text_tab"),
        )
      }
    }

    // ── Payload Content ────────────────────────────────────────────────────
    when (mode) {
      TransferMode.FILES, TransferMode.MEDIA -> {
        item {
          val isMedia = mode == TransferMode.MEDIA
          CyberPanel(
            accentColor = CyberCyan,
            padding = PaddingValues(16.dp),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Text(
                text =
                  if (isMedia) "Select photos or videos via Android Photo Picker"
                  else "Select one or more files of any type",
                style = MaterialTheme.typography.bodyLarge,
                color = CyberTextSecondary,
              )
              CyberOutlinedButton(
                text = if (isMedia) "Pick Photos / Videos" else "Browse Device Files",
                icon = if (isMedia) Icons.Default.PermMedia else Icons.Default.FolderOpen,
                onClick = {
                  if (isMedia) {
                    mediaPickerLauncher.launch(
                      PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                  } else {
                    filePickerLauncher.launch(arrayOf("*/*"))
                  }
                },
                modifier = Modifier.fillMaxWidth(),
                tag = if (isMedia) "pick_media_button" else "pick_files_button",
              )
            }
          }
        }

        if (stagedFiles.isNotEmpty()) {
          item {
            val totalSize = stagedFiles.sumOf { it.sizeBytes }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "${stagedFiles.size} STAGED // ${NetworkUtils.formatBytes(totalSize)}",
                style = MaterialTheme.typography.labelMedium,
                color = CyberCyan,
              )
              Surface(
                onClick = onClearStagedFiles,
                color = CyberSurface,
                modifier = Modifier.heightIn(min = 48.dp),
              ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                  Text(
                    text = "CLEAR ALL",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyberRed,
                  )
                }
              }
            }
          }

          items(stagedFiles, key = { it.uri.toString() }) { item ->
            CyberPanel(
              cut = 8.dp,
              accentColor = CyberCyan,
              borderColor = CyberBorder,
              showBrackets = false,
              padding = PaddingValues(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                  contentDescription = null,
                  tint = CyberCyan,
                  modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CyberTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = NetworkUtils.formatBytes(item.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = CyberTextMuted,
                  )
                }
                IconButton(onClick = { onRemoveStagedFile(item.uri) }) {
                  Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove staged file",
                    tint = CyberTextSecondary,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }

          item {
            Spacer(Modifier.height(4.dp))
            CyberPrimaryButton(
              text = "Transmit ${stagedFiles.size} Item${if (stagedFiles.size == 1) "" else "s"}",
              icon = Icons.AutoMirrored.Filled.Send,
              enabled = !progress.active && selectedPeer != null,
              onClick = onSendFiles,
              modifier = Modifier.fillMaxWidth(),
              tag = "send_files_button",
            )
          }
        }
      }

      TransferMode.TEXT -> {
        item {
          CyberPanel(
            accentColor = CyberCyan,
            padding = PaddingValues(14.dp),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "DUKTO UTF-8 SNIPPET",
                  style = MaterialTheme.typography.labelMedium,
                  color = CyberCyan,
                )
                Text(
                  text = "${textDraft.toByteArray().size} B",
                  style = MaterialTheme.typography.labelSmall,
                  color = CyberTextMuted,
                )
              }
              OutlinedTextField(
                value = textDraft,
                onValueChange = onTextChange,
                placeholder = {
                  Text(
                    "Type command, URL, or message to beam over TCP...",
                    color = CyberTextMuted,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 12.sp,
                  )
                },
                minLines = 5,
                maxLines = 9,
                textStyle =
                  MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = JetBrainsMonoFamily,
                    color = CyberTextPrimary,
                    fontSize = 13.sp,
                  ),
                colors =
                  OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CyberCyan,
                    unfocusedBorderColor = CyberBorderBright,
                    focusedContainerColor = CyberSurface,
                    unfocusedContainerColor = CyberSurface,
                    cursorColor = CyberCyan,
                  ),
                shape = CutCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().testTag("text_payload_input"),
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                CyberOutlinedButton(
                  text = "Paste",
                  icon = Icons.Default.ContentPaste,
                  accentColor = CyberMagenta,
                  onClick = {
                    val clip =
                      context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val pasted = clip?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (!pasted.isNullOrEmpty()) {
                      onTextChange(pasted)
                    } else {
                      onNotify("Clipboard is empty")
                    }
                  },
                  modifier = Modifier.weight(0.85f),
                  tag = "paste_clipboard_button",
                )
                CyberPrimaryButton(
                  text = "Send Text",
                  icon = Icons.AutoMirrored.Filled.Send,
                  enabled = !progress.active && selectedPeer != null && textDraft.isNotBlank(),
                  onClick = onSendText,
                  modifier = Modifier.weight(1.15f),
                  tag = "send_text_button",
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
private fun ModeTabButton(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val shape = CutCornerShape(8.dp)
  val borderColor = if (selected) CyberCyan else CyberBorder
  val fgColor = if (selected) CyberCyan else CyberTextSecondary
  Surface(
    onClick = onClick,
    shape = shape,
    color = if (selected) CyberCyan.copy(alpha = 0.16f) else CyberSurface,
    contentColor = fgColor,
    modifier = modifier.heightIn(min = 48.dp).border(1.dp, borderColor, shape),
  ) {
    Row(
      horizontalArrangement = Arrangement.Center,
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
      Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
      Spacer(Modifier.width(6.dp))
      Text(
        text = label,
        fontFamily = JetBrainsMonoFamily,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
      )
    }
  }
}
