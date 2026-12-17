package io.bluekey.core.transport

import io.bluekey.core.protocol.HidReportEncoder
import io.bluekey.core.protocol.InputCommand
import kotlin.math.roundToInt

/**
 * Coalesces high-frequency relative pointer and scroll deltas into bounded HID steps
 * without losing sub-pixel remainders or dropping discrete button presses.
 *
 * Also tracks `lastReportZero` so idle periods do not spam Bluetooth HCI.
 */
class ConflatedMotionAccumulator {
  private val lock = Any()
  private var pendingDx = 0f
  private var pendingDy = 0f
  private var pendingWheelV = 0f
  private var pendingWheelH = 0f
  private var buttonsMask = 0
  private var dirtyButtons = false
  private var lastReportWasZero = true

  fun addMotion(dx: Float, dy: Float, wheelV: Float = 0f, wheelH: Float = 0f) {
    synchronized(lock) {
      pendingDx += dx
      pendingDy += dy
      pendingWheelV += wheelV
      pendingWheelH += wheelH
    }
  }

  fun setButtons(mask: Int) {
    synchronized(lock) {
      if (buttonsMask != mask) {
        buttonsMask = mask
        dirtyButtons = true
      }
    }
  }

  /**
   * Extracts one clamped HID mouse frame `[-127, 127]` while retaining fractional and overflow
   * remainders for the next tick. Returns `null` when nothing changed and idle zero was already sent.
   */
  fun drainFrame(): InputCommand.MouseMotion? =
    synchronized(lock) {
      val stepDx = pendingDx.roundToInt().coerceIn(HidReportEncoder.MIN_DELTA, HidReportEncoder.MAX_DELTA)
      val stepDy = pendingDy.roundToInt().coerceIn(HidReportEncoder.MIN_DELTA, HidReportEncoder.MAX_DELTA)
      val stepWheelV =
        pendingWheelV.roundToInt().coerceIn(HidReportEncoder.MIN_DELTA, HidReportEncoder.MAX_DELTA)
      val stepWheelH =
        pendingWheelH.roundToInt().coerceIn(HidReportEncoder.MIN_DELTA, HidReportEncoder.MAX_DELTA)

      pendingDx -= stepDx
      pendingDy -= stepDy
      pendingWheelV -= stepWheelV
      pendingWheelH -= stepWheelH

      val hasMotion = stepDx != 0 || stepDy != 0 || stepWheelV != 0 || stepWheelH != 0
      val currentButtons = buttonsMask
      val isZero = !hasMotion && currentButtons == 0

      if (!dirtyButtons && !hasMotion) {
        return null
      }
      if (isZero && lastReportWasZero && !dirtyButtons) {
        return null
      }

      dirtyButtons = false
      lastReportWasZero = isZero
      InputCommand.MouseMotion(
        buttonsMask = currentButtons,
        dx = stepDx,
        dy = stepDy,
        wheelV = stepWheelV,
        wheelH = stepWheelH,
      )
    }

  fun hasRemainingMotion(): Boolean =
    synchronized(lock) {
      pendingDx.roundToInt() != 0 ||
        pendingDy.roundToInt() != 0 ||
        pendingWheelV.roundToInt() != 0 ||
        pendingWheelH.roundToInt() != 0 ||
        dirtyButtons
    }

  fun reset() {
    synchronized(lock) {
      pendingDx = 0f
      pendingDy = 0f
      pendingWheelV = 0f
      pendingWheelH = 0f
      buttonsMask = 0
      dirtyButtons = false
      lastReportWasZero = true
    }
  }
}
