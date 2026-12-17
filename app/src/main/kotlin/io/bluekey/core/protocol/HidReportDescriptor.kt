package io.bluekey.core.protocol

/**
 * Composite USB/Bluetooth HID Report Descriptor combining:
 * - Report ID 1: Standard 6KRO Keyboard (8B Input) + Host LEDs (1B Output)
 * - Report ID 2: Relative Mouse / Trackpad with Vertical Wheel & Horizontal AC Pan (5B Input)
 * - Report ID 3: Consumer Control media keys (2B Input)
 */
object HidReportDescriptor {
  /** Bump whenever descriptor bytes change so paired hosts can be alerted to re-pair if cached. */
  const val HID_DESCRIPTOR_REVISION = 1

  const val REPORT_ID_KEYBOARD = 1
  const val REPORT_ID_MOUSE = 2
  const val REPORT_ID_CONSUMER = 3

  const val KEYBOARD_INPUT_REPORT_BYTES = 8
  const val KEYBOARD_OUTPUT_REPORT_BYTES = 1
  const val MOUSE_INPUT_REPORT_BYTES = 5
  const val CONSUMER_INPUT_REPORT_BYTES = 2

  const val SDP_NAME = "Bluekey"
  const val SDP_DESCRIPTION = "Wireless Trackpad & Keyboard"
  const val SDP_PROVIDER = "Bluekey"

  val REPORT_MAP: ByteArray = byteArrayOf(
    // --- Report ID 1: Keyboard (6KRO + 1B LED Output) ---
    0x05.toByte(), 0x01.toByte(), // Usage Page (Generic Desktop)
    0x09.toByte(), 0x06.toByte(), // Usage (Keyboard)
    0xA1.toByte(), 0x01.toByte(), // Collection (Application)
    0x85.toByte(), REPORT_ID_KEYBOARD.toByte(), // Report ID (1)
    0x05.toByte(), 0x07.toByte(), //   Usage Page (Keyboard/Keypad)
    0x19.toByte(), 0xE0.toByte(), //   Usage Minimum (Left Control)
    0x29.toByte(), 0xE7.toByte(), //   Usage Maximum (Right GUI)
    0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
    0x25.toByte(), 0x01.toByte(), //   Logical Maximum (1)
    0x75.toByte(), 0x01.toByte(), //   Report Size (1)
    0x95.toByte(), 0x08.toByte(), //   Report Count (8)
    0x81.toByte(), 0x02.toByte(), //   Input (Data, Variable, Absolute) ; Modifier byte
    0x95.toByte(), 0x01.toByte(), //   Report Count (1)
    0x75.toByte(), 0x08.toByte(), //   Report Size (8)
    0x81.toByte(), 0x01.toByte(), //   Input (Constant)                 ; Reserved byte
    0x95.toByte(), 0x05.toByte(), //   Report Count (5)
    0x75.toByte(), 0x01.toByte(), //   Report Size (1)
    0x05.toByte(), 0x08.toByte(), //   Usage Page (LEDs)
    0x19.toByte(), 0x01.toByte(), //   Usage Minimum (Num Lock)
    0x29.toByte(), 0x05.toByte(), //   Usage Maximum (Kana)
    0x91.toByte(), 0x02.toByte(), //   Output (Data, Variable, Absolute) ; LED state
    0x95.toByte(), 0x01.toByte(), //   Report Count (1)
    0x75.toByte(), 0x03.toByte(), //   Report Size (3)
    0x91.toByte(), 0x01.toByte(), //   Output (Constant)                 ; LED padding
    0x95.toByte(), 0x06.toByte(), //   Report Count (6)
    0x75.toByte(), 0x08.toByte(), //   Report Size (8)
    0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
    0x25.toByte(), 0x65.toByte(), //   Logical Maximum (101)
    0x05.toByte(), 0x07.toByte(), //   Usage Page (Keyboard/Keypad)
    0x19.toByte(), 0x00.toByte(), //   Usage Minimum (0)
    0x29.toByte(), 0x65.toByte(), //   Usage Maximum (101)
    0x81.toByte(), 0x00.toByte(), //   Input (Data, Array)               ; 6 keycodes
    0xC0.toByte(),                // End Collection

    // --- Report ID 2: Relative Mouse / Trackpad (Buttons, X, Y, Wheel, AC Pan) ---
    0x05.toByte(), 0x01.toByte(), // Usage Page (Generic Desktop)
    0x09.toByte(), 0x02.toByte(), // Usage (Mouse)
    0xA1.toByte(), 0x01.toByte(), // Collection (Application)
    0x85.toByte(), REPORT_ID_MOUSE.toByte(), // Report ID (2)
    0x09.toByte(), 0x01.toByte(), //   Usage (Pointer)
    0xA1.toByte(), 0x00.toByte(), //   Collection (Physical)
    0x05.toByte(), 0x09.toByte(), //     Usage Page (Button)
    0x19.toByte(), 0x01.toByte(), //     Usage Minimum (Button 1: Left)
    0x29.toByte(), 0x03.toByte(), //     Usage Maximum (Button 3: Middle)
    0x15.toByte(), 0x00.toByte(), //     Logical Minimum (0)
    0x25.toByte(), 0x01.toByte(), //     Logical Maximum (1)
    0x95.toByte(), 0x03.toByte(), //     Report Count (3)
    0x75.toByte(), 0x01.toByte(), //     Report Size (1)
    0x81.toByte(), 0x02.toByte(), //     Input (Data, Variable, Absolute)
    0x95.toByte(), 0x01.toByte(), //     Report Count (1)
    0x75.toByte(), 0x05.toByte(), //     Report Size (5)
    0x81.toByte(), 0x01.toByte(), //     Input (Constant)               ; 5-bit padding
    0x05.toByte(), 0x01.toByte(), //     Usage Page (Generic Desktop)
    0x09.toByte(), 0x30.toByte(), //     Usage (X)
    0x09.toByte(), 0x31.toByte(), //     Usage (Y)
    0x09.toByte(), 0x38.toByte(), //     Usage (Wheel)
    0x15.toByte(), 0x81.toByte(), //     Logical Minimum (-127)
    0x25.toByte(), 0x7F.toByte(), //     Logical Maximum (127)
    0x75.toByte(), 0x08.toByte(), //     Report Size (8)
    0x95.toByte(), 0x03.toByte(), //     Report Count (3)
    0x81.toByte(), 0x06.toByte(), //     Input (Data, Variable, Relative)
    0x05.toByte(), 0x0C.toByte(), //     Usage Page (Consumer)
    0x0A.toByte(), 0x38.toByte(), 0x02.toByte(), // Usage (AC Pan: 0x0238)
    0x15.toByte(), 0x81.toByte(), //     Logical Minimum (-127)
    0x25.toByte(), 0x7F.toByte(), //     Logical Maximum (127)
    0x75.toByte(), 0x08.toByte(), //     Report Size (8)
    0x95.toByte(), 0x01.toByte(), //     Report Count (1)
    0x81.toByte(), 0x06.toByte(), //     Input (Data, Variable, Relative)
    0xC0.toByte(),                //   End Collection (Physical)
    0xC0.toByte(),                // End Collection (Application)

    // --- Report ID 3: Consumer Control (Media & Display Keys) ---
    0x05.toByte(), 0x0C.toByte(), // Usage Page (Consumer)
    0x09.toByte(), 0x01.toByte(), // Usage (Consumer Control)
    0xA1.toByte(), 0x01.toByte(), // Collection (Application)
    0x85.toByte(), REPORT_ID_CONSUMER.toByte(), // Report ID (3)
    0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
    0x26.toByte(), 0x9C.toByte(), 0x02.toByte(), // Logical Maximum (0x029C)
    0x19.toByte(), 0x00.toByte(), //   Usage Minimum (0)
    0x2A.toByte(), 0x9C.toByte(), 0x02.toByte(), // Usage Maximum (0x029C)
    0x75.toByte(), 0x10.toByte(), //   Report Size (16)
    0x95.toByte(), 0x01.toByte(), //   Report Count (1)
    0x81.toByte(), 0x00.toByte(), //   Input (Data, Array)
    0xC0.toByte(),                // End Collection
  )
}
