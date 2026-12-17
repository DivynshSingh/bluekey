package io.bluekey.feature.controller

import io.bluekey.core.protocol.MouseButtons
import kotlin.math.hypot
import kotlin.math.min

data class TrackpadPointer(
  val id: Long,
  val x: Float,
  val y: Float,
)

data class TrackpadConfig(
  val pointerSensitivity: Float = 1.35f,
  val pointerAcceleration: Float = 0.65f,
  val scrollSensitivity: Float = 1.0f,
  val naturalScroll: Boolean = true,
  val tapSlopPx: Float = 18f,
  val tapTimeoutMs: Long = 220L,
  val doubleTapWindowMs: Long = 260L,
  val scrollPixelsPerStep: Float = 26f,
  val minFlingScrollPerStep: Float = 0.08f,
)

interface TrackpadOutputListener {
  fun onMotion(buttonsMask: Int, dx: Float, dy: Float, wheelV: Float, wheelH: Float)
  fun onButtonsChanged(buttonsMask: Int)
  fun onTapClick(buttonMask: Int)
  fun onStartScrollFling(initialWheelVPerTick: Float, initialWheelHPerTick: Float)
  fun onCancelScrollFling()
}

/**
 * Pure Kotlin trackpad gesture recognizer and kinematics engine.
 *
 * Handles zero-slop 1-finger relative movement with velocity acceleration, multi-touch pointer-count
 * centroid jump prevention, 1-finger tap (left click), double-tap-and-hold (drag lock),
 * 2-finger tap (right click), 2-finger scroll + horizontal AC Pan + fling velocity estimation,
 * 3-finger tap (middle click), and physical click-bar button combination.
 */
class TrackpadGestureProcessor(
  private val listener: TrackpadOutputListener,
  var config: TrackpadConfig = TrackpadConfig(),
) {
  private var activePointerIds: Set<Long> = emptySet()
  private var lastFocusX = 0f
  private var lastFocusY = 0f
  private var lastTimestampMs = 0L

  private var gestureDownFocusX = 0f
  private var gestureDownFocusY = 0f
  private var gestureDownTimeMs = 0L
  private var maxTravelPx = 0f
  private var maxPointerCount = 0

  private var lastSingleTapReleaseMs = -10_000L
  private var lastTapX = 0f
  private var lastTapY = 0f

  private var isDragLockActive = false
  private var clickBarButtonsMask = 0

  private var hasScrolledInGesture = false
  private var emaScrollVPer16Ms = 0f
  private var emaScrollHPer16Ms = 0f

  val currentButtonsMask: Int
    get() = (if (isDragLockActive) MouseButtons.LEFT else 0) or clickBarButtonsMask

  fun setClickBarButton(buttonMask: Int, pressed: Boolean) {
    val updated =
      if (pressed) {
        clickBarButtonsMask or buttonMask
      } else {
        clickBarButtonsMask and buttonMask.inv()
      }
    if (updated != clickBarButtonsMask) {
      clickBarButtonsMask = updated
      listener.onButtonsChanged(currentButtonsMask)
    }
  }

  fun onPointerFrame(pointers: List<TrackpadPointer>, uptimeMillis: Long) {
    if (pointers.isEmpty()) {
      handleAllPointersUp(uptimeMillis)
      return
    }

    val focusX = pointers.sumOf { it.x.toDouble() }.toFloat() / pointers.size
    val focusY = pointers.sumOf { it.y.toDouble() }.toFloat() / pointers.size
    val pointerIds = pointers.mapTo(HashSet(pointers.size)) { it.id }

    if (activePointerIds.isEmpty()) {
      // Fresh gesture started
      listener.onCancelScrollFling()
      activePointerIds = pointerIds
      lastFocusX = focusX
      lastFocusY = focusY
      lastTimestampMs = uptimeMillis
      gestureDownFocusX = focusX
      gestureDownFocusY = focusY
      gestureDownTimeMs = uptimeMillis
      maxTravelPx = 0f
      maxPointerCount = pointers.size
      hasScrolledInGesture = false
      emaScrollVPer16Ms = 0f
      emaScrollHPer16Ms = 0f

      if (pointers.size == 1 &&
        (uptimeMillis - lastSingleTapReleaseMs) <= config.doubleTapWindowMs &&
        hypot((focusX - lastTapX).toDouble(), (focusY - lastTapY).toDouble()) <= config.tapSlopPx * 2.5
      ) {
        isDragLockActive = true
        listener.onButtonsChanged(currentButtonsMask)
      }
      return
    }

    if (pointerIds != activePointerIds) {
      // Pointer landed or lifted: reset centroid baseline to avoid multi-touch cursor jumps.
      activePointerIds = pointerIds
      lastFocusX = focusX
      lastFocusY = focusY
      lastTimestampMs = uptimeMillis
      if (pointers.size > maxPointerCount) {
        maxPointerCount = pointers.size
      }
      if (pointers.size > 1 && isDragLockActive) {
        isDragLockActive = false
        listener.onButtonsChanged(currentButtonsMask)
      }
      return
    }

    val rawDx = focusX - lastFocusX
    val rawDy = focusY - lastFocusY
    val dtMs = (uptimeMillis - lastTimestampMs).coerceAtLeast(1L)
    lastFocusX = focusX
    lastFocusY = focusY
    lastTimestampMs = uptimeMillis

    val travel = hypot((focusX - gestureDownFocusX).toDouble(), (focusY - gestureDownFocusY).toDouble()).toFloat()
    if (travel > maxTravelPx) {
      maxTravelPx = travel
    }

    if (rawDx == 0f && rawDy == 0f) return

    when (pointers.size) {
      1 -> {
        val dist = hypot(rawDx.toDouble(), rawDy.toDouble()).toFloat()
        val speedPxPerMs = dist / dtMs.toFloat()
        val gain = config.pointerSensitivity *
          (1f + config.pointerAcceleration * min(speedPxPerMs / 1.8f, 1.5f))
        listener.onMotion(
          buttonsMask = currentButtonsMask,
          dx = rawDx * gain,
          dy = rawDy * gain,
          wheelV = 0f,
          wheelH = 0f,
        )
      }
      2 -> {
        if (maxTravelPx <= config.tapSlopPx * 0.45f) return
        hasScrolledInGesture = true
        val stepPx = (config.scrollPixelsPerStep / config.scrollSensitivity.coerceAtLeast(0.2f))
          .coerceAtLeast(4f)
        val sign = if (config.naturalScroll) 1f else -1f
        val wheelV = (rawDy / stepPx) * sign
        // Consumer AC Pan positive = pan right; dragging fingers left under natural scroll pans right.
        val wheelH = (-rawDx / stepPx) * sign

        val scaleTo16Ms = 16f / dtMs.toFloat()
        emaScrollVPer16Ms = 0.65f * emaScrollVPer16Ms + 0.35f * (wheelV * scaleTo16Ms)
        emaScrollHPer16Ms = 0.65f * emaScrollHPer16Ms + 0.35f * (wheelH * scaleTo16Ms)

        listener.onMotion(
          buttonsMask = currentButtonsMask,
          dx = 0f,
          dy = 0f,
          wheelV = wheelV,
          wheelH = wheelH,
        )
      }
    }
  }

  private fun handleAllPointersUp(uptimeMillis: Long) {
    if (activePointerIds.isEmpty()) return

    val durationMs = uptimeMillis - gestureDownTimeMs
    val wasTap = maxTravelPx <= config.tapSlopPx &&
      durationMs <= (if (maxPointerCount >= 3) config.tapTimeoutMs + 60L else config.tapTimeoutMs)

    if (isDragLockActive) {
      isDragLockActive = false
      listener.onButtonsChanged(currentButtonsMask)
    } else if (wasTap) {
      when (maxPointerCount) {
        1 -> {
          listener.onTapClick(MouseButtons.LEFT)
          lastSingleTapReleaseMs = uptimeMillis
          lastTapX = gestureDownFocusX
          lastTapY = gestureDownFocusY
        }
        2 -> listener.onTapClick(MouseButtons.RIGHT)
        3 -> listener.onTapClick(MouseButtons.MIDDLE)
      }
    } else if (hasScrolledInGesture &&
      hypot(emaScrollVPer16Ms.toDouble(), emaScrollHPer16Ms.toDouble()) >= config.minFlingScrollPerStep
    ) {
      listener.onStartScrollFling(emaScrollVPer16Ms, emaScrollHPer16Ms)
    }

    activePointerIds = emptySet()
    maxPointerCount = 0
    maxTravelPx = 0f
    hasScrolledInGesture = false
  }

  fun reset() {
    listener.onCancelScrollFling()
    activePointerIds = emptySet()
    isDragLockActive = false
    clickBarButtonsMask = 0
    maxPointerCount = 0
    maxTravelPx = 0f
    hasScrolledInGesture = false
    emaScrollVPer16Ms = 0f
    emaScrollHPer16Ms = 0f
    listener.onButtonsChanged(0)
  }
}
