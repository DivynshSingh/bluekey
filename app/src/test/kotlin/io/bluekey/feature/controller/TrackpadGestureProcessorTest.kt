package io.bluekey.feature.controller

import io.bluekey.core.protocol.MouseButtons
import io.bluekey.data.ErgonomicScrollRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackpadGestureProcessorTest {

  private class RecordingListener : TrackpadOutputListener {
    data class Motion(val buttons: Int, val dx: Float, val dy: Float, val wheelV: Float, val wheelH: Float)
    val motions = mutableListOf<Motion>()
    val taps = mutableListOf<Int>()
    val buttonChanges = mutableListOf<Int>()
    var flingStartCount = 0
    var lastFlingV = 0f
    var pinchStartCount = 0
    val pinchSteps = mutableListOf<Float>()
    var pinchEndCount = 0

    override fun onMotion(buttonsMask: Int, dx: Float, dy: Float, wheelV: Float, wheelH: Float) {
      motions += Motion(buttonsMask, dx, dy, wheelV, wheelH)
    }

    override fun onButtonsChanged(buttonsMask: Int) {
      buttonChanges += buttonsMask
    }

    override fun onTapClick(buttonMask: Int) {
      taps += buttonMask
    }

    override fun onStartScrollFling(initialWheelVPerTick: Float, initialWheelHPerTick: Float) {
      flingStartCount++
      lastFlingV = initialWheelVPerTick
    }

    override fun onCancelScrollFling() {}

    override fun onPinchStart() {
      pinchStartCount++
    }

    override fun onPinchZoom(deltaSteps: Float) {
      pinchSteps += deltaSteps
    }

    override fun onPinchEnd() {
      pinchEndCount++
    }
  }

  @Test
  fun singleFingerMoveAndTap() {
    val listener = RecordingListener()
    val processor = TrackpadGestureProcessor(
      listener,
      TrackpadConfig(pointerSensitivity = 1f, pointerAcceleration = 0f, tapSlopPx = 20f),
    )

    processor.onPointerFrame(listOf(TrackpadPointer(1L, 100f, 100f)), 1000L)
    processor.onPointerFrame(listOf(TrackpadPointer(1L, 105f, 103f)), 1016L)
    processor.onPointerFrame(emptyList(), 1050L)

    assertEquals(1, listener.motions.size)
    assertEquals(5f, listener.motions[0].dx, 0.01f)
    assertEquals(3f, listener.motions[0].dy, 0.01f)
    assertEquals(listOf(MouseButtons.LEFT), listener.taps)
  }

  @Test
  fun twoFingerLiftDoesNotCauseCentroidJump() {
    val listener = RecordingListener()
    val processor = TrackpadGestureProcessor(
      listener,
      TrackpadConfig(pointerSensitivity = 1f, pointerAcceleration = 0f),
    )

    processor.onPointerFrame(
      listOf(TrackpadPointer(1L, 100f, 100f), TrackpadPointer(2L, 300f, 100f)),
      1000L,
    )
    // Lift second finger far away at x=300; centroid shifts from 200 to 100 -> must NOT emit -100 jump!
    processor.onPointerFrame(listOf(TrackpadPointer(1L, 100f, 100f)), 1020L)
    assertTrue("Pointer lift must reset baseline with zero cursor jump", listener.motions.isEmpty())
  }

  @Test
  fun twoFingerAndThreeFingerTapsEmitRightAndMiddleClick() {
    val listener = RecordingListener()
    val processor = TrackpadGestureProcessor(listener)

    processor.onPointerFrame(
      listOf(TrackpadPointer(1L, 50f, 50f), TrackpadPointer(2L, 90f, 50f)),
      100L,
    )
    processor.onPointerFrame(emptyList(), 180L)
    assertEquals(listOf(MouseButtons.RIGHT), listener.taps)

    processor.onPointerFrame(
      listOf(
        TrackpadPointer(1L, 50f, 50f),
        TrackpadPointer(2L, 90f, 50f),
        TrackpadPointer(3L, 130f, 50f),
      ),
      500L,
    )
    processor.onPointerFrame(emptyList(), 590L)
    assertEquals(listOf(MouseButtons.RIGHT, MouseButtons.MIDDLE), listener.taps)
  }

  @Test
  fun doubleTapHoldTriggersDragLockAndRelease() {
    val listener = RecordingListener()
    val processor = TrackpadGestureProcessor(listener, TrackpadConfig(doubleTapWindowMs = 300L))

    // Tap 1
    processor.onPointerFrame(listOf(TrackpadPointer(1L, 100f, 100f)), 100L)
    processor.onPointerFrame(emptyList(), 150L)

    // Tap 2 & hold
    processor.onPointerFrame(listOf(TrackpadPointer(2L, 102f, 101f)), 250L)
    assertEquals(MouseButtons.LEFT, processor.currentButtonsMask)

    // Move while holding -> motion carries LEFT button
    processor.onPointerFrame(listOf(TrackpadPointer(2L, 140f, 110f)), 270L)
    assertTrue(listener.motions.any { it.buttons == MouseButtons.LEFT })

    // Lift -> drag lock releases
    processor.onPointerFrame(emptyList(), 350L)
    assertEquals(0, processor.currentButtonsMask)
    assertEquals(0, listener.buttonChanges.last())
  }

  @Test
  fun twoFingerScrollEmitsWheelAndFling() {
    val listener = RecordingListener()
    val processor = TrackpadGestureProcessor(
      listener,
      TrackpadConfig(scrollSensitivity = 1f, naturalScroll = true, scrollPixelsPerStep = 20f),
    )

    processor.onPointerFrame(
      listOf(TrackpadPointer(1L, 100f, 100f), TrackpadPointer(2L, 150f, 100f)),
      100L,
    )
    processor.onPointerFrame(
      listOf(TrackpadPointer(1L, 80f, 140f), TrackpadPointer(2L, 130f, 140f)),
      116L,
    )
    processor.onPointerFrame(emptyList(), 132L)

    assertTrue(listener.motions.isNotEmpty())
    val scroll = listener.motions.last()
    assertTrue(scroll.wheelV > 0f)
    assertTrue(scroll.wheelH > 0f)
    assertEquals(1, listener.flingStartCount)
  }

  @Test
  fun pinchOutAndPinchInEmitZoomEventsAndEnd() {
    val listener = RecordingListener()
    val processor = TrackpadGestureProcessor(
      listener,
      TrackpadConfig(pinchSlopPx = 15f, pinchPixelsPerStep = 20f),
    )

    // Two fingers start 100px apart (symmetric around x=200 -> rawDx=0, rawDy=0)
    processor.onPointerFrame(
      listOf(TrackpadPointer(1L, 150f, 100f), TrackpadPointer(2L, 250f, 100f)),
      100L,
    )
    // Pinch out to 140px apart -> span delta = +40 (> slop 15)
    processor.onPointerFrame(
      listOf(TrackpadPointer(1L, 130f, 100f), TrackpadPointer(2L, 270f, 100f)),
      116L,
    )
    // Pinch in to 100px apart -> span delta = -40
    processor.onPointerFrame(
      listOf(TrackpadPointer(1L, 150f, 100f), TrackpadPointer(2L, 250f, 100f)),
      132L,
    )
    processor.onPointerFrame(emptyList(), 150L)

    assertTrue("Pinch must not emit cursor/scroll motions", listener.motions.isEmpty())
    assertEquals(1, listener.pinchStartCount)
    assertEquals(2, listener.pinchSteps.size)
    assertTrue(listener.pinchSteps[0] > 0f)
    assertTrue(listener.pinchSteps[1] < 0f)
    assertEquals(1, listener.pinchEndCount)
  }

  @Test
  fun asymmetricThumbAnchoredAndStaggeredPinchStillTriggersZoom() {
    val listener = RecordingListener()
    val processor = TrackpadGestureProcessor(
      listener,
      TrackpadConfig(tapSlopPx = 26f, pinchSlopPx = 24f, pinchPixelsPerStep = 24f),
    )

    // Finger 1 lands slightly before Finger 2 and slides 18px while Finger 2 arrives
    processor.onPointerFrame(listOf(TrackpadPointer(1L, 100f, 100f)), 100L)
    processor.onPointerFrame(listOf(TrackpadPointer(1L, 118f, 100f)), 112L)
    processor.onPointerFrame(
      listOf(TrackpadPointer(1L, 118f, 100f), TrackpadPointer(2L, 218f, 100f)),
      120L,
    )
    // Hold thumb (#1) fixed, spread index (#2) outward by +36px (focus shifts +18px, span +36px)
    processor.onPointerFrame(
      listOf(TrackpadPointer(1L, 118f, 100f), TrackpadPointer(2L, 254f, 100f)),
      140L,
    )
    processor.onPointerFrame(emptyList(), 160L)

    assertEquals(1, listener.pinchStartCount)
    assertTrue(listener.pinchSteps.isNotEmpty() && listener.pinchSteps[0] > 0f)
    assertTrue("Pinch should not turn into scroll motion", listener.motions.none { it.wheelV != 0f || it.wheelH != 0f })
    assertEquals(1, listener.pinchEndCount)
  }

  @Test
  fun ergonomicScrollRegionLocksSingleFingerIntoScrollUntilLift() {
    val listener = RecordingListener()
    val processor = TrackpadGestureProcessor(
      listener,
      TrackpadConfig(
        pointerSensitivity = 1f,
        pointerAcceleration = 0f,
        scrollSensitivity = 1f,
        naturalScroll = true,
        scrollPixelsPerStep = 20f,
        tapSlopPx = 10f,
        ergonomicScrollEnabled = true,
        ergonomicScrollRegion = ErgonomicScrollRegion.RIGHT_EDGE,
        ergonomicScrollFraction = 0.25f,
      ),
    )

    // Finger starts in RIGHT_EDGE (x=360 of width=400) -> enters ergonomic scroll until finger lifts.
    processor.onPointerFrame(listOf(TrackpadPointer(1L, 360f, 100f)), 100L, 400f, 300f)
    assertTrue(processor.ergonomicScrollActive)

    // Move well outside the right strip (to x=120, y=140) without lifting -> MUST still emit scroll, not cursor move!
    processor.onPointerFrame(listOf(TrackpadPointer(1L, 120f, 140f)), 116L, 400f, 300f)
    assertTrue(listener.motions.isNotEmpty())
    val scrollMotion = listener.motions.last()
    assertEquals(0f, scrollMotion.dx, 0.001f)
    assertEquals(0f, scrollMotion.dy, 0.001f)
    assertTrue(scrollMotion.wheelV != 0f)

    // Lift finger -> clears ergonomic scroll mode
    processor.onPointerFrame(emptyList(), 150L, 400f, 300f)
    assertFalse(processor.ergonomicScrollActive)

    // New single finger starts outside RIGHT_EDGE (x=100) -> normal pointer dx/dy motion
    listener.motions.clear()
    processor.onPointerFrame(listOf(TrackpadPointer(2L, 100f, 100f)), 200L, 400f, 300f)
    processor.onPointerFrame(listOf(TrackpadPointer(2L, 120f, 105f)), 216L, 400f, 300f)
    assertFalse(processor.ergonomicScrollActive)
    assertEquals(20f, listener.motions.last().dx, 0.01f)
    assertEquals(0f, listener.motions.last().wheelV, 0.001f)
  }

  @Test
  fun keyboardHeightBoundsPreventOverflowInLandscape() {
    val rightColumnOverhead = 4f
    val landscapeBounds = computeKeyboardHeightBounds(
      availableHeightDp = 330f,
      isLandscape = true,
      rightColumnOverheadDp = rightColumnOverhead,
    )
    assertTrue(landscapeBounds.minDp <= landscapeBounds.maxDp)
    // Remaining trackpad height must remain >= 90dp even at maximum keyboard expansion
    assertTrue(330f - rightColumnOverhead - landscapeBounds.maxDp >= 90f)
  }
}
