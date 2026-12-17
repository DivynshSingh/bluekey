package io.bluekey.core.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HidReportEncoderTest {

  @Test
  fun encodeKeyboard_packsModifiersAndSixKeyRollover() {
    val report = HidReportEncoder.encodeKeyboard(
      modifiersMask = HidKeycodes.MOD_LEFT_CTRL or HidKeycodes.MOD_LEFT_SHIFT,
      activeKeycodes = byteArrayOf(
        HidKeycodes.KEY_A.toByte(),
        HidKeycodes.KEY_B.toByte(),
        HidKeycodes.KEY_C.toByte(),
        HidKeycodes.KEY_D.toByte(),
        HidKeycodes.KEY_E.toByte(),
        HidKeycodes.KEY_F.toByte(),
        HidKeycodes.KEY_G.toByte(), // 7th key should be safely ignored
      ),
    )

    assertArrayEquals(
      byteArrayOf(
        (HidKeycodes.MOD_LEFT_CTRL or HidKeycodes.MOD_LEFT_SHIFT).toByte(),
        0x00,
        HidKeycodes.KEY_A.toByte(),
        HidKeycodes.KEY_B.toByte(),
        HidKeycodes.KEY_C.toByte(),
        HidKeycodes.KEY_D.toByte(),
        HidKeycodes.KEY_E.toByte(),
        HidKeycodes.KEY_F.toByte(),
      ),
      report,
    )
  }

  @Test
  fun encodeMouse_clampsSignedAxesAndEncodesWheelAndPan() {
    val report = HidReportEncoder.encodeMouse(
      buttonsMask = MouseButtons.LEFT or MouseButtons.MIDDLE,
      dx = 300,
      dy = -400,
      wheelV = -5,
      wheelH = 12,
    )

    assertArrayEquals(
      byteArrayOf(
        0x05,
        127,
        (-127).toByte(),
        (-5).toByte(),
        12,
      ),
      report,
    )
  }

  @Test
  fun encodeConsumer_writesLittleEndianUsage() {
    assertArrayEquals(
      byteArrayOf(0xCD.toByte(), 0x00),
      HidReportEncoder.encodeConsumer(ConsumerUsage.PLAY_PAUSE.usageId),
    )
    assertArrayEquals(
      byteArrayOf(0xE9.toByte(), 0x00),
      HidReportEncoder.encodeConsumer(ConsumerUsage.VOLUME_UP.usageId),
    )
  }

  @Test
  fun decodeLedOutputReport_extractsHostLedBits() {
    val leds = HidReportEncoder.decodeLedOutputReport(byteArrayOf(0b0000_0111))
    assertTrue(leds.numLock)
    assertTrue(leds.capsLock)
    assertTrue(leds.scrollLock)

    val capsOnly = HidReportEncoder.decodeLedOutputReport(byteArrayOf(0b0000_0010))
    assertFalse(capsOnly.numLock)
    assertTrue(capsOnly.capsLock)
    assertFalse(capsOnly.scrollLock)
  }

  @Test
  fun emptyReportForId_returnsMatchingLengthsAndNullForUnknown() {
    assertEquals(8, HidReportEncoder.emptyReportForId(HidReportDescriptor.REPORT_ID_KEYBOARD)?.size)
    assertEquals(5, HidReportEncoder.emptyReportForId(HidReportDescriptor.REPORT_ID_MOUSE)?.size)
    assertEquals(2, HidReportEncoder.emptyReportForId(HidReportDescriptor.REPORT_ID_CONSUMER)?.size)
    assertNull(HidReportEncoder.emptyReportForId(99))
  }
}
