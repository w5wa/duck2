package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddModerator
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppSettings
import com.example.data.LocalNodeInfo
import com.example.data.SecurityMode
import com.example.data.SecurityState
import com.example.ui.components.CyberOutlinedButton
import com.example.ui.components.CyberPanel
import com.example.ui.components.CyberPrimaryButton
import com.example.ui.components.CyberSectionHeader
import com.example.ui.components.CyberStatusPill
import com.example.ui.theme.CyberAmber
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
fun ConfigScreen(
  settings: AppSettings,
  securityState: SecurityState,
  nodeInfo: LocalNodeInfo,
  backgroundServiceRunning: Boolean,
  onSaveAlias: (String) -> Unit,
  onSavePort: (String) -> Unit,
  onSetSecurityMode: (SecurityMode) -> Unit,
  onSavePassphrase: (String) -> Unit,
  onClearPassphrase: () -> Unit,
  onRotateMachineId: () -> Unit,
  onTrustMachine: (machineId: String, label: String) -> Unit,
  onRevokeTrustedMachine: (machineId: String) -> Unit,
  onToggleAutoAccept: (Boolean) -> Unit,
  onToggleScanlines: (Boolean) -> Unit,
  onToggleGridBackdrop: (Boolean) -> Unit,
  onToggleBackgroundMode: (Boolean) -> Unit,
  onToggleBackgroundWifiLock: (Boolean) -> Unit,
  onRequestNotifications: () -> Unit,
  onNotify: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var aliasInput by remember { mutableStateOf(settings.nodeAlias) }
  var portInput by remember { mutableStateOf(settings.port.toString()) }
  var passphraseInput by remember { mutableStateOf("") }
  var showPassphrase by remember { mutableStateOf(false) }
  var trustIdInput by remember { mutableStateOf("") }
  var trustLabelInput by remember { mutableStateOf("") }

  LaunchedEffect(settings.nodeAlias) { aliasInput = settings.nodeAlias }
  LaunchedEffect(settings.port) { portInput = settings.port.toString() }

  val hasNotificationPermission =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
  val isIgnoringBatteryOpt =
    remember(context) {
      val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
      pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("config_screen"),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // ── Background Work & Persistence Card ─────────────────────────────────
    item {
      CyberSectionHeader(
        title = "Background Work",
        accentColor = if (backgroundServiceRunning) CyberMint else CyberAmber,
        trailing = if (backgroundServiceRunning) "ACTIVE" else "STANDBY",
      )
    }

    item {
      CyberPanel(
        accentColor = if (backgroundServiceRunning) CyberMint else CyberAmber,
        borderColor =
          if (backgroundServiceRunning) CyberMint.copy(alpha = 0.6f)
          else CyberAmber.copy(alpha = 0.55f),
        padding = PaddingValues(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("config_background_panel"),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "NODE DAEMON STATUS",
              style = MaterialTheme.typography.labelMedium,
              color = CyberTextSecondary,
            )
            CyberStatusPill(
              label = if (backgroundServiceRunning) "LISTENING IN BG" else "FG ONLY",
              color = if (backgroundServiceRunning) CyberMint else CyberAmber,
              pulsing = backgroundServiceRunning,
            )
          }

          CyberToggleRow(
            title = "Allow Work in Background",
            subtitle = "Keep UDP/TCP ${settings.port}, Wi-Fi Direct & incoming VoIP alive when minimized",
            checked = settings.backgroundModeEnabled,
            onCheckedChange = onToggleBackgroundMode,
            tag = "toggle_background_mode",
          )

          CyberToggleRow(
            title = "Low-Latency Wi-Fi Lock",
            subtitle = "Prevent Wi-Fi sleep so discovery packets and voice calls arrive instantly",
            checked = settings.backgroundKeepWifiLock,
            onCheckedChange = onToggleBackgroundWifiLock,
            tag = "toggle_background_wifi_lock",
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            CyberOutlinedButton(
              text = if (isIgnoringBatteryOpt) "Battery OK" else "Battery Settings",
              icon = Icons.Default.BatteryChargingFull,
              accentColor = if (isIgnoringBatteryOpt) CyberMint else CyberCyan,
              onClick = {
                runCatching {
                  val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                  context.startActivity(intent)
                }.recoverCatching {
                  val fallback =
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                      data = Uri.fromParts("package", context.packageName, null)
                    }
                  context.startActivity(fallback)
                }.onFailure {
                  onNotify("Open system Settings → Battery to allow unrestricted background use")
                }
              },
              modifier = Modifier.weight(1f),
              tag = "config_battery_settings_button",
            )
            if (!hasNotificationPermission) {
              CyberOutlinedButton(
                text = "Allow Alerts",
                icon = Icons.Default.NotificationsActive,
                accentColor = CyberAmber,
                onClick = onRequestNotifications,
                modifier = Modifier.weight(1f),
                tag = "config_allow_notifications_button",
              )
            }
          }
        }
      }
    }

    // ── Machine Authentication ID Card ─────────────────────────────────────
    item {
      CyberSectionHeader(
        title = "Machine Auth ID",
        accentColor = CyberMint,
        trailing = securityState.mode.shortBadge,
      )
    }

    item {
      CyberPanel(
        accentColor = CyberMint,
        borderColor = CyberMint.copy(alpha = 0.6f),
        padding = PaddingValues(14.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Default.VerifiedUser,
                contentDescription = "Machine Authentication ID",
                tint = CyberMint,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = "THIS DEVICE IDENTITY",
                style = MaterialTheme.typography.labelMedium,
                color = CyberTextSecondary,
              )
            }
            CyberStatusPill(
              label = if (securityState.passwordConfigured) "KEY SEALED" else "NO PASS",
              color = if (securityState.passwordConfigured) CyberMint else CyberAmber,
            )
          }

          Box(
            modifier =
              Modifier
                .fillMaxWidth()
                .clip(CutCornerShape(6.dp))
                .background(CyberSurface)
                .border(1.dp, CyberMint.copy(alpha = 0.45f), CutCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
              Text(
                text = securityState.machineId.ifBlank { "GENERATING..." },
                fontFamily = JetBrainsMonoFamily,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = CyberMint,
                letterSpacing = 1.sp,
              )
              if (securityState.machineFingerprint.isNotBlank()) {
                Text(
                  text = "SHA-256: ${securityState.machineFingerprint}",
                  fontFamily = JetBrainsMonoFamily,
                  fontSize = 9.sp,
                  color = CyberTextMuted,
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            CyberOutlinedButton(
              text = "Copy ID",
              icon = Icons.Default.ContentCopy,
              accentColor = CyberCyan,
              onClick = {
                val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clip?.setPrimaryClip(ClipData.newPlainText("Machine Auth ID", securityState.machineId))
                onNotify("Machine Auth ID copied")
              },
              modifier = Modifier.weight(1f),
              tag = "config_copy_machine_id",
            )
            CyberOutlinedButton(
              text = "Rotate ID",
              icon = Icons.Default.Autorenew,
              accentColor = CyberAmber,
              onClick = onRotateMachineId,
              modifier = Modifier.weight(1f),
              tag = "config_rotate_machine_id",
            )
          }
        }
      }
    }

    // ── Security Layer & Password Options ──────────────────────────────────
    item {
      CyberSectionHeader(title = "Security & Password", accentColor = CyberCyan)
    }

    item {
      CyberPanel(accentColor = CyberCyan, padding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            SecurityMode.entries.forEach { mode ->
              val selected = securityState.mode == mode
              val shape = CutCornerShape(6.dp)
              val accent =
                when (mode) {
                  SecurityMode.COMPAT -> CyberAmber
                  SecurityMode.PASSWORD_ENC -> CyberCyan
                  SecurityMode.TRUSTED_ONLY -> CyberMint
                }
              Surface(
                onClick = { onSetSecurityMode(mode) },
                shape = shape,
                color = if (selected) accent.copy(alpha = 0.2f) else CyberSurface,
                contentColor = if (selected) accent else CyberTextSecondary,
                modifier =
                  Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .border(1.dp, if (selected) accent else CyberBorder, shape)
                    .testTag("security_mode_${mode.name.lowercase()}"),
              ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                  Text(
                    text = mode.shortBadge,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                  )
                }
              }
            }
          }

          Text(
            text = securityState.mode.description,
            style = MaterialTheme.typography.bodySmall,
            color = CyberTextSecondary,
          )

          if (securityState.passwordConfigured) {
            Row(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clip(CutCornerShape(6.dp))
                  .background(CyberSurfaceRaised)
                  .border(1.dp, CyberCyan.copy(alpha = 0.4f), CutCornerShape(6.dp))
                  .padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                  imageVector = Icons.Default.Lock,
                  contentDescription = null,
                  tint = CyberCyan,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                  text = "KEY ACTIVE · FP:${securityState.passwordFingerprint}",
                  fontFamily = JetBrainsMonoFamily,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  color = CyberCyan,
                )
              }
              Surface(
                onClick = onClearPassphrase,
                color = CyberSurface,
                modifier = Modifier.heightIn(min = 36.dp),
              ) {
                Text(
                  text = "CLEAR",
                  fontFamily = JetBrainsMonoFamily,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  color = CyberRed,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
              }
            }
          }

          OutlinedTextField(
            value = passphraseInput,
            onValueChange = { passphraseInput = it.take(64) },
            label = {
              Text(
                if (securityState.passwordConfigured) "ROTATE SHARED PASSPHRASE"
                else "SET SHARED PASSPHRASE (MIN 4 CHARS)",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
              )
            },
            visualTransformation =
              if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
              IconButton(onClick = { showPassphrase = !showPassphrase }) {
                Icon(
                  imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                  contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase",
                  tint = CyberTextSecondary,
                )
              }
            },
            singleLine = true,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyberCyan,
                unfocusedBorderColor = CyberBorderBright,
                focusedContainerColor = CyberSurface,
                unfocusedContainerColor = CyberSurface,
                cursorColor = CyberCyan,
              ),
            shape = CutCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("config_passphrase_input"),
          )

          CyberPrimaryButton(
            text = if (securityState.passwordConfigured) "Update Key" else "Seal Passphrase",
            icon = Icons.Default.Key,
            enabled = passphraseInput.trim().length >= 4,
            onClick = {
              onSavePassphrase(passphraseInput)
              passphraseInput = ""
            },
            modifier = Modifier.fillMaxWidth(),
            tag = "config_save_passphrase_button",
          )
        }
      }
    }

    // ── Trusted Machines Allowlist ─────────────────────────────────────────
    item {
      CyberSectionHeader(
        title = "Trusted Machines",
        accentColor = CyberMagenta,
        trailing = "${securityState.trustedMachines.size} ID(S)",
      )
    }

    item {
      CyberPanel(accentColor = CyberMagenta, padding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = trustIdInput,
            onValueChange = { trustIdInput = it.uppercase().take(23) },
            label = {
              Text("MACHINE ID (DKT-XXXX-XXXX-XXXX-XXXX)", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp)
            },
            singleLine = true,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyberMagenta,
                unfocusedBorderColor = CyberBorderBright,
                focusedContainerColor = CyberSurface,
                unfocusedContainerColor = CyberSurface,
              ),
            shape = CutCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("config_trust_id_input"),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
              value = trustLabelInput,
              onValueChange = { trustLabelInput = it.take(24) },
              label = { Text("DEVICE LABEL", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp) },
              singleLine = true,
              colors =
                OutlinedTextFieldDefaults.colors(
                  focusedBorderColor = CyberCyan,
                  unfocusedBorderColor = CyberBorderBright,
                  focusedContainerColor = CyberSurface,
                  unfocusedContainerColor = CyberSurface,
                ),
              shape = CutCornerShape(8.dp),
              modifier = Modifier.weight(1f),
            )
            CyberPrimaryButton(
              text = "Add",
              icon = Icons.Default.AddModerator,
              accentColor = CyberMagenta,
              onClick = {
                onTrustMachine(trustIdInput, trustLabelInput)
                trustIdInput = ""
                trustLabelInput = ""
              },
              tag = "config_add_trusted_id_button",
            )
          }

          if (securityState.trustedMachines.isEmpty()) {
            Text(
              text = "No external Machine IDs pinned yet. Trust discovered peers from the Radar screen or paste their ID above.",
              style = MaterialTheme.typography.bodySmall,
              color = CyberTextMuted,
            )
          }
        }
      }
    }

    if (securityState.trustedMachines.isNotEmpty()) {
      items(securityState.trustedMachines, key = { it.machineId }) { machine ->
        CyberPanel(
          cut = 8.dp,
          accentColor = CyberMint,
          borderColor = CyberBorder,
          showBrackets = false,
          padding = PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Default.Shield,
              contentDescription = null,
              tint = CyberMint,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = machine.label,
                style = MaterialTheme.typography.bodyMedium,
                color = CyberTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = machine.machineId,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 11.sp,
                color = CyberMint,
              )
            }
            IconButton(onClick = { onRevokeTrustedMachine(machine.machineId) }) {
              Icon(
                imageVector = Icons.Default.DeleteOutline,
                contentDescription = "Revoke trusted machine",
                tint = CyberRed,
                modifier = Modifier.size(19.dp),
              )
            }
          }
        }
      }
    }

    // ── Node Identity ──────────────────────────────────────────────────────
    item {
      CyberSectionHeader(title = "Node Identity", accentColor = CyberCyan)
    }

    item {
      CyberPanel(accentColor = CyberCyan, padding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          OutlinedTextField(
            value = aliasInput,
            onValueChange = { aliasInput = it.take(32) },
            label = { Text("NODE ALIAS", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
            singleLine = true,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyberCyan,
                unfocusedBorderColor = CyberBorderBright,
                focusedLabelColor = CyberCyan,
                unfocusedLabelColor = CyberTextSecondary,
                focusedContainerColor = CyberSurface,
                unfocusedContainerColor = CyberSurface,
                cursorColor = CyberCyan,
              ),
            shape = CutCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("config_alias_input"),
          )
          CyberPrimaryButton(
            text = "Apply Alias",
            icon = Icons.Default.Save,
            onClick = { onSaveAlias(aliasInput) },
            modifier = Modifier.fillMaxWidth(),
            tag = "config_save_alias_button",
          )

          OutlinedTextField(
            value = portInput,
            onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
            label = {
              Text(
                "UDP/TCP PORT (DEFAULT 4644)",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 11.sp,
              )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyberMagenta,
                unfocusedBorderColor = CyberBorderBright,
                focusedLabelColor = CyberMagenta,
                unfocusedLabelColor = CyberTextSecondary,
                focusedContainerColor = CyberSurface,
                unfocusedContainerColor = CyberSurface,
                cursorColor = CyberMagenta,
              ),
            shape = CutCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("config_port_input"),
          )
          CyberPrimaryButton(
            text = "Rebind Socket Port",
            icon = Icons.Default.Save,
            accentColor = CyberMagenta,
            onClick = { onSavePort(portInput) },
            modifier = Modifier.fillMaxWidth(),
            tag = "config_save_port_button",
          )
        }
      }
    }

    // ── Transfer & HUD Toggles ─────────────────────────────────────────────
    item {
      CyberSectionHeader(title = "Transfer & HUD", accentColor = CyberMagenta)
    }

    item {
      CyberPanel(accentColor = CyberMagenta, padding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          CyberToggleRow(
            title = "Auto-Accept Incoming",
            subtitle = "Save verified transfers immediately without confirmation modal",
            checked = settings.autoAcceptIncoming,
            onCheckedChange = onToggleAutoAccept,
            tag = "toggle_auto_accept",
          )
          CyberToggleRow(
            title = "CRT Scanline Overlay",
            subtitle = "Subtle horizontal phosphor scanlines across the HUD",
            checked = settings.scanlinesEnabled,
            onCheckedChange = onToggleScanlines,
            tag = "toggle_scanlines",
          )
          CyberToggleRow(
            title = "Tactical Matrix Grid",
            subtitle = "Background vector grid inspired by egui/iced dashboards",
            checked = settings.gridBackdropEnabled,
            onCheckedChange = onToggleGridBackdrop,
            tag = "toggle_grid",
          )
        }
      }
    }

    // ── Storage & Protocol ─────────────────────────────────────────────────
    item {
      CyberSectionHeader(title = "Storage & Protocol", accentColor = CyberMint)
    }

    item {
      CyberPanel(accentColor = CyberMint, padding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Default.Folder,
              contentDescription = null,
              tint = CyberMint,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = "RECEIVE PATH: Downloads/Dukto",
              fontFamily = JetBrainsMonoFamily,
              fontSize = 12.sp,
              color = CyberMint,
            )
          }
          Row(verticalAlignment = Alignment.Top) {
            Icon(
              imageVector = Icons.Default.Info,
              contentDescription = null,
              tint = CyberCyan,
              modifier = Modifier.size(18.dp).padding(top = 2.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text =
                "Dukto R6 compatible + optional AES-256-GCM layer (DUKSEC01 TCP & 0x20 UDP VoIP) with PBKDF2-HMAC-SHA256 key derivation and Keystore-sealed passphrase storage. Device: ${nodeInfo.deviceModel}.",
              style = MaterialTheme.typography.bodyMedium,
              color = CyberTextSecondary,
            )
          }
        }
      }
    }

    if (securityState.mode == SecurityMode.COMPAT) {
      item {
        CyberPanel(
          accentColor = CyberAmber,
          borderColor = CyberAmber.copy(alpha = 0.6f),
          padding = PaddingValues(14.dp),
        ) {
          Row(verticalAlignment = Alignment.Top) {
            Icon(
              imageVector = Icons.Default.WarningAmber,
              contentDescription = "Security notice",
              tint = CyberAmber,
              modifier = Modifier.size(20.dp).padding(top = 2.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                text = "OPEN LAN MODE ACTIVE",
                style = MaterialTheme.typography.titleSmall,
                color = CyberAmber,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text =
                  "Set a shared passphrase and switch to AES-GCM or STRICT mode above to encrypt all file, text, and VoIP traffic and authenticate Machine IDs.",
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

@Composable
private fun CyberToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  tag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = CyberTextPrimary,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = CyberTextMuted,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      colors =
        SwitchDefaults.colors(
          checkedThumbColor = CyberCyan,
          checkedTrackColor = CyberCyan.copy(alpha = 0.28f),
          checkedBorderColor = CyberCyan,
          uncheckedThumbColor = CyberTextSecondary,
          uncheckedTrackColor = CyberSurfaceRaised,
          uncheckedBorderColor = CyberBorder,
        ),
      modifier = Modifier.testTag(tag),
    )
  }
}
