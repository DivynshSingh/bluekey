package io.bluekey.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import io.bluekey.core.bluetooth.BluetoothDeviceRegistry
import io.bluekey.core.permissions.BluetoothPermissionHelper
import io.bluekey.core.transport.HidDeviceTransport
import io.bluekey.core.transport.TransportState
import io.bluekey.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Coordinates the active Bluetooth HID session, foreground service lifetime, and adapter state.
 */
class SessionCoordinator(
  context: Context,
  val settingsStore: SettingsStore,
  val deviceRegistry: BluetoothDeviceRegistry,
) {
  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  val transport = HidDeviceTransport(
    context = appContext,
    registry = deviceRegistry,
    descriptorRefreshNeededProvider = { settingsStore.descriptorRefreshNeeded },
    disconnectAudioProfilesEnabledProvider = {
      settingsStore.settings.value.disconnectAudioProfiles
    },
    onHostConnectedSuccess = { address ->
      settingsStore.markDescriptorRevisionCurrent()
      settingsStore.update { it.copy(lastHostAddress = address) }
    },
  )

  private val _appVisible = MutableStateFlow(false)
  val appVisible: StateFlow<Boolean> = _appVisible.asStateFlow()

  init {
    scope.launch {
      deviceRegistry.isEnabled.collect { enabled ->
        if (enabled && (_appVisible.value || shouldKeepForegroundSession(_appVisible.value, transport.state.value))) {
          ensureSessionRunning()
        } else if (!enabled) {
          transport.releaseAllInputs()
        }
      }
    }

    scope.launch {
      combine(_appVisible, transport.state) { visible, state ->
        shouldKeepForegroundSession(visible, state)
      }.collect { keepRunning ->
        if (keepRunning && BluetoothPermissionHelper.hasBluetoothPermissions(appContext)) {
          startForegroundServiceSafely()
        }
      }
    }
  }

  fun onAppVisibilityChanged(visible: Boolean) {
    _appVisible.value = visible
    if (visible) {
      deviceRegistry.refreshState()
      ensureSessionRunning()
    } else {
      transport.releaseAllInputs()
    }
  }

  fun onPermissionsUpdated() {
    deviceRegistry.refreshState()
    ensureSessionRunning()
  }

  fun ensureSessionRunning() {
    if (!BluetoothPermissionHelper.hasBluetoothPermissions(appContext)) return
    startForegroundServiceSafely()
    scope.launch {
      transport.ensureReady()
    }
  }

  fun connectToHost(address: String) {
    if (!BluetoothPermissionHelper.hasBluetoothPermissions(appContext)) return
    startForegroundServiceSafely()
    transport.connectToHost(address)
  }

  fun disconnectHost() {
    transport.disconnectHost()
  }

  fun releaseAllInputs() {
    transport.releaseAllInputs()
  }

  private fun startForegroundServiceSafely() {
    runCatching {
      val intent = Intent(appContext, BluekeyConnectionService::class.java)
      ContextCompat.startForegroundService(appContext, intent)
    }
  }
}

internal fun shouldKeepForegroundSession(
  appVisible: Boolean,
  state: TransportState,
): Boolean =
  when (state) {
    TransportState.BluetoothOff,
    TransportState.PermissionsRequired,
    TransportState.Unsupported,
    is TransportState.ProfileUnavailable, -> false
    is TransportState.Connecting,
    is TransportState.Connected, -> true
    else -> appVisible
  }
