package io.bluekey.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HidReportDescriptorTest {

  @Test
  fun reportMap_hasBalancedCollectionsAndValidBitLengthsPerReport() {
    val bytes = HidReportDescriptor.REPORT_MAP
    var i = 0
    var collectionDepth = 0
    var currentReportId = 0
    var reportSize = 0
    var reportCount = 0

    val inputBitsByReportId = mutableMapOf<Int, Int>()
    val outputBitsByReportId = mutableMapOf<Int, Int>()
    val foundReportIds = mutableSetOf<Int>()

    while (i < bytes.size) {
      val b = bytes[i].toInt() and 0xFF
      val sizeCode = b and 0x03
      val dataLen = if (sizeCode == 3) 4 else sizeCode
      val tag = b and 0xFC
      val value = when (dataLen) {
        0 -> 0
        1 -> bytes[i + 1].toInt() and 0xFF
        2 -> (bytes[i + 1].toInt() and 0xFF) or ((bytes[i + 2].toInt() and 0xFF) shl 8)
        4 -> (bytes[i + 1].toInt() and 0xFF) or
          ((bytes[i + 2].toInt() and 0xFF) shl 8) or
          ((bytes[i + 3].toInt() and 0xFF) shl 16) or
          ((bytes[i + 4].toInt() and 0xFF) shl 24)
        else -> error("Invalid item size")
      }

      when (tag) {
        0xA0 -> collectionDepth++ // Collection
        0xC0 -> {
          collectionDepth--
          assertTrue("Collection depth dropped below zero at index $i", collectionDepth >= 0)
        }
        0x84 -> { // Report ID
          currentReportId = value
          foundReportIds.add(value)
        }
        0x74 -> reportSize = value // Report Size
        0x94 -> reportCount = value // Report Count
        0x80 -> { // Input
          inputBitsByReportId[currentReportId] =
            (inputBitsByReportId[currentReportId] ?: 0) + (reportSize * reportCount)
        }
        0x90 -> { // Output
          outputBitsByReportId[currentReportId] =
            (outputBitsByReportId[currentReportId] ?: 0) + (reportSize * reportCount)
        }
      }
      i += 1 + dataLen
    }

    assertEquals("Descriptor byte traversal must land cleanly on end", bytes.size, i)
    assertEquals("All opened HID collections must be closed", 0, collectionDepth)
    assertEquals(
      setOf(
        HidReportDescriptor.REPORT_ID_KEYBOARD,
        HidReportDescriptor.REPORT_ID_MOUSE,
        HidReportDescriptor.REPORT_ID_CONSUMER,
      ),
      foundReportIds,
    )
    assertEquals(
      HidReportDescriptor.KEYBOARD_INPUT_REPORT_BYTES * 8,
      inputBitsByReportId[HidReportDescriptor.REPORT_ID_KEYBOARD],
    )
    assertEquals(
      HidReportDescriptor.KEYBOARD_OUTPUT_REPORT_BYTES * 8,
      outputBitsByReportId[HidReportDescriptor.REPORT_ID_KEYBOARD],
    )
    assertEquals(
      HidReportDescriptor.MOUSE_INPUT_REPORT_BYTES * 8,
      inputBitsByReportId[HidReportDescriptor.REPORT_ID_MOUSE],
    )
    assertEquals(
      HidReportDescriptor.CONSUMER_INPUT_REPORT_BYTES * 8,
      inputBitsByReportId[HidReportDescriptor.REPORT_ID_CONSUMER],
    )
  }
}
