package io.bluekey.core.transport

import io.bluekey.core.protocol.HostLedState
import io.bluekey.core.protocol.InputCommand
import kotlinx.coroutines.flow.StateFlow

/** Unified connection state across Phase 1 HID and future Phase 2 socket transports. */
sealed interface TransportState {
  data object Idle : TransportState
  data object PermissionsRequired : TransportState
  data object BluetoothOff : TransportState
  data object Unsupported : TransportState
  data object Registering : TransportState
  data object Ready : TransportState
  data class Connecting(val hostName: String, val hostAddress: String) : TransportState
  data class Connected(val hostName: String, val hostAddress: String) : TransportState
  data class ProfileUnavailable(val reason: String) : TransportState
  data class Error(val message: String) : TransportState
}

/** Diagnostic snapshot for troubleshooting PC pairing and SDP registration. */
data class HidDiagnostics(
  val bluetoothEnabled: Boolean = false,
  val proxyBound: Boolean = false,
  val appRegistered: Boolean = false,
  val activeHostAddress: String? = null,
  val protocolMode: Int = 1,
  val descriptorRefreshNeeded: Boolean = false,
  val statusMessage: String = "Idle",
)

/**
 * Transport-agnostic input sink consumed by the Trackpad & Keyboard controllers.
 */
interface InputOutputSink {
  val state: StateFlow<TransportState>
  val hostLedState: StateFlow<HostLedState>
  val diagnostics: StateFlow<HidDiagnostics>

  fun send(command: InputCommand)

  fun releaseAllInputs()
}
