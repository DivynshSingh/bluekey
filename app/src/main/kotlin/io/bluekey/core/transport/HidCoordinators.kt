package io.bluekey.core.transport

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min
import kotlin.random.Random

internal enum class HostLinkState {
  DISCONNECTED,
  CONNECTING,
  CONNECTED,
  DISCONNECTING,
}

internal enum class RegistrationResult {
  REGISTERED,
  REJECTED,
  TIMED_OUT,
  TEARDOWN_FAILED,
}

internal enum class ConnectionResult {
  CONNECTED,
  COMMAND_REJECTED,
  TIMED_OUT,
  DISCONNECT_TIMED_OUT,
  HOST_ALREADY_CONNECTED,
}

internal interface HidRegistrationFacade {
  val registrationState: StateFlow<Boolean>
  suspend fun unregisterApp(): Boolean
  suspend fun registerApp(): Boolean
}

internal interface HidConnectionFacade {
  fun state(address: String): HostLinkState
  fun busyAddresses(): List<String>
  fun connect(address: String): Boolean
  fun disconnect(address: String): Boolean
}

/**
 * Serializes SDP registration with stale-app teardown, settle pause, and bounded backoff retries.
 */
internal class HidRegistrationCoordinator(
  private val facade: HidRegistrationFacade,
  private val maxAttempts: Int = 3,
  private val initialSettleMillis: Long = 300L,
  private val baseRetryDelayMillis: Long = 450L,
  private val callbackTimeoutMillis: Long = 3_500L,
  private val sleep: suspend (Long) -> Unit = { delay(it) },
  private val jitter: () -> Double = { Random.nextDouble(-0.2, 0.2) },
) {
  suspend fun register(forceReset: Boolean = false): RegistrationResult {
    if (facade.registrationState.value && !forceReset) {
      return RegistrationResult.REGISTERED
    }
    if (!facade.unregisterApp()) {
      return RegistrationResult.TEARDOWN_FAILED
    }
    sleep(initialSettleMillis)

    var lastResult = RegistrationResult.REJECTED
    for (attempt in 1..maxAttempts) {
      if (!facade.registerApp()) {
        lastResult = RegistrationResult.REJECTED
      } else {
        val registered = withTimeoutOrNull(callbackTimeoutMillis) {
          facade.registrationState.first { it }
        }
        if (registered == true) {
          return RegistrationResult.REGISTERED
        }
        lastResult = RegistrationResult.TIMED_OUT
      }
      if (attempt < maxAttempts) {
        if (!facade.unregisterApp()) return RegistrationResult.TEARDOWN_FAILED
        val factor = 1 shl min(attempt - 1, 3)
        val rawDelay = baseRetryDelayMillis * factor
        val jittered = (rawDelay * (1.0 + jitter())).toLong().coerceAtLeast(100L)
        sleep(jittered)
      }
    }
    return lastResult
  }
}

/**
 * Serializes host connect/disconnect transitions and reconciles `getConnectionState` polling
 * alongside `onConnectionStateChanged` callbacks (handles OEM stacks that omit callbacks).
 */
internal class HidConnectionCoordinator(
  private val facade: HidConnectionFacade,
  private val connectionTimeoutMillis: Long = 10_000L,
  private val disconnectTimeoutMillis: Long = 3_000L,
  private val retryDelayMillis: Long = 600L,
  private val maxAttempts: Int = 2,
  private val pollIntervalMillis: Long = 50L,
  private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
  private data class Event(val revision: Long, val state: HostLinkState)

  private val events = MutableStateFlow<Map<String, Event>>(emptyMap())
  private val eventLock = Any()
  private val transactionMutex = Mutex()
  private var revision = 0L

  fun onStateChanged(address: String, state: HostLinkState) {
    synchronized(eventLock) {
      events.value = events.value + (address to Event(++revision, state))
    }
  }

  private suspend fun awaitState(
    address: String,
    afterRevision: Long,
    timeoutMillis: Long,
    targets: Set<HostLinkState>,
  ): HostLinkState? =
    withTimeoutOrNull(timeoutMillis) {
      while (true) {
        val event = events.value[address]
        if (event != null && event.revision > afterRevision && event.state in targets) {
          return@withTimeoutOrNull event.state
        }
        val actual = facade.state(address)
        if (actual == HostLinkState.CONNECTED && actual in targets) {
          return@withTimeoutOrNull actual
        }
        if (targets == setOf(HostLinkState.DISCONNECTED) && actual == HostLinkState.DISCONNECTED) {
          return@withTimeoutOrNull actual
        }
        sleep(pollIntervalMillis)
      }
      @Suppress("UNREACHABLE_CODE")
      null
    }

  suspend fun disconnectAll(): Boolean = transactionMutex.withLock { disconnectAllLocked() }

  private suspend fun disconnectAllLocked(exceptAddress: String? = null): Boolean {
    for (address in facade.busyAddresses().filter { it != exceptAddress }) {
      val before = events.value[address]?.revision ?: 0L
      if (facade.state(address) == HostLinkState.DISCONNECTED) continue
      if (facade.state(address) != HostLinkState.DISCONNECTING && !facade.disconnect(address)) {
        if (facade.state(address) != HostLinkState.DISCONNECTED) return false
      }
      if (facade.state(address) != HostLinkState.DISCONNECTED) {
        awaitState(address, before, disconnectTimeoutMillis, setOf(HostLinkState.DISCONNECTED))
      }
      if (facade.state(address) != HostLinkState.DISCONNECTED) return false
    }
    return facade.busyAddresses().none { it != exceptAddress }
  }

  suspend fun connect(
    address: String,
    allowHostSwitch: Boolean = true,
  ): ConnectionResult =
    transactionMutex.withLock {
      if (facade.state(address) == HostLinkState.CONNECTED) {
        return@withLock ConnectionResult.CONNECTED
      }

      val others = facade.busyAddresses().filter { it != address }
      if (others.isNotEmpty()) {
        if (!allowHostSwitch) return@withLock ConnectionResult.HOST_ALREADY_CONNECTED
        if (!disconnectAllLocked(exceptAddress = address)) {
          return@withLock ConnectionResult.DISCONNECT_TIMED_OUT
        }
      }

      var result = ConnectionResult.COMMAND_REJECTED
      for (attempt in 1..maxAttempts) {
        if (facade.state(address) == HostLinkState.CONNECTED) {
          return@withLock ConnectionResult.CONNECTED
        }
        val before = events.value[address]?.revision ?: 0L
        val accepted =
          when (facade.state(address)) {
            HostLinkState.CONNECTED -> return@withLock ConnectionResult.CONNECTED
            HostLinkState.CONNECTING -> true
            else -> facade.connect(address)
          }
        if (facade.state(address) == HostLinkState.CONNECTED) {
          return@withLock ConnectionResult.CONNECTED
        }
        if (accepted) {
          val settled = awaitState(
            address = address,
            afterRevision = before,
            timeoutMillis = connectionTimeoutMillis,
            targets = setOf(HostLinkState.CONNECTED, HostLinkState.DISCONNECTED),
          )
          if (settled == HostLinkState.CONNECTED || facade.state(address) == HostLinkState.CONNECTED) {
            return@withLock ConnectionResult.CONNECTED
          }
          result = ConnectionResult.TIMED_OUT
        } else {
          result = ConnectionResult.COMMAND_REJECTED
        }
        if (attempt < maxAttempts) {
          sleep(retryDelayMillis * attempt)
        }
      }
      result
    }
}

/**
 * Only adopt an incoming host connection if we are not mid-disconnect or locked to another host.
 */
internal fun canAdoptIncomingHost(
  incomingAddress: String,
  requestedAddress: String?,
  manualRequestPending: Boolean,
  disconnectingOrRecovering: Boolean,
): Boolean =
  !disconnectingOrRecovering &&
    (!manualRequestPending || requestedAddress == null || requestedAddress == incomingAddress)
