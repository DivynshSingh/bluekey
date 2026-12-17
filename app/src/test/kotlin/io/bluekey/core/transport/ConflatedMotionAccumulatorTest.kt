package io.bluekey.core.transport

import io.bluekey.core.protocol.MouseButtons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConflatedMotionAccumulatorTest {

  @Test
  fun subPixelDeltasAccumulateWithoutPrecisionLoss() {
    val acc = ConflatedMotionAccumulator()
    acc.addMotion(dx = 0.4f, dy = 0.4f)
    assertNull(acc.drainFrame())

    acc.addMotion(dx = 0.4f, dy = 0.4f) // total 0.8 -> rounds to 1, remainder -0.2
    val frame = acc.drainFrame()
    assertNotNull(frame)
    assertEquals(1, frame!!.dx)
    assertEquals(1, frame.dy)

    // Next 0.3 brings total from -0.2 + 0.3 = 0.1 -> rounds to 0
    acc.addMotion(dx = 0.3f, dy = 0.3f)
    assertNull(acc.drainFrame())
  }

  @Test
  fun largeOverflowCarriesRemainderAcrossFrames() {
    val acc = ConflatedMotionAccumulator()
    acc.addMotion(dx = 200f, dy = -180f)

    val first = acc.drainFrame()!!
    assertEquals(127, first.dx)
    assertEquals(-127, first.dy)

    val second = acc.drainFrame()!!
    assertEquals(73, second.dx)
    assertEquals(-53, second.dy)

    assertNull(acc.drainFrame())
  }

  @Test
  fun buttonPressAndReleaseEmitOnceAndSuppressIdleZeroSpam() {
    val acc = ConflatedMotionAccumulator()
    acc.setButtons(MouseButtons.LEFT)
    val down = acc.drainFrame()!!
    assertEquals(MouseButtons.LEFT, down.buttonsMask)
    assertNull(acc.drainFrame())

    acc.setButtons(MouseButtons.NONE)
    val up = acc.drainFrame()!!
    assertEquals(MouseButtons.NONE, up.buttonsMask)
    assertNull(acc.drainFrame())
  }
}
