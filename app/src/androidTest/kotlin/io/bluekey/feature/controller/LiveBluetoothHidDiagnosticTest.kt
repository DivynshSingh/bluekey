package io.bluekey.feature.controller

import android.bluetooth.BluetoothDevice
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.bluekey.BluekeyApplication
import io.bluekey.MainActivity
import io.bluekey.core.permissions.BluetoothPermissionHelper
import io.bluekey.core.protocol.HidKeycodes
import io.bluekey.core.protocol.InputCommand
import io.bluekey.core.protocol.MouseButtons
import io.bluekey.core.transport.TransportState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Live hardware diagnostic test that automates Bluetooth HID registration, connects to a
 * bonded PC host (`-e hostAddress XX:XX:XX:XX:XX:XX`), and emits trackpad motion/scroll packets
 * while logging full state transitions for side-by-side laptop monitoring.
 *
 * Skips automatically when `hostAddress` instrumentation argument is omitted so offline CI runs stay green.
 */
class LiveBluetoothHidDiagnosticTest {

  @Test
  fun connectAndStreamTrackpadSignals(): Unit = runBlocking {
    val args = InstrumentationRegistry.getArguments()
    val hostAddress = args.getString("hostAddress")?.trim()
    assumeFalse("Pass -e hostAddress <MAC> to run live Bluetooth diagnostic", hostAddress.isNullOrBlank())

    val sendClicks = args.getString("sendClicks")?.equals("true", ignoreCase = true) == true
    val sendKeys = args.getString("sendKeys")?.equals("true", ignoreCase = true) == true
    val sendPinch = args.getString("sendPinch")?.equals("true", ignoreCase = true) == true
    val holdAfterMs = args.getString("holdAfterMs")?.toLongOrNull() ?: 3_000L

    val app = ApplicationProvider.getApplicationContext<BluekeyApplication>()
    assumeTrue("Bluetooth runtime permissions must be granted", BluetoothPermissionHelper.hasBluetoothPermissions(app))
    assumeTrue("Bluetooth adapter must be ON", app.deviceRegistry.adapter?.isEnabled == true)

    val targetAddress = hostAddress!!
    val targetDevice = app.deviceRegistry.resolveDevice(targetAddress)
    assertTrue("Target device $targetAddress must be resolvable", targetDevice != null)
    Log.i(
      TAG,
      "Starting live diagnostic for host=$targetAddress bondState=${targetDevice?.bondState} " +
        "(BOND_BONDED=${BluetoothDevice.BOND_BONDED})",
    )

    val coordinator = app.sessionCoordinator
    val scenario = ActivityScenario.launch(MainActivity::class.java)
    try {
      coordinator.onAppVisibilityChanged(true)
      val ready = withTimeoutOrNull(10_000L) {
        coordinator.transport.state.first {
          it is TransportState.Ready || it is TransportState.Connected ||
            it is TransportState.ProfileUnavailable || it is TransportState.Error
        }
      }
      Log.i(TAG, "HID registration settled state=$ready diag=${coordinator.transport.diagnostics.value}")
      assertTrue(
        "HID transport failed to become Ready: $ready (${coordinator.transport.diagnostics.value})",
        ready is TransportState.Ready || ready is TransportState.Connected,
      )

      if (coordinator.transport.state.value !is TransportState.Connected) {
        Log.i(TAG, "Initiating connectToHost($targetAddress)...")
        coordinator.connectToHost(targetAddress)
      }

      val connectedState = withTimeoutOrNull(15_000L) {
        coordinator.transport.state.first { it is TransportState.Connected }
      }
      Log.i(
        TAG,
        "Post-connect state=${coordinator.transport.state.value} diag=${coordinator.transport.diagnostics.value}",
      )
      assertTrue(
        "Failed to reach Connected state for $targetAddress; current=${coordinator.transport.state.value} " +
          "diag=${coordinator.transport.diagnostics.value}",
        connectedState is TransportState.Connected,
      )

      // Observe idle stability before injecting signals
      delay(1_500L)
      assertTrue(
        "Connection dropped during idle hold: ${coordinator.transport.state.value}",
        coordinator.transport.state.value is TransportState.Connected,
      )

      // Sweep cursor in a 200x200px square (4 segments x 25 ticks @ 16ms)
      Log.i(TAG, "Sending trackpad square cursor sweep...")
      val stepsPerEdge = 25
      val deltaPx = 8f
      val edges = listOf(
        deltaPx to 0f,
        0f to deltaPx,
        -deltaPx to 0f,
        0f to -deltaPx,
      )
      for ((dx, dy) in edges) {
        repeat(stepsPerEdge) {
          coordinator.transport.submitSmoothMotion(
            buttonsMask = MouseButtons.NONE,
            dx = dx,
            dy = dy,
          )
          delay(16L)
        }
      }

      // Send gentle 2-finger scroll pulse (down then up)
      Log.i(TAG, "Sending scroll wheel pulses...")
      repeat(4) {
        coordinator.transport.submitSmoothMotion(buttonsMask = MouseButtons.NONE, dx = 0f, dy = 0f, wheelV = -1f)
        delay(40L)
      }
      repeat(4) {
        coordinator.transport.submitSmoothMotion(buttonsMask = MouseButtons.NONE, dx = 0f, dy = 0f, wheelV = 1f)
        delay(40L)
      }

      if (sendClicks) {
        Log.i(TAG, "Sending left click pulse...")
        coordinator.transport.submitSmoothMotion(buttonsMask = MouseButtons.LEFT, dx = 0f, dy = 0f)
        delay(40L)
        coordinator.transport.submitSmoothMotion(buttonsMask = MouseButtons.NONE, dx = 0f, dy = 0f)
      }

      if (sendKeys) {
        Log.i(TAG, "Sending keyboard key taps (b, k)...")
        for (keycode in listOf(HidKeycodes.KEY_B, HidKeycodes.KEY_K)) {
          coordinator.transport.send(
            InputCommand.KeyboardState(HidKeycodes.MOD_NONE, byteArrayOf(keycode.toByte())),
          )
          delay(40L)
          coordinator.transport.send(
            InputCommand.KeyboardState(HidKeycodes.MOD_NONE, byteArrayOf()),
          )
          delay(60L)
        }
      }

      if (sendPinch) {
        Log.i(TAG, "Sending pinch-out/in (Ctrl + Wheel +/-)...")
        coordinator.transport.send(InputCommand.KeyboardState(HidKeycodes.MOD_LEFT_CTRL, byteArrayOf()))
        delay(30L)
        coordinator.transport.submitSmoothMotion(buttonsMask = MouseButtons.NONE, dx = 0f, dy = 0f, wheelV = 2f)
        delay(80L)
        coordinator.transport.submitSmoothMotion(buttonsMask = MouseButtons.NONE, dx = 0f, dy = 0f, wheelV = -2f)
        delay(80L)
        coordinator.transport.send(InputCommand.KeyboardState(HidKeycodes.MOD_NONE, byteArrayOf()))
      }

      Log.i(TAG, "Holding connected for ${holdAfterMs}ms to monitor radio stability...")
      delay(holdAfterMs)
      assertTrue(
        "Connection dropped after trackpad signals: ${coordinator.transport.state.value}",
        coordinator.transport.state.value is TransportState.Connected,
      )
      Log.i(TAG, "Live diagnostic complete! Final state=${coordinator.transport.state.value}")
    } finally {
      coordinator.releaseAllInputs()
      scenario.close()
    }
    Unit
  }

  private companion object {
    const val TAG = "BluekeyLiveTest"
  }
}
