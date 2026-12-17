package io.bluekey.feature.controller

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.bluekey.BluekeyApplication
import io.bluekey.core.protocol.HostLedState
import io.bluekey.core.protocol.InputCommand
import io.bluekey.core.transport.HidDiagnostics
import io.bluekey.core.transport.InputOutputSink
import io.bluekey.core.transport.TransportState
import io.bluekey.data.BluekeySettings
import io.bluekey.data.SettingsStore
import io.bluekey.feature.devices.DevicesViewModel
import io.bluekey.ui.theme.BluekeyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.Test

class ControllerScreenTest {

  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  private class FakeSink : InputOutputSink {
    override val state: StateFlow<TransportState> =
      MutableStateFlow(TransportState.Connected("Test-PC", "00:11:22:33:44:55"))
    override val hostLedState: StateFlow<HostLedState> = MutableStateFlow(HostLedState())
    override val diagnostics: StateFlow<HidDiagnostics> = MutableStateFlow(HidDiagnostics())
    val sent = mutableListOf<InputCommand>()

    override fun send(command: InputCommand) {
      sent += command
    }

    override fun releaseAllInputs() {
      sent += InputCommand.ReleaseAll
    }
  }

  private class FakeSettingsStore : SettingsStore {
    private val _settings = MutableStateFlow(BluekeySettings())
    override val settings: StateFlow<BluekeySettings> = _settings
    override val descriptorRefreshNeeded: Boolean = false

    override fun update(transform: (BluekeySettings) -> BluekeySettings) {
      _settings.value = transform(_settings.value)
    }

    override fun markDescriptorRevisionCurrent() {}
  }

  @Test
  fun collapsibleKeyboard_togglesTrackpadAndKeyboardLayers() {
    val sink = FakeSink()
    val settingsStore = FakeSettingsStore()
    val vm = ControllerViewModel(
      sink = sink,
      settingsStore = settingsStore,
      onSubmitSmoothMotion = { buttons, dx, dy, wv, wh ->
        sink.send(InputCommand.MouseMotion(buttons, dx.toInt(), dy.toInt(), wv.toInt(), wh.toInt()))
      },
    )
    val app = ApplicationProvider.getApplicationContext<BluekeyApplication>()
    val devicesVm = DevicesViewModel(app.sessionCoordinator)

    composeTestRule.setContent {
      BluekeyTheme {
        ControllerScreen(
          viewModel = vm,
          devicesViewModel = devicesVm,
          onOpenSettings = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Test-PC").assertIsDisplayed()
    composeTestRule.onNodeWithText("SPACE").assertIsDisplayed()
    composeTestRule.onNodeWithText("Hide Keys v").performClick()

    composeTestRule.onNodeWithText("Show Keys ^").assertIsDisplayed()
    composeTestRule.onNodeWithText("SPACE").assertDoesNotExist()

    composeTestRule.onNodeWithText("Show Keys ^").performClick()
    composeTestRule.onNodeWithText("SPACE").assertIsDisplayed()
  }
}
