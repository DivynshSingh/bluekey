package io.bluekey.core.protocol

/** Bitmask flags for standard 3-button HID Mouse reports. */
object MouseButtons {
  const val NONE = 0
  const val LEFT = 1 shl 0
  const val RIGHT = 1 shl 1
  const val MIDDLE = 1 shl 2
}

/**
 * Transport-agnostic input events emitted by the trackpad and keyboard controllers.
 * Both Phase 1 HID transport and future Phase 2 socket transports consume these commands.
 */
sealed interface InputCommand {
  data class MouseMotion(
    val buttonsMask: Int,
    val dx: Int,
    val dy: Int,
    val wheelV: Int = 0,
    val wheelH: Int = 0,
  ) : InputCommand

  data class KeyboardState(
    val modifiersMask: Int,
    val activeKeycodes: ByteArray,
  ) : InputCommand {
    override fun equals(other: Any?): Boolean {
      if (this === other) return true
      if (other !is KeyboardState) return false
      return modifiersMask == other.modifiersMask && activeKeycodes.contentEquals(other.activeKeycodes)
    }

    override fun hashCode(): Int = 31 * modifiersMask + activeKeycodes.contentHashCode()
  }

  data class ConsumerKey(val usageId: Int) : InputCommand

  data object ReleaseAll : InputCommand
}

/** Decoded host keyboard LED state received from HID Output Report ID 1. */
data class HostLedState(
  val numLock: Boolean = false,
  val capsLock: Boolean = false,
  val scrollLock: Boolean = false,
)
