package io.bluekey.feature.controller

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.bluekey.core.protocol.ConsumerUsage
import io.bluekey.core.protocol.HostLedState
import io.bluekey.core.protocol.InputCommand
import io.bluekey.core.transport.HidDiagnostics
import io.bluekey.core.transport.HidDeviceTransport
import io.bluekey.core.transport.InputOutputSink
import io.bluekey.core.transport.TransportState
import io.bluekey.data.BluekeySettings
import io.bluekey.data.SettingsStore
import io.bluekey.service.SessionCoordinator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.hypot

class ControllerViewModel(
  private val sink: InputOutputSink,
  private val settingsStore: SettingsStore,
  private val onSubmitSmoothMotion: (buttonsMask: Int, dx: Float, dy: Float, wheelV: Float, wheelH: Float) -> Unit,
  private val onAppVisibleChanged: (Boolean) -> Unit = {},
) : ViewModel() {

  val transportState: StateFlow<TransportState> = sink.state
  val hostLedState: StateFlow<HostLedState> = sink.hostLedState
  val diagnostics: StateFlow<HidDiagnostics> = sink.diagnostics
  val settings: StateFlow<BluekeySettings> = settingsStore.settings

  val keyboardController = KeyboardStateController { command ->
    sink.send(command)
  }

  val keyboardUiState: StateFlow<KeyboardUiState> = keyboardController.uiState

  private var flingJob: Job? = null
  private var tapClickJob: Job? = null
  private var pinchCtrlReleaseJob: Job? = null
  private var pinchStepBuffer = 0f

  val trackpadProcessor: TrackpadGestureProcessor = TrackpadGestureProcessor(
    listener = object : TrackpadOutputListener {
      override fun onMotion(buttonsMask: Int, dx: Float, dy: Float, wheelV: Float, wheelH: Float) {
        onSubmitSmoothMotion(buttonsMask, dx, dy, wheelV, wheelH)
      }

      override fun onButtonsChanged(buttonsMask: Int) {
        onSubmitSmoothMotion(buttonsMask, 0f, 0f, 0f, 0f)
      }

      override fun onTapClick(buttonMask: Int) {
        tapClickJob?.cancel()
        tapClickJob = viewModelScope.launch {
          val baseMask = trackpadProcessor.currentButtonsMask
          onSubmitSmoothMotion(baseMask or buttonMask, 0f, 0f, 0f, 0f)
          try {
            delay(28L)
          } finally {
            onSubmitSmoothMotion(trackpadProcessor.currentButtonsMask, 0f, 0f, 0f, 0f)
          }
        }
      }

      override fun onStartScrollFling(initialWheelVPerTick: Float, initialWheelHPerTick: Float) {
        flingJob?.cancel()
        flingJob = viewModelScope.launch {
          var v = initialWheelVPerTick
          var h = initialWheelHPerTick
          while (isActive && hypot(v.toDouble(), h.toDouble()) >= 0.03) {
            onSubmitSmoothMotion(trackpadProcessor.currentButtonsMask, 0f, 0f, v, h)
            v *= 0.88f
            h *= 0.88f
            delay(16L)
          }
        }
      }

      override fun onCancelScrollFling() {
        flingJob?.cancel()
      }

      override fun onPinchStart() {
        pinchCtrlReleaseJob?.cancel()
        keyboardController.setTransientCtrl(true)
      }

      override fun onPinchZoom(deltaSteps: Float) {
        pinchCtrlReleaseJob?.cancel()
        pinchStepBuffer += deltaSteps
        val wholeSteps = pinchStepBuffer.toInt()
        if (wholeSteps != 0) {
          pinchStepBuffer -= wholeSteps.toFloat()
          keyboardController.setTransientCtrl(true)
          onSubmitSmoothMotion(trackpadProcessor.currentButtonsMask, 0f, 0f, wholeSteps.toFloat(), 0f)
        }
      }

      override fun onPinchEnd() {
        pinchStepBuffer = 0f
        pinchCtrlReleaseJob?.cancel()
        pinchCtrlReleaseJob = viewModelScope.launch {
          // Allow the 18ms motion pump to flush the final Ctrl+Wheel packet before releasing Ctrl.
          delay(80L)
          keyboardController.setTransientCtrl(false)
        }
      }
    },
  )

  init {
    viewModelScope.launch {
      settings.collect { current ->
        trackpadProcessor.config = trackpadProcessor.config.copy(
          pointerSensitivity = current.pointerSensitivity,
          pointerAcceleration = current.pointerAcceleration,
          scrollSensitivity = current.scrollSensitivity,
          naturalScroll = current.naturalScroll,
          ergonomicScrollEnabled = current.ergonomicScrollEnabled,
          ergonomicScrollRegion = current.ergonomicScrollRegion,
        )
      }
    }

    viewModelScope.launch {
      transportState.collect { state ->
        if (state !is TransportState.Connected) {
          pinchCtrlReleaseJob?.cancel()
          pinchStepBuffer = 0f
          keyboardController.releaseAll()
          trackpadProcessor.reset()
        }
      }
    }
  }

  fun setKeyboardHeightDp(heightDp: Float) {
    settingsStore.update { it.copy(keyboardHeightDp = heightDp) }
  }

  fun toggleKeyboardExpanded() {
    val currentlyExpanded = settings.value.keyboardExpanded
    if (currentlyExpanded) {
      keyboardController.releaseAll()
    }
    settingsStore.update { it.copy(keyboardExpanded = !currentlyExpanded) }
  }

  fun setKeyboardExpanded(expanded: Boolean) {
    if (!expanded) {
      keyboardController.releaseAll()
    }
    settingsStore.update { it.copy(keyboardExpanded = expanded) }
  }

  fun onLifecycleVisibilityChanged(visible: Boolean) {
    if (!visible) {
      pinchCtrlReleaseJob?.cancel()
      pinchStepBuffer = 0f
      keyboardController.releaseAll()
      trackpadProcessor.reset()
    }
    onAppVisibleChanged(visible)
  }

  fun sendQuickMediaKey(usage: ConsumerUsage) {
    viewModelScope.launch {
      keyboardController.onConsumerPress(usage)
      delay(30L)
      keyboardController.onConsumerRelease()
    }
  }

  override fun onCleared() {
    flingJob?.cancel()
    tapClickJob?.cancel()
    keyboardController.releaseAll()
    trackpadProcessor.reset()
    super.onCleared()
  }

  companion object {
    fun factory(coordinator: SessionCoordinator): ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          val hidTransport: HidDeviceTransport = coordinator.transport
          return ControllerViewModel(
            sink = hidTransport,
            settingsStore = coordinator.settingsStore,
            onSubmitSmoothMotion = { buttons, dx, dy, wheelV, wheelH ->
              hidTransport.submitSmoothMotion(buttons, dx, dy, wheelV, wheelH)
            },
            onAppVisibleChanged = { visible ->
              coordinator.onAppVisibilityChanged(visible)
            },
          ) as T
        }
      }
  }
}
