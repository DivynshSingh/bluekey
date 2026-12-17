package io.bluekey.core.protocol

/**
 * Pure Kotlin encoder for standard Bluetooth HID payloads.
 * Note: Android's `BluetoothHidDevice.sendReport(device, reportId, data)` prepends the report ID
 * internally, so returned arrays strictly contain the report payload only.
 */
object HidReportEncoder {
  const val MAX_DELTA = 127
  const val MIN_DELTA = -127
  private const val MAX_ROLLOVER_KEYS = 6

  fun encodeKeyboard(modifiersMask: Int, activeKeycodes: ByteArray): ByteArray {
    val report = ByteArray(HidReportDescriptor.KEYBOARD_INPUT_REPORT_BYTES)
    report[0] = (modifiersMask and 0xFF).toByte()
    report[1] = 0x00
    var slot = 2
    for (code in activeKeycodes) {
      val unsigned = code.toInt() and 0xFF
      if (unsigned in 1..HidKeycodes.MAX_STANDARD_KEYCODE && slot < 2 + MAX_ROLLOVER_KEYS) {
        report[slot++] = code
      }
    }
    return report
  }

  fun encodeMouse(
    buttonsMask: Int,
    dx: Int,
    dy: Int,
    wheelV: Int = 0,
    wheelH: Int = 0,
  ): ByteArray =
    byteArrayOf(
      (buttonsMask and 0x07).toByte(),
      dx.coerceIn(MIN_DELTA, MAX_DELTA).toByte(),
      dy.coerceIn(MIN_DELTA, MAX_DELTA).toByte(),
      wheelV.coerceIn(MIN_DELTA, MAX_DELTA).toByte(),
      wheelH.coerceIn(MIN_DELTA, MAX_DELTA).toByte(),
    )

  /** Boot-protocol mouse payload is 3 bytes ([buttons, dx, dy]) without wheel/pan. */
  fun encodeBootMouse(buttonsMask: Int, dx: Int, dy: Int): ByteArray =
    byteArrayOf(
      (buttonsMask and 0x07).toByte(),
      dx.coerceIn(MIN_DELTA, MAX_DELTA).toByte(),
      dy.coerceIn(MIN_DELTA, MAX_DELTA).toByte(),
    )

  fun encodeConsumer(usageId: Int): ByteArray {
    val clamped = usageId.coerceIn(0, 0x029C)
    return byteArrayOf(
      (clamped and 0xFF).toByte(),
      ((clamped ushr 8) and 0xFF).toByte(),
    )
  }

  fun decodeLedOutputReport(data: ByteArray?): HostLedState {
    if (data == null || data.isEmpty()) return HostLedState()
    val bits = data[0].toInt() and 0xFF
    return HostLedState(
      numLock = (bits and 0x01) != 0,
      capsLock = (bits and 0x02) != 0,
      scrollLock = (bits and 0x04) != 0,
    )
  }

  fun emptyReportForId(reportId: Int): ByteArray? =
    when (reportId) {
      HidReportDescriptor.REPORT_ID_KEYBOARD ->
        ByteArray(HidReportDescriptor.KEYBOARD_INPUT_REPORT_BYTES)
      HidReportDescriptor.REPORT_ID_MOUSE ->
        ByteArray(HidReportDescriptor.MOUSE_INPUT_REPORT_BYTES)
      HidReportDescriptor.REPORT_ID_CONSUMER ->
        ByteArray(HidReportDescriptor.CONSUMER_INPUT_REPORT_BYTES)
      else -> null
    }
}
