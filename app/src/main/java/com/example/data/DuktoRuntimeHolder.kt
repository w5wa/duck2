package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-scoped holder sharing a single DuktoProtocolEngine and SettingsStore
 * between DuktoViewModel and DuktoBackgroundService so sockets, peers, history,
 * logs, and live VoIP calls survive UI minimize/close when background work is enabled.
 */
object DuktoRuntimeHolder {
  @Volatile private var engineInstance: DuktoProtocolEngine? = null
  @Volatile private var settingsStoreInstance: SettingsStore? = null

  private val uiAttached = AtomicBoolean(false)
  private val _isBackgroundRunning = MutableStateFlow(false)
  val isBackgroundRunning: StateFlow<Boolean> = _isBackgroundRunning.asStateFlow()

  fun getEngine(context: Context): DuktoProtocolEngine {
    return engineInstance ?: synchronized(this) {
      engineInstance ?: DuktoProtocolEngine(context.applicationContext).also {
        engineInstance = it
      }
    }
  }

  fun getSettingsStore(context: Context): SettingsStore {
    return settingsStoreInstance ?: synchronized(this) {
      settingsStoreInstance ?: SettingsStore(context.applicationContext).also {
        settingsStoreInstance = it
      }
    }
  }

  fun setUiAttached(attached: Boolean) {
    uiAttached.set(attached)
  }

  fun isUiAttached(): Boolean = uiAttached.get()

  fun setBackgroundRunning(running: Boolean) {
    _isBackgroundRunning.value = running
  }

  fun shutdownIfIdle() {
    if (!uiAttached.get() && !_isBackgroundRunning.value) {
      engineInstance?.shutdown()
    }
  }
}
