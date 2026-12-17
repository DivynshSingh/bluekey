package io.bluekey.core.protocol

/**
 * Standard USB HID Usage Page 0x07 (Keyboard/Keypad) and Usage Page 0x0C (Consumer) constants.
 */
object HidKeycodes {
  // Modifier bitmask (Input byte 0)
  const val MOD_NONE = 0x00
  const val MOD_LEFT_CTRL = 0x01
  const val MOD_LEFT_SHIFT = 0x02
  const val MOD_LEFT_ALT = 0x04
  const val MOD_LEFT_GUI = 0x08
  const val MOD_RIGHT_CTRL = 0x10
  const val MOD_RIGHT_SHIFT = 0x20
  const val MOD_RIGHT_ALT = 0x40
  const val MOD_RIGHT_GUI = 0x80

  // Letters A-Z
  const val KEY_A = 0x04
  const val KEY_B = 0x05
  const val KEY_C = 0x06
  const val KEY_D = 0x07
  const val KEY_E = 0x08
  const val KEY_F = 0x09
  const val KEY_G = 0x0A
  const val KEY_H = 0x0B
  const val KEY_I = 0x0C
  const val KEY_J = 0x0D
  const val KEY_K = 0x0E
  const val KEY_L = 0x0F
  const val KEY_M = 0x10
  const val KEY_N = 0x11
  const val KEY_O = 0x12
  const val KEY_P = 0x13
  const val KEY_Q = 0x14
  const val KEY_R = 0x15
  const val KEY_S = 0x16
  const val KEY_T = 0x17
  const val KEY_U = 0x18
  const val KEY_V = 0x19
  const val KEY_W = 0x1A
  const val KEY_X = 0x1B
  const val KEY_Y = 0x1C
  const val KEY_Z = 0x1D

  // Number row 1-0
  const val KEY_1 = 0x1E
  const val KEY_2 = 0x1F
  const val KEY_3 = 0x20
  const val KEY_4 = 0x21
  const val KEY_5 = 0x22
  const val KEY_6 = 0x23
  const val KEY_7 = 0x24
  const val KEY_8 = 0x25
  const val KEY_9 = 0x26
  const val KEY_0 = 0x27

  // Editing & core controls
  const val KEY_ENTER = 0x28
  const val KEY_ESCAPE = 0x29
  const val KEY_BACKSPACE = 0x2A
  const val KEY_TAB = 0x2B
  const val KEY_SPACE = 0x2C
  const val KEY_MINUS = 0x2D
  const val KEY_EQUAL = 0x2E
  const val KEY_LEFT_BRACKET = 0x2F
  const val KEY_RIGHT_BRACKET = 0x30
  const val KEY_BACKSLASH = 0x31
  const val KEY_SEMICOLON = 0x33
  const val KEY_APOSTROPHE = 0x34
  const val KEY_GRAVE = 0x35
  const val KEY_COMMA = 0x36
  const val KEY_PERIOD = 0x37
  const val KEY_SLASH = 0x38
  const val KEY_CAPS_LOCK = 0x39

  // Function keys F1-F12
  const val KEY_F1 = 0x3A
  const val KEY_F2 = 0x3B
  const val KEY_F3 = 0x3C
  const val KEY_F4 = 0x3D
  const val KEY_F5 = 0x3E
  const val KEY_F6 = 0x3F
  const val KEY_F7 = 0x40
  const val KEY_F8 = 0x41
  const val KEY_F9 = 0x42
  const val KEY_F10 = 0x43
  const val KEY_F11 = 0x44
  const val KEY_F12 = 0x45

  // System & Navigation
  const val KEY_PRINT_SCREEN = 0x46
  const val KEY_SCROLL_LOCK = 0x47
  const val KEY_PAUSE = 0x48
  const val KEY_INSERT = 0x49
  const val KEY_HOME = 0x4A
  const val KEY_PAGE_UP = 0x4B
  const val KEY_DELETE = 0x4C
  const val KEY_END = 0x4D
  const val KEY_PAGE_DOWN = 0x4E
  const val KEY_RIGHT_ARROW = 0x4F
  const val KEY_LEFT_ARROW = 0x50
  const val KEY_DOWN_ARROW = 0x51
  const val KEY_UP_ARROW = 0x52
  const val KEY_APPLICATION = 0x65

  const val MAX_STANDARD_KEYCODE = 0x65

  data class KeyStroke(
    val keycode: Int,
    val requiresShift: Boolean = false,
  )

  private val charMap: Map<Char, KeyStroke> = buildMap {
    for (i in 0 until 26) {
      val lower = ('a'.code + i).toChar()
      val upper = ('A'.code + i).toChar()
      val code = KEY_A + i
      put(lower, KeyStroke(code, requiresShift = false))
      put(upper, KeyStroke(code, requiresShift = true))
    }
    val digits = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '0')
    val shiftedDigits = listOf('!', '@', '#', '$', '%', '^', '&', '*', '(', ')')
    digits.forEachIndexed { index, ch ->
      val code = KEY_1 + index
      put(ch, KeyStroke(code, requiresShift = false))
      put(shiftedDigits[index], KeyStroke(code, requiresShift = true))
    }
    put(' ', KeyStroke(KEY_SPACE))
    put('\n', KeyStroke(KEY_ENTER))
    put('\t', KeyStroke(KEY_TAB))
    put('-', KeyStroke(KEY_MINUS, false))
    put('_', KeyStroke(KEY_MINUS, true))
    put('=', KeyStroke(KEY_EQUAL, false))
    put('+', KeyStroke(KEY_EQUAL, true))
    put('[', KeyStroke(KEY_LEFT_BRACKET, false))
    put('{', KeyStroke(KEY_LEFT_BRACKET, true))
    put(']', KeyStroke(KEY_RIGHT_BRACKET, false))
    put('}', KeyStroke(KEY_RIGHT_BRACKET, true))
    put('\\', KeyStroke(KEY_BACKSLASH, false))
    put('|', KeyStroke(KEY_BACKSLASH, true))
    put(';', KeyStroke(KEY_SEMICOLON, false))
    put(':', KeyStroke(KEY_SEMICOLON, true))
    put('\'', KeyStroke(KEY_APOSTROPHE, false))
    put('"', KeyStroke(KEY_APOSTROPHE, true))
    put('`', KeyStroke(KEY_GRAVE, false))
    put('~', KeyStroke(KEY_GRAVE, true))
    put(',', KeyStroke(KEY_COMMA, false))
    put('<', KeyStroke(KEY_COMMA, true))
    put('.', KeyStroke(KEY_PERIOD, false))
    put('>', KeyStroke(KEY_PERIOD, true))
    put('/', KeyStroke(KEY_SLASH, false))
    put('?', KeyStroke(KEY_SLASH, true))
  }

  fun forChar(ch: Char): KeyStroke? = charMap[ch]
}

/** Standard USB HID Consumer Usage Page (0x0C) media and PC control codes. */
enum class ConsumerUsage(val usageId: Int, val label: String) {
  NONE(0x0000, ""),
  MUTE(0x00E2, "Mute"),
  VOLUME_DOWN(0x00EA, "Vol-"),
  VOLUME_UP(0x00E9, "Vol+"),
  PREVIOUS_TRACK(0x00B6, "Prev"),
  PLAY_PAUSE(0x00CD, "Play"),
  NEXT_TRACK(0x00B5, "Next"),
  BRIGHTNESS_DOWN(0x0070, "Dim"),
  BRIGHTNESS_UP(0x006F, "Bright"),
}
