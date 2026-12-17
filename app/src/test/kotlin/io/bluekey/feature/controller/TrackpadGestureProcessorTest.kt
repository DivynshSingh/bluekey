package io.bluekey.feature.controller

import io.bluekey.core.protocol.MouseButtons
import org.junit.Assert.assertEquals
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
}
