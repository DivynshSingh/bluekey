package io.bluekey.feature.controller

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.bluekey.BluekeyApplication
import io.bluekey.core.protocol.HidKeycodes
import io.bluekey.core.protocol.HostLedState
import io.bluekey.core.protocol.InputCommand
import io.bluekey.core.transport.HidDiagnostics
import io.bluekey.core.transport.InputOutputSink
import io.bluekey.core.transport.TransportState
import io.bluekey.data.BluekeySettings
import io.bluekey.data.ErgonomicScrollRegion
import io.bluekey.data.SettingsStore
import io.bluekey.feature.devices.DevicesViewModel
import io.bluekey.feature.settings.SettingsScreen
import io.bluekey.ui.theme.BluekeyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    composeTestRule.onNodeWithText("PC").assertDoesNotExist()
    composeTestRule.onNodeWithText("Settings").assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription("Settings").assertIsDisplayed()
    composeTestRule.onNodeWithText("SPACE").assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("Left").assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("Down").assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("Up").assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("Right").assertIsDisplayed()
    composeTestRule.onNodeWithText("Hide Keys v").performClick()

    composeTestRule.onNodeWithText("Show Keys ^").assertIsDisplayed()
    composeTestRule.onNodeWithText("SPACE").assertDoesNotExist()

    composeTestRule.onNodeWithText("Show Keys ^").performClick()
    composeTestRule.onNodeWithText("SPACE").assertIsDisplayed()
  }

  @Test
  fun keyboardResizeHandle_shrinksAndExpandsClampedWithinBounds() {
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

    val initialHeight = settingsStore.settings.value.keyboardHeightDp
    composeTestRule.onNodeWithTag("keyboard_resize_handle").performTouchInput {
      down(center)
      moveBy(Offset(0f, 900f))
      up()
    }
    val shrunkHeight = settingsStore.settings.value.keyboardHeightDp
    assertTrue("Dragging upper edge down must shrink height ($shrunkHeight < $initialHeight)", shrunkHeight < initialHeight)
    assertTrue("Shrinking must stop at minimum bound ($shrunkHeight >= 164f)", shrunkHeight >= 164f)

    composeTestRule.onNodeWithTag("keyboard_resize_handle").performTouchInput {
      down(center)
      moveBy(Offset(0f, -900f))
      up()
    }
    val expandedHeight = settingsStore.settings.value.keyboardHeightDp
    assertTrue("Dragging upper edge up must expand height ($expandedHeight > $shrunkHeight)", expandedHeight > shrunkHeight)
  }

  @Test
  fun spacebarHoldAndMoveLeftRight_emitsArrowKeycodesWithoutTypingSpace() {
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

    composeTestRule.onNodeWithText("SPACE").performTouchInput {
      swipeRight(startX = centerX - 100f, endX = centerX + 100f, durationMillis = 150)
    }
    composeTestRule.onNodeWithText("SPACE").performTouchInput {
      swipeLeft(startX = centerX + 100f, endX = centerX - 100f, durationMillis = 150)
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      val emitted = sink.sent
        .filterIsInstance<InputCommand.KeyboardState>()
        .flatMap { state -> state.activeKeycodes.map { it.toInt() and 0xFF } }
      HidKeycodes.KEY_RIGHT_ARROW in emitted && HidKeycodes.KEY_LEFT_ARROW in emitted
    }

    val keycodes = sink.sent
      .filterIsInstance<InputCommand.KeyboardState>()
      .flatMap { state -> state.activeKeycodes.map { it.toInt() and 0xFF } }
    assertTrue("Slide right should emit Right Arrow", HidKeycodes.KEY_RIGHT_ARROW in keycodes)
    assertTrue("Slide left should emit Left Arrow", HidKeycodes.KEY_LEFT_ARROW in keycodes)
    assertTrue("Spacebar scrub should not emit Space", HidKeycodes.KEY_SPACE !in keycodes)
  }

  @Test
  fun landscapeContainer_keepsBottomKeysInsideScreen() {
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

    var containerBottom = 0f
    var enterBottom = 0f

    composeTestRule.setContent {
      BluekeyTheme {
        Box(
          modifier = Modifier
            .size(width = 680.dp, height = 340.dp)
            .onGloballyPositioned { containerBottom = it.boundsInRoot().bottom },
        ) {
          ControllerScreen(
            viewModel = vm,
            devicesViewModel = devicesVm,
            onOpenSettings = {},
          )
        }
      }
    }

    composeTestRule.onNodeWithTag("landscape_trackpad_container").assertIsDisplayed()
    composeTestRule.onNodeWithTag("landscape_host_pill").assertIsDisplayed()
    composeTestRule.onNodeWithTag("landscape_mouse_cluster").assertIsDisplayed()
    composeTestRule.onNodeWithText("Test-PC").assertIsDisplayed()
    composeTestRule.onNodeWithText("PC").assertDoesNotExist()
    composeTestRule.onNodeWithText("Settings").assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription("Settings").assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("Hide Keys").assertIsDisplayed()
    composeTestRule.onNodeWithText("L").assertIsDisplayed()
    composeTestRule.onNodeWithText("R").assertIsDisplayed()
    composeTestRule.onNodeWithText("Mid").assertIsDisplayed()

    val hostNode = composeTestRule.onNodeWithTag("landscape_host_pill").fetchSemanticsNode()
    val mouseNode = composeTestRule.onNodeWithTag("landscape_mouse_cluster").fetchSemanticsNode()
    val enterNode = composeTestRule.onNodeWithText("Enter").fetchSemanticsNode()
    enterBottom = enterNode.boundsInRoot.bottom
    assertTrue(
      "Landscape mouse cluster (${mouseNode.boundsInRoot.left}) must sit right of host name (${hostNode.boundsInRoot.right})",
      hostNode.boundsInRoot.right < mouseNode.boundsInRoot.left,
    )
    assertTrue(
      "Landscape bottom keys ($enterBottom) must stay inside container ($containerBottom)",
      enterBottom <= containerBottom + 1f,
    )
  }

  @Test
  fun settingsErgonomicScroll_asksToChooseRegionWhenEnabled() {
    val settingsStore = FakeSettingsStore()

    composeTestRule.setContent {
      BluekeyTheme {
        SettingsScreen(
          settingsStore = settingsStore,
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Ergonomic Scroll").assertIsDisplayed()
    composeTestRule.onNodeWithText("Choose Scroll Region").assertDoesNotExist()

    composeTestRule.onNodeWithText("Ergonomic Scroll").performClick()
    composeTestRule.onNodeWithText("Choose Scroll Region").assertIsDisplayed()
    composeTestRule.onNodeWithText("Left Edge").performClick()
    assertEquals(ErgonomicScrollRegion.LEFT_EDGE, settingsStore.settings.value.ergonomicScrollRegion)
  }
}
