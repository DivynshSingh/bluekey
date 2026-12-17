package io.bluekey.core.transport

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HidCoordinatorsTest {

  @Test
  fun registrationCoordinator_recoversFromTransientRejection() = runTest {
    val regState = MutableStateFlow(false)
    var attempts = 0
    val facade = object : HidRegistrationFacade {
      override val registrationState = regState
      override suspend fun unregisterApp(): Boolean {
        regState.value = false
        return true
      }
      override suspend fun registerApp(): Boolean {
        attempts++
        return if (attempts < 2) {
          false
        } else {
          regState.value = true
          true
        }
      }
    }
    val coordinator = HidRegistrationCoordinator(
      facade = facade,
      maxAttempts = 3,
      initialSettleMillis = 0L,
      baseRetryDelayMillis = 0L,
      sleep = {},
    )

    val result = coordinator.register(forceReset = true)
    assertEquals(RegistrationResult.REGISTERED, result)
    assertEquals(2, attempts)
  }

  @Test
  fun connectionCoordinator_disconnectsBusyHostAndPollsMissingCallback() = runTest {
    val states = mutableMapOf(
      "AA:BB" to HostLinkState.CONNECTED,
      "CC:DD" to HostLinkState.DISCONNECTED,
    )
    var connectChecks = 0
    val facade = object : HidConnectionFacade {
      override fun state(address: String): HostLinkState {
        if (address == "CC:DD" && connectChecks > 0) {
          // Simulate firmware updating proxy state without firing onConnectionStateChanged
          return HostLinkState.CONNECTED
        }
        return states[address] ?: HostLinkState.DISCONNECTED
      }

      override fun busyAddresses(): List<String> =
        states.filterValues { it != HostLinkState.DISCONNECTED }.keys.toList()

      override fun connect(address: String): Boolean {
        states[address] = HostLinkState.CONNECTING
        connectChecks++
        return true
      }

      override fun disconnect(address: String): Boolean {
        states[address] = HostLinkState.DISCONNECTED
        return true
      }
    }

    val coordinator = HidConnectionCoordinator(
      facade = facade,
      connectionTimeoutMillis = 500L,
      disconnectTimeoutMillis = 200L,
      pollIntervalMillis = 1L,
      sleep = {},
    )

    val result = coordinator.connect("CC:DD")
    assertEquals(ConnectionResult.CONNECTED, result)
    assertEquals(HostLinkState.DISCONNECTED, states["AA:BB"])
  }

  @Test
  fun canAdoptIncomingHost_respectsManualLockAndRecovery() {
    assertTrue(
      canAdoptIncomingHost(
        incomingAddress = "AA:BB",
        requestedAddress = null,
        manualRequestPending = false,
        disconnectingOrRecovering = false,
      ),
    )
    assertFalse(
      canAdoptIncomingHost(
        incomingAddress = "AA:BB",
        requestedAddress = "CC:DD",
        manualRequestPending = true,
        disconnectingOrRecovering = false,
      ),
    )
    assertFalse(
      canAdoptIncomingHost(
        incomingAddress = "AA:BB",
        requestedAddress = "AA:BB",
        manualRequestPending = false,
        disconnectingOrRecovering = true,
      ),
    )
  }
}
