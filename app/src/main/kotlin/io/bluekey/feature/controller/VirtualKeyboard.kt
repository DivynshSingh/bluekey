package io.bluekey.feature.controller

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.bluekey.core.protocol.ConsumerUsage
import io.bluekey.core.protocol.HidKeycodes
import io.bluekey.core.protocol.HostLedState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private sealed interface KeySpec {
  val id: String
  val label: String
  val weight: Float

  data class Hid(
    override val id: String,
    override val label: String,
    val keycode: Int,
    val requiresShift: Boolean = false,
    val repeatable: Boolean = false,
    override val weight: Float = 1f,
  ) : KeySpec

  data class Modifier(
    override val id: String,
    override val label: String,
    val modifierKey: ModifierKey,
    override val weight: Float = 1f,
  ) : KeySpec

  data class Consumer(
    override val id: String,
    override val label: String,
    val usage: ConsumerUsage,
    override val weight: Float = 1f,
  ) : KeySpec

  data class SwitchLayer(
    override val id: String,
    override val label: String,
    val target: KeyboardLayer,
    override val weight: Float = 1f,
  ) : KeySpec
}

@Composable
fun VirtualKeyboard(
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hostLedState: HostLedState,
  hapticsEnabled: Boolean,
  modifier: Modifier = Modifier,
) {
  DisposableEffect(controller) {
    onDispose { controller.releaseAll() }
  }

  val shiftActive = uiState.isShiftActive()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(MaterialTheme.colorScheme.surfaceContainer)
      .padding(horizontal = 4.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    when (uiState.layer) {
      KeyboardLayer.ALPHA -> {
        PcUtilityRow(controller, uiState, hapticsEnabled)
        NumberRow(shiftActive, controller, uiState, hapticsEnabled)
        AlphaRows(shiftActive, controller, uiState, hostLedState, hapticsEnabled)
      }
      KeyboardLayer.SYMBOLS -> {
        PcUtilityRow(controller, uiState, hapticsEnabled)
        SymbolRows(controller, uiState, hapticsEnabled)
      }
      KeyboardLayer.FN_MEDIA -> {
        FnAndMediaRows(controller, uiState, hostLedState, hapticsEnabled)
      }
    }
  }
}

@Composable
private fun PcUtilityRow(
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hapticsEnabled: Boolean,
) {
  val specs = remember {
    listOf(
      KeySpec.Hid("esc", "Esc", HidKeycodes.KEY_ESCAPE, weight = 1f),
      KeySpec.Hid("tab", "Tab", HidKeycodes.KEY_TAB, weight = 1f),
      KeySpec.Modifier("ctrl", "Ctrl", ModifierKey.CTRL, weight = 1.05f),
      KeySpec.Modifier("alt", "Alt", ModifierKey.ALT, weight = 0.95f),
      KeySpec.Modifier("win", "Win", ModifierKey.SUPER, weight = 0.95f),
      KeySpec.SwitchLayer("fn", "Fn", KeyboardLayer.FN_MEDIA, weight = 0.9f),
      KeySpec.Hid("left", "<-", HidKeycodes.KEY_LEFT_ARROW, repeatable = true, weight = 0.85f),
      KeySpec.Hid("down", "v", HidKeycodes.KEY_DOWN_ARROW, repeatable = true, weight = 0.85f),
      KeySpec.Hid("up", "^", HidKeycodes.KEY_UP_ARROW, repeatable = true, weight = 0.85f),
      KeySpec.Hid("right", "->", HidKeycodes.KEY_RIGHT_ARROW, repeatable = true, weight = 0.85f),
    )
  }
  KeyRow(specs, controller, uiState, hapticsEnabled, keyHeight = 36.dp, compact = true)
}

@Composable
private fun NumberRow(
  shiftActive: Boolean,
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hapticsEnabled: Boolean,
) {
  val specs = remember(shiftActive) {
    val nums = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    val syms = listOf("!", "@", "#", "$", "%", "^", "&", "*", "(", ")")
    nums.mapIndexed { i, digit ->
      KeySpec.Hid(
        id = "num_$digit",
        label = if (shiftActive) syms[i] else digit,
        keycode = HidKeycodes.KEY_1 + i,
        repeatable = false,
      )
    }
  }
  KeyRow(specs, controller, uiState, hapticsEnabled, keyHeight = 36.dp, compact = true)
}

@Composable
private fun AlphaRows(
  shiftActive: Boolean,
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hostLedState: HostLedState,
  hapticsEnabled: Boolean,
) {
  val row1 = remember(shiftActive) {
    listOf(
      'q' to HidKeycodes.KEY_Q,
      'w' to HidKeycodes.KEY_W,
      'e' to HidKeycodes.KEY_E,
      'r' to HidKeycodes.KEY_R,
      't' to HidKeycodes.KEY_T,
      'y' to HidKeycodes.KEY_Y,
      'u' to HidKeycodes.KEY_U,
      'i' to HidKeycodes.KEY_I,
      'o' to HidKeycodes.KEY_O,
      'p' to HidKeycodes.KEY_P,
    ).map { (c, code) ->
      KeySpec.Hid("alpha_$c", if (shiftActive) c.uppercase() else c.toString(), code)
    }
  }

  val row2 = remember(shiftActive) {
    listOf(
      'a' to HidKeycodes.KEY_A,
      's' to HidKeycodes.KEY_S,
      'd' to HidKeycodes.KEY_D,
      'f' to HidKeycodes.KEY_F,
      'g' to HidKeycodes.KEY_G,
      'h' to HidKeycodes.KEY_H,
      'j' to HidKeycodes.KEY_J,
      'k' to HidKeycodes.KEY_K,
      'l' to HidKeycodes.KEY_L,
    ).map { (c, code) ->
      KeySpec.Hid("alpha_$c", if (shiftActive) c.uppercase() else c.toString(), code)
    } + KeySpec.Hid("del", "Del", HidKeycodes.KEY_DELETE, repeatable = true, weight = 1.05f)
  }

  val row3 = remember(shiftActive, hostLedState.capsLock) {
    val shiftLabel = if (hostLedState.capsLock) "CAPS" else "Shift"
    listOf(
      KeySpec.Modifier("shift", shiftLabel, ModifierKey.SHIFT, weight = 1.45f),
    ) + listOf(
      'z' to HidKeycodes.KEY_Z,
      'x' to HidKeycodes.KEY_X,
      'c' to HidKeycodes.KEY_C,
      'v' to HidKeycodes.KEY_V,
      'b' to HidKeycodes.KEY_B,
      'n' to HidKeycodes.KEY_N,
      'm' to HidKeycodes.KEY_M,
    ).map { (c, code) ->
      KeySpec.Hid("alpha_$c", if (shiftActive) c.uppercase() else c.toString(), code)
    } + listOf(
      KeySpec.Hid("bksp", "Bksp", HidKeycodes.KEY_BACKSPACE, repeatable = true, weight = 1.45f),
    )
  }

  val row4 = remember(shiftActive) {
    listOf(
      KeySpec.SwitchLayer("to_sym", "?123", KeyboardLayer.SYMBOLS, weight = 1.4f),
      KeySpec.Hid("comma", if (shiftActive) "<" else ",", HidKeycodes.KEY_COMMA, weight = 0.9f),
      KeySpec.Hid("space", "SPACE", HidKeycodes.KEY_SPACE, repeatable = true, weight = 4.2f),
      KeySpec.Hid("dot", if (shiftActive) ">" else ".", HidKeycodes.KEY_PERIOD, weight = 0.9f),
      KeySpec.Hid("slash", if (shiftActive) "?" else "/", HidKeycodes.KEY_SLASH, weight = 0.9f),
      KeySpec.Hid("enter", "Enter", HidKeycodes.KEY_ENTER, repeatable = true, weight = 1.6f),
    )
  }

  KeyRow(row1, controller, uiState, hapticsEnabled)
  KeyRow(row2, controller, uiState, hapticsEnabled)
  KeyRow(row3, controller, uiState, hapticsEnabled)
  KeyRow(row4, controller, uiState, hapticsEnabled)
}

@Composable
private fun SymbolRows(
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hapticsEnabled: Boolean,
) {
  val row1 = remember {
    listOf(
      charKey("!", '!'),
      charKey("@", '@'),
      charKey("#", '#'),
      charKey("$", '$'),
      charKey("%", '%'),
      charKey("^", '^'),
      charKey("&", '&'),
      charKey("*", '*'),
      charKey("(", '('),
      charKey(")", ')'),
    )
  }
  val row2 = remember {
    listOf(
      charKey("-", '-'),
      charKey("_", '_'),
      charKey("=", '='),
      charKey("+", '+'),
      charKey("[", '['),
      charKey("]", ']'),
      charKey("{", '{'),
      charKey("}", '}'),
      charKey("\\", '\\'),
      charKey("|", '|'),
    )
  }
  val row3 = remember {
    listOf(
      charKey("`", '`'),
      charKey("~", '~'),
      charKey(";", ';'),
      charKey(":", ':'),
      charKey("'", '\''),
      charKey("\"", '"'),
      charKey("<", '<'),
      charKey(">", '>'),
      charKey("/", '/'),
      charKey("?", '?'),
    )
  }
  val row4 = remember {
    listOf(
      KeySpec.SwitchLayer("to_alpha", "ABC", KeyboardLayer.ALPHA, weight = 1.5f),
      KeySpec.Hid("home", "Home", HidKeycodes.KEY_HOME, weight = 1.2f),
      KeySpec.Hid("space_sym", "SPACE", HidKeycodes.KEY_SPACE, repeatable = true, weight = 3.6f),
      KeySpec.Hid("end", "End", HidKeycodes.KEY_END, weight = 1.2f),
      KeySpec.Hid("bksp_sym", "Bksp", HidKeycodes.KEY_BACKSPACE, repeatable = true, weight = 1.4f),
      KeySpec.Hid("enter_sym", "Enter", HidKeycodes.KEY_ENTER, repeatable = true, weight = 1.5f),
    )
  }

  KeyRow(row1, controller, uiState, hapticsEnabled)
  KeyRow(row2, controller, uiState, hapticsEnabled)
  KeyRow(row3, controller, uiState, hapticsEnabled)
  KeyRow(row4, controller, uiState, hapticsEnabled)
}

@Composable
private fun FnAndMediaRows(
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hostLedState: HostLedState,
  hapticsEnabled: Boolean,
) {
  val mediaRow = remember {
    listOf(
      KeySpec.Consumer("mute", "Mute", ConsumerUsage.MUTE),
      KeySpec.Consumer("vol_down", "Vol-", ConsumerUsage.VOLUME_DOWN),
      KeySpec.Consumer("vol_up", "Vol+", ConsumerUsage.VOLUME_UP),
      KeySpec.Consumer("prev", "Prev", ConsumerUsage.PREVIOUS_TRACK),
      KeySpec.Consumer("play", "Play", ConsumerUsage.PLAY_PAUSE),
      KeySpec.Consumer("next", "Next", ConsumerUsage.NEXT_TRACK),
    )
  }
  val fnRow1 = remember {
    (1..6).map { n ->
      KeySpec.Hid("f$n", "F$n", HidKeycodes.KEY_F1 + (n - 1))
    }
  }
  val fnRow2 = remember {
    (7..12).map { n ->
      KeySpec.Hid("f$n", "F$n", HidKeycodes.KEY_F1 + (n - 1))
    }
  }
  val navRow = remember(hostLedState.capsLock) {
    listOf(
      KeySpec.Hid("prtsc", "PrtSc", HidKeycodes.KEY_PRINT_SCREEN),
      KeySpec.Hid("ins", "Ins", HidKeycodes.KEY_INSERT),
      KeySpec.Hid("home_fn", "Home", HidKeycodes.KEY_HOME),
      KeySpec.Hid("pgup", "PgUp", HidKeycodes.KEY_PAGE_UP),
      KeySpec.Hid("pgdn", "PgDn", HidKeycodes.KEY_PAGE_DOWN),
      KeySpec.Hid("end_fn", "End", HidKeycodes.KEY_END),
    )
  }
  val bottomRow = remember(hostLedState.capsLock) {
    listOf(
      KeySpec.SwitchLayer("fn_to_alpha", "ABC", KeyboardLayer.ALPHA, weight = 1.6f),
      KeySpec.Hid(
        "caps_toggle",
        if (hostLedState.capsLock) "Caps *" else "Caps",
        HidKeycodes.KEY_CAPS_LOCK,
        weight = 1.3f,
      ),
      KeySpec.Hid("del_fn", "Del", HidKeycodes.KEY_DELETE, repeatable = true, weight = 1.2f),
      KeySpec.Modifier("ctrl_fn", "Ctrl", ModifierKey.CTRL, weight = 1.1f),
      KeySpec.Modifier("alt_fn", "Alt", ModifierKey.ALT, weight = 1.1f),
      KeySpec.Hid("bksp_fn", "Bksp", HidKeycodes.KEY_BACKSPACE, repeatable = true, weight = 1.5f),
    )
  }

  KeyRow(mediaRow, controller, uiState, hapticsEnabled, keyHeight = 40.dp, compact = true)
  KeyRow(fnRow1, controller, uiState, hapticsEnabled, keyHeight = 42.dp)
  KeyRow(fnRow2, controller, uiState, hapticsEnabled, keyHeight = 42.dp)
  KeyRow(navRow, controller, uiState, hapticsEnabled, keyHeight = 40.dp, compact = true)
  KeyRow(bottomRow, controller, uiState, hapticsEnabled, keyHeight = 42.dp, compact = true)
}

@Composable
private fun KeyRow(
  specs: List<KeySpec>,
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hapticsEnabled: Boolean,
  keyHeight: Dp = 44.dp,
  compact: Boolean = false,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    specs.forEach { spec ->
      KeyButton(
        spec = spec,
        controller = controller,
        uiState = uiState,
        hapticsEnabled = hapticsEnabled,
        height = keyHeight,
        compact = compact,
        modifier = Modifier.weight(spec.weight),
      )
    }
  }
}

@Composable
private fun KeyButton(
  spec: KeySpec,
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hapticsEnabled: Boolean,
  height: Dp,
  compact: Boolean,
  modifier: Modifier = Modifier,
) {
  val haptics = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  var isLocallyPressed by remember { mutableStateOf(false) }

  val modifierState = (spec as? KeySpec.Modifier)?.let { uiState.modifierStates[it.modifierKey] }
  val isModifierHeld = (spec as? KeySpec.Modifier)?.let { it.modifierKey in uiState.heldModifiers } == true
  val isKeyHighlighted = isLocallyPressed ||
    spec.id in uiState.pressedKeyIds ||
    isModifierHeld ||
    modifierState == ModifierLatchState.ONE_SHOT ||
    modifierState == ModifierLatchState.LOCKED

  val containerColor = when {
    modifierState == ModifierLatchState.LOCKED || isModifierHeld -> MaterialTheme.colorScheme.primary
    modifierState == ModifierLatchState.ONE_SHOT -> MaterialTheme.colorScheme.primaryContainer
    isLocallyPressed -> MaterialTheme.colorScheme.primaryContainer
    spec is KeySpec.SwitchLayer || spec is KeySpec.Modifier -> MaterialTheme.colorScheme.surfaceContainerHighest
    else -> MaterialTheme.colorScheme.surfaceContainerHigh
  }

  val contentColor = when {
    modifierState == ModifierLatchState.LOCKED || isModifierHeld -> MaterialTheme.colorScheme.onPrimary
    modifierState == ModifierLatchState.ONE_SHOT || isLocallyPressed -> MaterialTheme.colorScheme.onPrimaryContainer
    else -> MaterialTheme.colorScheme.onSurface
  }

  Box(
    modifier = modifier
      .height(height)
      .clip(RoundedCornerShape(8.dp))
      .background(containerColor)
      .border(
        width = 1.dp,
        color = if (isKeyHighlighted) {
          MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
        } else {
          MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        },
        shape = RoundedCornerShape(8.dp),
      )
      .pointerInput(spec, hapticsEnabled) {
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          isLocallyPressed = true
          if (hapticsEnabled) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          }
          var repeatJob: Job? = null
          when (spec) {
            is KeySpec.Hid -> {
              controller.onKeyPress(spec.id, spec.keycode, spec.requiresShift)
              if (spec.repeatable) {
                repeatJob = scope.launch {
                  delay(380L)
                  while (isActive) {
                    controller.onKeyRelease(spec.id, spec.requiresShift)
                    delay(18L)
                    controller.onKeyPress(spec.id, spec.keycode, spec.requiresShift)
                    delay(50L)
                  }
                }
              }
            }
            is KeySpec.Modifier -> controller.onModifierPress(spec.modifierKey)
            is KeySpec.Consumer -> controller.onConsumerPress(spec.usage)
            is KeySpec.SwitchLayer -> Unit
          }

          try {
            val up = waitForUpOrCancellation()
            if (up != null && spec is KeySpec.SwitchLayer) {
              controller.setLayer(spec.target)
            }
          } finally {
            repeatJob?.cancel()
            isLocallyPressed = false
            when (spec) {
              is KeySpec.Hid -> controller.onKeyRelease(spec.id, spec.requiresShift)
              is KeySpec.Modifier -> controller.onModifierRelease(spec.modifierKey)
              is KeySpec.Consumer -> controller.onConsumerRelease()
              is KeySpec.SwitchLayer -> Unit
            }
          }
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    val labelSuffix = when (modifierState) {
      ModifierLatchState.ONE_SHOT -> " *"
      ModifierLatchState.LOCKED -> " ^"
      else -> ""
    }
    Text(
      text = "${spec.label}$labelSuffix",
      fontSize = if (compact) 11.sp else 14.sp,
      fontWeight = if (spec is KeySpec.Modifier || spec is KeySpec.SwitchLayer) {
        FontWeight.SemiBold
      } else {
        FontWeight.Medium
      },
      color = contentColor,
      maxLines = 1,
      overflow = TextOverflow.Clip,
    )
  }
}

private fun charKey(label: String, ch: Char): KeySpec.Hid {
  val stroke = HidKeycodes.forChar(ch) ?: HidKeycodes.KeyStroke(HidKeycodes.KEY_SPACE)
  return KeySpec.Hid(
    id = "sym_${ch.code}",
    label = label,
    keycode = stroke.keycode,
    requiresShift = stroke.requiresShift,
  )
}
