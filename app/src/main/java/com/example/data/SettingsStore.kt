package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.duktoDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "dukto_cyber_prefs")

class SettingsStore(private val context: Context) {

  private object Keys {
    val NODE_ALIAS = stringPreferencesKey("node_alias")
    val PORT = intPreferencesKey("port")
    val AUTO_ACCEPT = booleanPreferencesKey("auto_accept_incoming")
    val SCANLINES = booleanPreferencesKey("scanlines_enabled")
    val GRID_BACKDROP = booleanPreferencesKey("grid_backdrop_enabled")
    val BACKGROUND_MODE = booleanPreferencesKey("background_mode_enabled")
    val BACKGROUND_WIFI_LOCK = booleanPreferencesKey("background_keep_wifi_lock")

    // Security & Machine Auth Identity
    val SECURITY_MODE = stringPreferencesKey("security_mode")
    val MACHINE_ID = stringPreferencesKey("machine_id")
    val MACHINE_FINGERPRINT = stringPreferencesKey("machine_fingerprint")
    val SEALED_PASSPHRASE = stringPreferencesKey("sealed_passphrase_v1")
    val PASSWORD_FINGERPRINT = stringPreferencesKey("password_fingerprint")
    val TRUSTED_MACHINES_JSON = stringPreferencesKey("trusted_machines_json")
  }

  val settingsFlow: Flow<AppSettings> =
    context.duktoDataStore.data.map { prefs ->
      val rawPort = prefs[Keys.PORT] ?: AppSettings.DEFAULT_PORT
      val validPort =
        if (rawPort in AppSettings.MIN_PORT..AppSettings.MAX_PORT) rawPort
        else AppSettings.DEFAULT_PORT
      val alias = prefs[Keys.NODE_ALIAS]?.trim().takeUnless { it.isNullOrEmpty() }
        ?: AppSettings.defaultAlias()
      AppSettings(
        nodeAlias = alias,
        port = validPort,
        autoAcceptIncoming = prefs[Keys.AUTO_ACCEPT] ?: true,
        scanlinesEnabled = prefs[Keys.SCANLINES] ?: true,
        gridBackdropEnabled = prefs[Keys.GRID_BACKDROP] ?: true,
        backgroundModeEnabled = prefs[Keys.BACKGROUND_MODE] ?: true,
        backgroundKeepWifiLock = prefs[Keys.BACKGROUND_WIFI_LOCK] ?: true,
      )
    }

  val securityStateFlow: Flow<SecurityState> =
    context.duktoDataStore.data.map { prefs ->
      val modeName = prefs[Keys.SECURITY_MODE]
      val mode =
        SecurityMode.entries.firstOrNull { it.name == modeName } ?: SecurityMode.COMPAT
      val id = prefs[Keys.MACHINE_ID].orEmpty()
      val fp = prefs[Keys.MACHINE_FINGERPRINT].orEmpty()
      val passFp = prefs[Keys.PASSWORD_FINGERPRINT].orEmpty()
      val sealed = prefs[Keys.SEALED_PASSPHRASE]
      val trusted = decodeTrustedMachines(prefs[Keys.TRUSTED_MACHINES_JSON])
      SecurityState(
        mode = mode,
        machineId = id,
        machineFingerprint = fp,
        passwordConfigured = !sealed.isNullOrBlank() && passFp.isNotBlank(),
        passwordFingerprint = passFp,
        trustedMachines = trusted,
      )
    }

  suspend fun ensureMachineIdentity(): Pair<String, String> {
    val prefs = context.duktoDataStore.data.first()
    val existingId = prefs[Keys.MACHINE_ID]
    val existingFp = prefs[Keys.MACHINE_FINGERPRINT]
    if (!existingId.isNullOrBlank() && !existingFp.isNullOrBlank()) {
      return existingId to existingFp
    }
    return rotateMachineIdentity()
  }

  suspend fun rotateMachineIdentity(): Pair<String, String> {
    val (newId, newFp) = SecurityCrypto.generateMachineIdentity()
    context.duktoDataStore.edit {
      it[Keys.MACHINE_ID] = newId
      it[Keys.MACHINE_FINGERPRINT] = newFp
    }
    return newId to newFp
  }

  suspend fun loadUnsealedPassphrase(): String? {
    val prefs = context.duktoDataStore.data.first()
    return SecurityCrypto.unsealSecret(prefs[Keys.SEALED_PASSPHRASE])
  }

  suspend fun savePassphrase(passphrase: String): Boolean {
    val clean = passphrase.trim()
    if (clean.length < 4) return false
    val sealed = SecurityCrypto.sealSecret(clean) ?: return false
    val fp = SecurityCrypto.computePasswordFingerprint(clean)
    context.duktoDataStore.edit {
      it[Keys.SEALED_PASSPHRASE] = sealed
      it[Keys.PASSWORD_FINGERPRINT] = fp
    }
    return true
  }

  suspend fun clearPassphrase() {
    context.duktoDataStore.edit {
      it.remove(Keys.SEALED_PASSPHRASE)
      it.remove(Keys.PASSWORD_FINGERPRINT)
      // Drop back to COMPAT mode so node isn't stuck expecting an unset password
      it[Keys.SECURITY_MODE] = SecurityMode.COMPAT.name
    }
  }

  suspend fun updateSecurityMode(mode: SecurityMode) {
    context.duktoDataStore.edit { it[Keys.SECURITY_MODE] = mode.name }
  }

  suspend fun addOrUpdateTrustedMachine(machine: TrustedMachine) {
    val normalizedId = machine.machineId.trim().uppercase()
    if (!SecurityCrypto.isValidMachineId(normalizedId)) return
    context.duktoDataStore.edit { prefs ->
      val current = decodeTrustedMachines(prefs[Keys.TRUSTED_MACHINES_JSON]).toMutableList()
      val idx = current.indexOfFirst { it.machineId == normalizedId }
      val entry = machine.copy(machineId = normalizedId)
      if (idx >= 0) current[idx] = entry else current.add(0, entry)
      prefs[Keys.TRUSTED_MACHINES_JSON] = encodeTrustedMachines(current)
    }
  }

  suspend fun removeTrustedMachine(machineId: String) {
    val normalizedId = machineId.trim().uppercase()
    context.duktoDataStore.edit { prefs ->
      val filtered =
        decodeTrustedMachines(prefs[Keys.TRUSTED_MACHINES_JSON]).filterNot {
          it.machineId == normalizedId
        }
      prefs[Keys.TRUSTED_MACHINES_JSON] = encodeTrustedMachines(filtered)
    }
  }

  suspend fun updateNodeAlias(alias: String) {
    val sanitized = alias.trim().take(32).ifEmpty { AppSettings.defaultAlias() }
    context.duktoDataStore.edit { it[Keys.NODE_ALIAS] = sanitized }
  }

  suspend fun updatePort(port: Int) {
    val clamped = port.coerceIn(AppSettings.MIN_PORT, AppSettings.MAX_PORT)
    context.duktoDataStore.edit { it[Keys.PORT] = clamped }
  }

  suspend fun updateAutoAccept(enabled: Boolean) {
    context.duktoDataStore.edit { it[Keys.AUTO_ACCEPT] = enabled }
  }

  suspend fun updateScanlines(enabled: Boolean) {
    context.duktoDataStore.edit { it[Keys.SCANLINES] = enabled }
  }

  suspend fun updateGridBackdrop(enabled: Boolean) {
    context.duktoDataStore.edit { it[Keys.GRID_BACKDROP] = enabled }
  }

  suspend fun updateBackgroundMode(enabled: Boolean) {
    context.duktoDataStore.edit { it[Keys.BACKGROUND_MODE] = enabled }
  }

  suspend fun updateBackgroundKeepWifiLock(enabled: Boolean) {
    context.duktoDataStore.edit { it[Keys.BACKGROUND_WIFI_LOCK] = enabled }
  }

  private fun encodeTrustedMachines(list: List<TrustedMachine>): String {
    val arr = JSONArray()
    list.forEach { m ->
      arr.put(
        JSONObject().apply {
          put("id", m.machineId)
          put("label", m.label)
          put("ip", m.lastIp)
          put("ts", m.trustedAtMs)
        }
      )
    }
    return arr.toString()
  }

  private fun decodeTrustedMachines(json: String?): List<TrustedMachine> {
    if (json.isNullOrBlank()) return emptyList()
    return runCatching {
      val arr = JSONArray(json)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val id = obj.optString("id").trim().uppercase()
          if (!SecurityCrypto.isValidMachineId(id)) continue
          add(
            TrustedMachine(
              machineId = id,
              label = obj.optString("label").ifBlank { id },
              lastIp = obj.optString("ip"),
              trustedAtMs = obj.optLong("ts", System.currentTimeMillis()),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }
}
