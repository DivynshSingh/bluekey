package io.bluekey.core.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Process
import android.util.Log
import io.bluekey.core.bluetooth.BluetoothDeviceRegistry
import io.bluekey.core.permissions.BluetoothPermissionHelper
import io.bluekey.core.protocol.HostLedState
import io.bluekey.core.protocol.HidReportDescriptor
import io.bluekey.core.protocol.HidReportEncoder
import io.bluekey.core.protocol.InputCommand
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Phase 1 Bluetooth Classic HID Device transport wrapping [BluetoothHidDevice].
 * Must be driven from an active foreground service (`connectedDevice`) so Android does not
 * auto-unregister the SDP application when the activity loses focus.
 */
class HidDeviceTransport(
  context: Context,
  private val registry: BluetoothDeviceRegistry,
  private val descriptorRefreshNeededProvider: () -> Boolean = { false },
  private val disconnectAudioProfilesEnabledProvider: () -> Boolean = { false },
  private val onHostConnectedSuccess: (address: String) -> Unit = {},
) : InputOutputSink {

  private companion object {
    const val TAG = "BluekeyHID"
    const val PROXY_TIMEOUT_MS = 8_000L
    const val POST_REGISTER_CONNECT_DELAY_MS = 600L
    const val MOTION_FLUSH_INTERVAL_MS = 18L // ~55 Hz: smooth pointer while sharing 2.4 GHz combo radios cleanly
  }

  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val reportExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread({
      Process.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND)
      runnable.run()
    }, "bluekey-hid-sender")
  }

  private val callbackExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "bluekey-hid-callbacks")
  }

  private val _state = MutableStateFlow<TransportState>(TransportState.Idle)
  override val state: StateFlow<TransportState> = _state.asStateFlow()

  private val _hostLedState = MutableStateFlow(HostLedState())
  override val hostLedState: StateFlow<HostLedState> = _hostLedState.asStateFlow()

  private val _diagnostics = MutableStateFlow(HidDiagnostics())
  override val diagnostics: StateFlow<HidDiagnostics> = _diagnostics.asStateFlow()

  private val motionAccumulator = ConflatedMotionAccumulator()
  private val lastReports = ConcurrentHashMap<Int, ByteArray>()
  private val connectionEpoch = AtomicLong(0L)
  private val lifecycleMutex = Mutex()

  @Volatile private var hidProfile: BluetoothHidDevice? = null
  @Volatile private var activeHost: BluetoothDevice? = null
  @Volatile private var pendingProxyDeferred: CompletableDeferred<BluetoothHidDevice?>? = null
  @Volatile private var protocolMode: Int = BluetoothHidDevice.PROTOCOL_REPORT_MODE.toInt()
  @Volatile private var requestedHostAddress: String? = null
  @Volatile private var manualRequestPending = false
  @Volatile private var disconnectingOrRecovering = false
  @Volatile private var closed = false

  private val appRegisteredFlow = MutableStateFlow(false)
  private val motionWakeSignal = Channel<Unit>(Channel.CONFLATED)
  private var motionPumpJob: Job? = null
  private var connectJob: Job? = null

  private val registrationCoordinator = HidRegistrationCoordinator(
    facade = object : HidRegistrationFacade {
      override val registrationState: StateFlow<Boolean> = appRegisteredFlow

      @SuppressLint("MissingPermission")
      override suspend fun unregisterApp(): Boolean {
        val hid = hidProfile ?: return true
        if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) return false
        return runCatching {
          if (appRegisteredFlow.value) hid.unregisterApp() else true
        }.onSuccess {
          appRegisteredFlow.value = false
        }.getOrDefault(false)
      }

      @SuppressLint("MissingPermission")
      override suspend fun registerApp(): Boolean {
        val hid = hidProfile ?: return false
        if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) return false
        val sdp = BluetoothHidDeviceAppSdpSettings(
          HidReportDescriptor.SDP_NAME,
          HidReportDescriptor.SDP_DESCRIPTION,
          HidReportDescriptor.SDP_PROVIDER,
          BluetoothHidDevice.SUBCLASS1_COMBO,
          HidReportDescriptor.REPORT_MAP,
        )
        return runCatching {
          hid.registerApp(sdp, null, null, callbackExecutor, hidCallback)
        }.getOrDefault(false)
      }
    },
  )

  private val connectionCoordinator = HidConnectionCoordinator(
    facade = object : HidConnectionFacade {
      @SuppressLint("MissingPermission")
      override fun state(address: String): HostLinkState {
        val hid = hidProfile ?: return HostLinkState.DISCONNECTED
        val device = registry.resolveDevice(address) ?: return HostLinkState.DISCONNECTED
        if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) {
          return HostLinkState.DISCONNECTED
        }
        return when (runCatching { hid.getConnectionState(device) }.getOrDefault(BluetoothProfile.STATE_DISCONNECTED)) {
          BluetoothProfile.STATE_CONNECTED -> HostLinkState.CONNECTED
          BluetoothProfile.STATE_CONNECTING -> HostLinkState.CONNECTING
          BluetoothProfile.STATE_DISCONNECTING -> HostLinkState.DISCONNECTING
          else -> HostLinkState.DISCONNECTED
        }
      }

      @SuppressLint("MissingPermission")
      override fun busyAddresses(): List<String> {
        val hid = hidProfile ?: return emptyList()
        if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) return emptyList()
        val states = intArrayOf(
          BluetoothProfile.STATE_CONNECTED,
          BluetoothProfile.STATE_CONNECTING,
          BluetoothProfile.STATE_DISCONNECTING,
        )
        return runCatching { hid.getDevicesMatchingConnectionStates(states).map { it.address } }
          .getOrDefault(emptyList())
      }

      @SuppressLint("MissingPermission")
      override fun connect(address: String): Boolean {
        val hid = hidProfile ?: return false
        val device = registry.resolveDevice(address) ?: return false
        if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) return false
        return runCatching { hid.connect(device) }.getOrDefault(false)
      }

      @SuppressLint("MissingPermission")
      override fun disconnect(address: String): Boolean {
        val hid = hidProfile ?: return false
        val device = registry.resolveDevice(address) ?: return false
        if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) return false
        return runCatching { hid.disconnect(device) }.getOrDefault(false)
      }
    },
  )

  private val profileListener = object : BluetoothProfile.ServiceListener {
    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
      if (profile == BluetoothProfile.HID_DEVICE && proxy is BluetoothHidDevice) {
        hidProfile = proxy
        pendingProxyDeferred?.complete(proxy)
        updateDiagnostics("HID proxy bound")
      }
    }

    override fun onServiceDisconnected(profile: Int) {
      if (profile == BluetoothProfile.HID_DEVICE) {
        hidProfile = null
        appRegisteredFlow.value = false
        handleDisconnectedHost()
        updateDiagnostics("HID proxy disconnected")
        _state.value = TransportState.Idle
      }
    }
  }

  private val hidCallback = object : BluetoothHidDevice.Callback() {
    @SuppressLint("MissingPermission")
    override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
      Log.i(TAG, "onAppStatusChanged(registered=$registered, plugged=${pluggedDevice?.address})")
      appRegisteredFlow.value = registered
      if (!registered) {
        handleDisconnectedHost()
        if (_state.value !is TransportState.BluetoothOff &&
          _state.value !is TransportState.PermissionsRequired
        ) {
          _state.value = TransportState.Idle
        }
        updateDiagnostics("HID SDP unregistered")
        return
      }

      updateDiagnostics("HID SDP registered")
      if (activeHost == null) {
        _state.value = TransportState.Ready
      }

      if (pluggedDevice != null &&
        canAdoptIncomingHost(
          incomingAddress = pluggedDevice.address,
          requestedAddress = requestedHostAddress,
          manualRequestPending = manualRequestPending,
          disconnectingOrRecovering = disconnectingOrRecovering,
        )
      ) {
        val currentState = runCatching { hidProfile?.getConnectionState(pluggedDevice) }
          .getOrDefault(BluetoothProfile.STATE_DISCONNECTED)
        if (currentState == BluetoothProfile.STATE_CONNECTED) {
          adoptConnectedDevice(pluggedDevice)
        }
      }
    }

    @SuppressLint("MissingPermission")
    override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
      val address = device?.address ?: return
      Log.i(TAG, "onConnectionStateChanged(device=$address, state=$state, bond=${device.bondState})")
      val linkState = when (state) {
        BluetoothProfile.STATE_CONNECTED -> HostLinkState.CONNECTED
        BluetoothProfile.STATE_CONNECTING -> HostLinkState.CONNECTING
        BluetoothProfile.STATE_DISCONNECTING -> HostLinkState.DISCONNECTING
        else -> HostLinkState.DISCONNECTED
      }
      connectionCoordinator.onStateChanged(address, linkState)

      when (state) {
        BluetoothProfile.STATE_CONNECTING -> {
          registry.stopDiscovery()
          val hostName = safeDeviceName(device)
          _state.value = TransportState.Connecting(hostName, address)
          updateDiagnostics("Connecting to $hostName...")
        }
        BluetoothProfile.STATE_CONNECTED -> {
          registry.stopDiscovery()
          if (canAdoptIncomingHost(
              incomingAddress = address,
              requestedAddress = requestedHostAddress,
              manualRequestPending = manualRequestPending,
              disconnectingOrRecovering = disconnectingOrRecovering,
            )
          ) {
            adoptConnectedDevice(device)
          }
        }
        BluetoothProfile.STATE_DISCONNECTED -> {
          if (activeHost?.address == address) {
            handleDisconnectedHost()
            _state.value = if (appRegisteredFlow.value) TransportState.Ready else TransportState.Idle
            updateDiagnostics("Disconnected from ${safeDeviceName(device)}")
          }
        }
      }
    }

    @SuppressLint("MissingPermission")
    override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
      val hid = hidProfile ?: return
      val target = device ?: return
      val reportId = id.toInt() and 0xFF
      Log.i(TAG, "onGetReport(device=${target.address}, type=$type, id=$reportId, buf=$bufferSize)")
      if (type != BluetoothHidDevice.REPORT_TYPE_INPUT) {
        runCatching { hid.reportError(target, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ) }
        return
      }
      val payload = lastReports[reportId] ?: HidReportEncoder.emptyReportForId(reportId)
      if (payload == null) {
        runCatching { hid.reportError(target, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID) }
        return
      }
      runCatching { hid.replyReport(target, type, id, payload) }
    }

    override fun onSetProtocol(device: BluetoothDevice?, protocol: Byte) {
      protocolMode = protocol.toInt() and 0xFF
      Log.i(TAG, "onSetProtocol(device=${device?.address}, protocol=$protocolMode)")
      updateDiagnostics("Protocol mode set to $protocolMode")
    }

    override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
      Log.i(TAG, "onSetReport(device=${device?.address}, type=$type, id=${id.toInt() and 0xFF}, len=${data?.size ?: 0})")
      if (type == BluetoothHidDevice.REPORT_TYPE_OUTPUT &&
        (id.toInt() and 0xFF) == HidReportDescriptor.REPORT_ID_KEYBOARD
      ) {
        _hostLedState.value = HidReportEncoder.decodeLedOutputReport(data)
      }
    }

    override fun onVirtualCableUnplug(device: BluetoothDevice?) {
      if (device != null && activeHost?.address == device.address) {
        handleDisconnectedHost()
        _state.value = if (appRegisteredFlow.value) TransportState.Ready else TransportState.Idle
        updateDiagnostics("Host unplugged virtual cable")
      }
    }
  }

  init {
    startMotionPump()
  }

  /** Ensures Bluetooth proxy is bound and SDP application is registered when ready. */
  @SuppressLint("MissingPermission")
  suspend fun ensureReady(): Boolean =
    lifecycleMutex.withLock {
      if (closed) return@withLock false
      val adapter = registry.adapter
      if (adapter == null) {
        _state.value = TransportState.Unsupported
        updateDiagnostics("Bluetooth hardware unavailable")
        return@withLock false
      }
      if (!BluetoothPermissionHelper.hasBluetoothPermissions(appContext)) {
        _state.value = TransportState.PermissionsRequired
        updateDiagnostics("Bluetooth permissions required")
        return@withLock false
      }
      if (!adapter.isEnabled) {
        handleDisconnectedHost()
        appRegisteredFlow.value = false
        _state.value = TransportState.BluetoothOff
        updateDiagnostics("Bluetooth radio is turned off")
        return@withLock false
      }

      if (appRegisteredFlow.value && hidProfile != null) {
        if (activeHost == null) _state.value = TransportState.Ready
        return@withLock true
      }

      registry.stopDiscovery()
      _state.value = TransportState.Registering
      updateDiagnostics("Binding HID Device profile...")

      val proxy = hidProfile ?: run {
        val deferred = CompletableDeferred<BluetoothHidDevice?>()
        pendingProxyDeferred = deferred
        val requested = runCatching {
          adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.HID_DEVICE)
        }.getOrDefault(false)
        if (!requested) {
          pendingProxyDeferred = null
          _state.value = TransportState.ProfileUnavailable("HID Device profile unavailable on this ROM")
          updateDiagnostics("getProfileProxy(HID_DEVICE) returned false")
          return@withLock false
        }
        withTimeoutOrNull(PROXY_TIMEOUT_MS) { deferred.await() }
      }

      if (proxy == null) {
        _state.value = TransportState.ProfileUnavailable(
          "This device ROM did not expose the Bluetooth HID Device service.",
        )
        updateDiagnostics("Timed out waiting for HID_DEVICE proxy")
        return@withLock false
      }

      return@withLock when (registrationCoordinator.register(forceReset = !appRegisteredFlow.value)) {
        RegistrationResult.REGISTERED -> {
          if (activeHost == null) _state.value = TransportState.Ready
          updateDiagnostics("Ready to pair or connect")
          true
        }
        RegistrationResult.REJECTED -> {
          _state.value = TransportState.ProfileUnavailable(
            "HID registration rejected (another Bluetooth input app may be active).",
          )
          updateDiagnostics("registerApp() rejected")
          false
        }
        RegistrationResult.TIMED_OUT -> {
          _state.value = TransportState.Error("HID registration timed out")
          updateDiagnostics("registerApp() callback timed out")
          false
        }
        RegistrationResult.TEARDOWN_FAILED -> {
          _state.value = TransportState.Error("Failed resetting stale HID registration")
          updateDiagnostics("unregisterApp() failed")
          false
        }
      }
    }

  /** Connects to a bonded PC host, disconnecting any previous host cleanly first. */
  @SuppressLint("MissingPermission")
  fun connectToHost(address: String) {
    connectJob?.cancel()
    connectJob = scope.launch {
      if (!ensureReady()) return@launch
      val device = registry.resolveDevice(address)
      if (device == null) {
        _state.value = TransportState.Error("Invalid Bluetooth device address")
        return@launch
      }
      if (device.bondState != BluetoothDevice.BOND_BONDED) {
        Log.w(TAG, "connectToHost aborted: device=$address bondState=${device.bondState} != BOND_BONDED")
        _state.value = TransportState.Ready
        updateDiagnostics("Device is not bonded yet. Complete Bluetooth pairing on PC first.")
        return@launch
      }
      registry.stopDiscovery()
      val hostName = safeDeviceName(device)
      Log.i(TAG, "connectToHost(address=$address, name=$hostName, bondState=${device.bondState})")
      requestedHostAddress = address
      manualRequestPending = true
      disconnectingOrRecovering = false
      _state.value = TransportState.Connecting(hostName, address)
      updateDiagnostics("Settling SDP and connecting to $hostName...")

      delay(POST_REGISTER_CONNECT_DELAY_MS)
      val result = connectionCoordinator.connect(address = address, allowHostSwitch = true)
      Log.i(TAG, "connectToHost result=$result for address=$address")
      manualRequestPending = false

      when (result) {
        ConnectionResult.CONNECTED -> adoptConnectedDevice(device)
        ConnectionResult.TIMED_OUT -> {
          _state.value = TransportState.Ready
          updateDiagnostics(
            "Connection timed out. If already paired before an app update, Forget & re-pair on PC.",
          )
        }
        ConnectionResult.COMMAND_REJECTED -> {
          _state.value = TransportState.Ready
          updateDiagnostics("Host rejected HID connection. Ensure PC pairing is complete.")
        }
        ConnectionResult.DISCONNECT_TIMED_OUT,
        ConnectionResult.HOST_ALREADY_CONNECTED, -> {
          _state.value = TransportState.Ready
          updateDiagnostics("Could not switch from previous host")
        }
      }
    }
  }

  fun disconnectHost() {
    connectJob?.cancel()
    scope.launch {
      disconnectingOrRecovering = true
      manualRequestPending = false
      requestedHostAddress = null
      releaseAllInputs()
      connectionCoordinator.disconnectAll()
      handleDisconnectedHost()
      disconnectingOrRecovering = false
      _state.value = if (appRegisteredFlow.value) TransportState.Ready else TransportState.Idle
      updateDiagnostics("Disconnected")
    }
  }

  override fun send(command: InputCommand) {
    if (closed) return
    when (command) {
      is InputCommand.MouseMotion -> {
        motionAccumulator.setButtons(command.buttonsMask)
        motionAccumulator.addMotion(
          dx = command.dx.toFloat(),
          dy = command.dy.toFloat(),
          wheelV = command.wheelV.toFloat(),
          wheelH = command.wheelH.toFloat(),
        )
        motionWakeSignal.trySend(Unit)
      }
      is InputCommand.KeyboardState -> {
        val payload = HidReportEncoder.encodeKeyboard(command.modifiersMask, command.activeKeycodes)
        submitHidReport(HidReportDescriptor.REPORT_ID_KEYBOARD, payload)
      }
      is InputCommand.ConsumerKey -> {
        val payload = HidReportEncoder.encodeConsumer(command.usageId)
        submitHidReport(HidReportDescriptor.REPORT_ID_CONSUMER, payload)
      }
      InputCommand.ReleaseAll -> releaseAllInputs()
    }
  }

  /** High-frequency trackpad/scroll injection preserving sub-pixel remainders. */
  fun submitSmoothMotion(
    buttonsMask: Int,
    dx: Float,
    dy: Float,
    wheelV: Float = 0f,
    wheelH: Float = 0f,
  ) {
    if (closed || activeHost == null) return
    motionAccumulator.setButtons(buttonsMask)
    motionAccumulator.addMotion(dx = dx, dy = dy, wheelV = wheelV, wheelH = wheelH)
    motionWakeSignal.trySend(Unit)
  }

  override fun releaseAllInputs() {
    connectionEpoch.incrementAndGet()
    motionAccumulator.reset()
    val host = activeHost ?: return
    val hid = hidProfile ?: return
    val kbdZero = ByteArray(HidReportDescriptor.KEYBOARD_INPUT_REPORT_BYTES)
    val mouseZero =
      if (protocolMode == BluetoothHidDevice.PROTOCOL_BOOT_MODE.toInt()) {
        ByteArray(3)
      } else {
        ByteArray(HidReportDescriptor.MOUSE_INPUT_REPORT_BYTES)
      }
    val consumerZero = ByteArray(HidReportDescriptor.CONSUMER_INPUT_REPORT_BYTES)

    lastReports[HidReportDescriptor.REPORT_ID_KEYBOARD] = kbdZero
    lastReports[HidReportDescriptor.REPORT_ID_MOUSE] = mouseZero
    lastReports[HidReportDescriptor.REPORT_ID_CONSUMER] = consumerZero

    submitDirect(hid, host, HidReportDescriptor.REPORT_ID_KEYBOARD, kbdZero)
    submitDirect(hid, host, HidReportDescriptor.REPORT_ID_MOUSE, mouseZero)
    submitDirect(hid, host, HidReportDescriptor.REPORT_ID_CONSUMER, consumerZero)
  }

  private fun startMotionPump() {
    motionPumpJob?.cancel()
    motionPumpJob = scope.launch {
      while (isActive && !closed) {
        motionWakeSignal.receive()
        while (isActive && !closed) {
          val frame = motionAccumulator.drainFrame()
          if (frame != null && activeHost != null) {
            val payload =
              if (protocolMode == BluetoothHidDevice.PROTOCOL_BOOT_MODE.toInt()) {
                HidReportEncoder.encodeBootMouse(frame.buttonsMask, frame.dx, frame.dy)
              } else {
                HidReportEncoder.encodeMouse(
                  buttonsMask = frame.buttonsMask,
                  dx = frame.dx,
                  dy = frame.dy,
                  wheelV = frame.wheelV,
                  wheelH = frame.wheelH,
                )
              }
            submitHidReport(HidReportDescriptor.REPORT_ID_MOUSE, payload)
          }
          if (!motionAccumulator.hasRemainingMotion()) break
          delay(MOTION_FLUSH_INTERVAL_MS)
        }
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun submitHidReport(reportId: Int, payload: ByteArray) {
    val host = activeHost ?: return
    val hid = hidProfile ?: return
    if (closed || !BluetoothPermissionHelper.hasConnectPermission(appContext)) return
    lastReports[reportId] = payload
    val epoch = connectionEpoch.get()
    runCatching {
      reportExecutor.submit {
        if (closed || epoch != connectionEpoch.get() || activeHost?.address != host.address) {
          return@submit
        }
        runCatching {
          val ok = hid.sendReport(host, reportId, payload)
          if (!ok) {
            Log.w(TAG, "sendReport returned false for id=$reportId len=${payload.size}")
          }
        }.onFailure { Log.w(TAG, "sendReport failed for id=$reportId", it) }
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun submitDirect(
    hid: BluetoothHidDevice,
    host: BluetoothDevice,
    reportId: Int,
    payload: ByteArray,
  ) {
    if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) return
    runCatching {
      reportExecutor.submit {
        runCatching { hid.sendReport(host, reportId, payload) }
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun adoptConnectedDevice(device: BluetoothDevice) {
    activeHost = device
    requestedHostAddress = device.address
    manualRequestPending = false
    motionAccumulator.reset()
    val hostName = safeDeviceName(device)
    _state.value = TransportState.Connected(hostName, device.address)
    updateDiagnostics("Connected to $hostName")
    onHostConnectedSuccess(device.address)
    if (disconnectAudioProfilesEnabledProvider()) {
      sweepDesktopAudioProfiles(device)
    }
  }

  private fun handleDisconnectedHost() {
    connectionEpoch.incrementAndGet()
    motionAccumulator.reset()
    activeHost = null
    _hostLedState.value = HostLedState()
  }

  /**
   * Optional mitigation for Linux/macOS hosts that automatically initiate A2DP/HFP links
   * right after pairing/connecting HID, preventing PC audio from routing into the phone.
   */
  @SuppressLint("MissingPermission")
  private fun sweepDesktopAudioProfiles(device: BluetoothDevice) {
    val adapter = registry.adapter ?: return
    scope.launch {
      val delays = listOf(500L, 1500L, 1500L)
      for (waitMs in delays) {
        delay(waitMs)
        if (closed || activeHost?.address != device.address) return@launch
        disconnectProfile(adapter, BluetoothProfile.A2DP, device)
        disconnectProfile(adapter, BluetoothProfile.HEADSET, device)
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun disconnectProfile(
    adapter: BluetoothAdapter,
    profile: Int,
    device: BluetoothDevice,
  ) {
    runCatching {
      adapter.getProfileProxy(
        appContext,
        object : BluetoothProfile.ServiceListener {
          override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
            try {
              val disconnectMethod =
                proxy.javaClass.getMethod("disconnect", BluetoothDevice::class.java)
              disconnectMethod.invoke(proxy, device)
            } catch (_: Throwable) {
              // Ignored when profile is not connected or reflection unavailable on newer OS builds.
            } finally {
              runCatching { adapter.closeProfileProxy(profile, proxy) }
            }
          }

          override fun onServiceDisconnected(p: Int) {}
        },
        profile,
      )
    }
  }

  @SuppressLint("MissingPermission")
  private fun safeDeviceName(device: BluetoothDevice): String {
    if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) return device.address
    return runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: device.address
  }

  private fun updateDiagnostics(message: String) {
    _diagnostics.value = HidDiagnostics(
      bluetoothEnabled = registry.adapter?.isEnabled == true,
      proxyBound = hidProfile != null,
      appRegistered = appRegisteredFlow.value,
      activeHostAddress = activeHost?.address,
      protocolMode = protocolMode,
      descriptorRefreshNeeded = descriptorRefreshNeededProvider(),
      statusMessage = message,
    )
  }

  @SuppressLint("MissingPermission")
  fun close() {
    if (closed) return
    closed = true
    connectJob?.cancel()
    motionPumpJob?.cancel()
    motionWakeSignal.close()
    releaseAllInputs()
    val hid = hidProfile
    if (hid != null) {
      if (BluetoothPermissionHelper.hasConnectPermission(appContext)) {
        runCatching {
          if (appRegisteredFlow.value) hid.unregisterApp()
        }
      }
      runCatching { registry.adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid) }
    }
    hidProfile = null
    activeHost = null
    appRegisteredFlow.value = false
    scope.cancel()
    reportExecutor.shutdownNow()
    callbackExecutor.shutdownNow()
  }
}
