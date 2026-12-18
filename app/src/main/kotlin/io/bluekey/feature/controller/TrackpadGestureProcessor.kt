package io.bluekey.feature.controller

import io.bluekey.core.protocol.MouseButtons
import io.bluekey.data.ErgonomicScrollRegion
import kotlin.math.abs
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
  val pinchPixelsPerStep: Float = 24f,
  val pinchSlopPx: Float = 18f,
  val ergonomicScrollEnabled: Boolean = false,
  val ergonomicScrollRegion: ErgonomicScrollRegion = ErgonomicScrollRegion.RIGHT_EDGE,
  val ergonomicScrollFraction: Float = 0.22f,
)

interface TrackpadOutputListener {
  fun onMotion(buttonsMask: Int, dx: Float, dy: Float, wheelV: Float, wheelH: Float)
  fun onButtonsChanged(buttonsMask: Int)
  fun onTapClick(buttonMask: Int)
  fun onStartScrollFling(initialWheelVPerTick: Float, initialWheelHPerTick: Float)
  fun onCancelScrollFling()
  fun onPinchStart() {}
  fun onPinchZoom(deltaSteps: Float) {}
  fun onPinchEnd() {}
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
  private var isErgonomicScrollGesture = false
  private var isPinchingInGesture = false
  private var gestureDownSpanPx = 0f
  private var lastSpanPx = 0f
  private var emaScrollVPer16Ms = 0f
  private var emaScrollHPer16Ms = 0f

  val currentButtonsMask: Int
    get() = (if (isDragLockActive) MouseButtons.LEFT else 0) or clickBarButtonsMask

  val ergonomicScrollActive: Boolean
    get() = isErgonomicScrollGesture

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

  fun onPointerFrame(
    pointers: List<TrackpadPointer>,
    uptimeMillis: Long,
    surfaceWidthPx: Float = 0f,
    surfaceHeightPx: Float = 0f,
  ) {
    if (pointers.isEmpty()) {
      handleAllPointersUp(uptimeMillis)
      return
    }

    val focusX = pointers.sumOf { it.x.toDouble() }.toFloat() / pointers.size
    val focusY = pointers.sumOf { it.y.toDouble() }.toFloat() / pointers.size
    val pointerIds = pointers.mapTo(HashSet(pointers.size)) { it.id }
    val spanPx = computeTwoFingerSpan(pointers)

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
      gestureDownSpanPx = spanPx
      lastSpanPx = spanPx
      maxTravelPx = 0f
      maxPointerCount = pointers.size
      hasScrolledInGesture = false
      isPinchingInGesture = false
      isErgonomicScrollGesture =
        pointers.size == 1 && isInErgonomicScrollRegion(focusX, focusY, surfaceWidthPx, surfaceHeightPx)
      emaScrollVPer16Ms = 0f
      emaScrollHPer16Ms = 0f

      if (pointers.size == 1 &&
        !isErgonomicScrollGesture &&
        (uptimeMillis - lastSingleTapReleaseMs) <= config.doubleTapWindowMs &&
        hypot((focusX - lastTapX).toDouble(), (focusY - lastTapY).toDouble()) <= config.tapSlopPx * 2.5
      ) {
        isDragLockActive = true
        listener.onButtonsChanged(currentButtonsMask)
      }
      return
    }

    if (pointerIds != activePointerIds) {
      // Pointer landed or lifted: reset centroid/span baseline to avoid multi-touch cursor jumps.
      if (isPinchingInGesture && pointers.size != 2) {
        isPinchingInGesture = false
        listener.onPinchEnd()
      }
      if (pointers.size != 1) {
        isErgonomicScrollGesture = false
      }
      activePointerIds = pointerIds
      lastFocusX = focusX
      lastFocusY = focusY
      gestureDownFocusX = focusX
      gestureDownFocusY = focusY
      maxTravelPx = 0f
      lastSpanPx = spanPx
      gestureDownSpanPx = spanPx
      lastTimestampMs = uptimeMillis
      if (pointers.size == 2) {
        hasScrolledInGesture = false
      }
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
    val dSpan = spanPx - lastSpanPx
    val dtMs = (uptimeMillis - lastTimestampMs).coerceAtLeast(1L)
    lastFocusX = focusX
    lastFocusY = focusY
    lastSpanPx = spanPx
    lastTimestampMs = uptimeMillis

    val travel = hypot((focusX - gestureDownFocusX).toDouble(), (focusY - gestureDownFocusY).toDouble()).toFloat()
    if (travel > maxTravelPx) {
      maxTravelPx = travel
    }

    if (pointers.size != 2 && rawDx == 0f && rawDy == 0f) return
    if (pointers.size == 2 && rawDx == 0f && rawDy == 0f && dSpan == 0f) return

    when (pointers.size) {
      1 -> {
        if (isErgonomicScrollGesture) {
          if (maxTravelPx <= config.tapSlopPx * 0.45f) return
          emitScrollFrame(rawDx = rawDx, rawDy = rawDy, dtMs = dtMs)
        } else {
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
      }
      2 -> {
        val spanDeltaFromDown = abs(spanPx - gestureDownSpanPx)
        if (!isPinchingInGesture && !hasScrolledInGesture) {
          if (spanDeltaFromDown >= config.pinchSlopPx && spanDeltaFromDown >= travel * 0.75f) {
            isPinchingInGesture = true
            emaScrollVPer16Ms = 0f
            emaScrollHPer16Ms = 0f
            listener.onPinchStart()
          }
        }
        if (isPinchingInGesture) {
          if (dSpan != 0f) {
            val pinchStep = config.pinchPixelsPerStep.coerceAtLeast(8f)
            listener.onPinchZoom(dSpan / pinchStep)
          }
        } else {
          if (!hasScrolledInGesture && maxTravelPx < config.tapSlopPx) return
          emitScrollFrame(rawDx = rawDx, rawDy = rawDy, dtMs = dtMs)
        }
      }
    }
  }

  private fun computeTwoFingerSpan(pointers: List<TrackpadPointer>): Float =
    if (pointers.size == 2) {
      hypot(
        (pointers[1].x - pointers[0].x).toDouble(),
        (pointers[1].y - pointers[0].y).toDouble(),
      ).toFloat()
    } else {
      0f
    }

  private fun isInErgonomicScrollRegion(
    x: Float,
    y: Float,
    surfaceWidthPx: Float,
    surfaceHeightPx: Float,
  ): Boolean {
    if (!config.ergonomicScrollEnabled || surfaceWidthPx <= 0f || surfaceHeightPx <= 0f) return false
    val fraction = config.ergonomicScrollFraction.coerceIn(0.08f, 0.45f)
    return when (config.ergonomicScrollRegion) {
      ErgonomicScrollRegion.RIGHT_EDGE -> x >= surfaceWidthPx * (1f - fraction)
      ErgonomicScrollRegion.LEFT_EDGE -> x <= surfaceWidthPx * fraction
      ErgonomicScrollRegion.TOP_EDGE -> y <= surfaceHeightPx * fraction
      ErgonomicScrollRegion.BOTTOM_EDGE -> y >= surfaceHeightPx * (1f - fraction)
    }
  }

  private fun emitScrollFrame(rawDx: Float, rawDy: Float, dtMs: Long) {
    if (rawDx == 0f && rawDy == 0f) return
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

  private fun handleAllPointersUp(uptimeMillis: Long) {
    if (activePointerIds.isEmpty()) return

    if (isPinchingInGesture) {
      isPinchingInGesture = false
      listener.onPinchEnd()
    } else {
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
    }

    activePointerIds = emptySet()
    maxPointerCount = 0
    maxTravelPx = 0f
    hasScrolledInGesture = false
    isErgonomicScrollGesture = false
    isPinchingInGesture = false
  }

  fun reset() {
    listener.onCancelScrollFling()
    if (isPinchingInGesture) {
      listener.onPinchEnd()
    }
    activePointerIds = emptySet()
    isDragLockActive = false
    clickBarButtonsMask = 0
    maxPointerCount = 0
    maxTravelPx = 0f
    hasScrolledInGesture = false
    isErgonomicScrollGesture = false
    isPinchingInGesture = false
    emaScrollVPer16Ms = 0f
    emaScrollHPer16Ms = 0f
    listener.onButtonsChanged(0)
  }
}
