package io.bluekey.feature.controller

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.bluekey.core.protocol.ConsumerUsage
import io.bluekey.core.protocol.HidKeycodes
import io.bluekey.core.protocol.HostLedState
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class KeyIcon {
  ARROW_LEFT,
  ARROW_DOWN,
  ARROW_UP,
  ARROW_RIGHT,
}

private object ArrowIcons {
  val Left: ImageVector by lazy {
    arrowVector("ArrowLeft") {
      moveTo(20f, 11f)
      horizontalLineTo(7.83f)
      lineToRelative(5.59f, -5.59f)
      lineTo(12f, 4f)
      lineToRelative(-8f, 8f)
      lineToRelative(8f, 8f)
      lineToRelative(1.41f, -1.41f)
      lineTo(7.83f, 13f)
      horizontalLineTo(20f)
      verticalLineToRelative(-2f)
      close()
    }
  }

  val Right: ImageVector by lazy {
    arrowVector("ArrowRight") {
      moveTo(12f, 4f)
      lineToRelative(-1.41f, 1.41f)
      lineTo(16.17f, 11f)
      horizontalLineTo(4f)
      verticalLineToRelative(2f)
      horizontalLineToRelative(12.17f)
      lineToRelative(-5.58f, 5.59f)
      lineTo(12f, 20f)
      lineToRelative(8f, -8f)
      close()
    }
  }

  val Up: ImageVector by lazy {
    arrowVector("ArrowUp") {
      moveTo(4f, 12f)
      lineToRelative(1.41f, 1.41f)
      lineTo(11f, 7.83f)
      verticalLineTo(20f)
      horizontalLineToRelative(2f)
      verticalLineTo(7.83f)
      lineToRelative(5.58f, 5.59f)
      lineTo(20f, 12f)
      lineToRelative(-8f, -8f)
      lineToRelative(-8f, 8f)
      close()
    }
  }

  val Down: ImageVector by lazy {
    arrowVector("ArrowDown") {
      moveTo(20f, 12f)
      lineToRelative(-1.41f, -1.41f)
      lineTo(13f, 16.17f)
      verticalLineTo(4f)
      horizontalLineToRelative(-2f)
      verticalLineToRelative(12.17f)
      lineToRelative(-5.58f, -5.59f)
      lineTo(4f, 12f)
      lineToRelative(8f, 8f)
      lineToRelative(8f, -8f)
      close()
    }
  }

  fun forKey(icon: KeyIcon): ImageVector =
    when (icon) {
      KeyIcon.ARROW_LEFT -> Left
      KeyIcon.ARROW_DOWN -> Down
      KeyIcon.ARROW_UP -> Up
      KeyIcon.ARROW_RIGHT -> Right
    }

  private fun arrowVector(
    name: String,
    block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
  ): ImageVector =
    ImageVector.Builder(
      name = name,
      defaultWidth = 24.dp,
      defaultHeight = 24.dp,
      viewportWidth = 24f,
      viewportHeight = 24f,
    ).apply {
      path(fill = SolidColor(Color.Black)) { block() }
    }.build()
}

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
    val isSpacebar: Boolean = false,
    val icon: KeyIcon? = null,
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
  committedHeight: Dp = 264.dp,
  displayHeight: Dp = committedHeight,
  onResizeStart: () -> Unit = {},
  onResizeDeltaPx: (Float) -> Unit = {},
  onResizeEnd: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  DisposableEffect(controller) {
    onDispose { controller.releaseAll() }
  }

  val currentOnResizeStart by rememberUpdatedState(onResizeStart)
  val currentOnResizeDelta by rememberUpdatedState(onResizeDeltaPx)
  val currentOnResizeEnd by rememberUpdatedState(onResizeEnd)
  val shiftActive = uiState.isShiftActive()
  val compactHeight = committedHeight < 205.dp
  val rowGap = if (compactHeight) 3.dp else 5.dp
  val handleHeight = 16.dp
  val committedGridHeight = (committedHeight - handleHeight).coerceAtLeast(80.dp)
  val displayGridHeight = (displayHeight - handleHeight).coerceAtLeast(80.dp)
  val previewScaleY = (displayGridHeight.value / committedGridHeight.value).coerceAtLeast(0.25f)
  val approxRowDp = ((committedGridHeight - 8.dp).value / 6f).coerceAtLeast(18f)
  val sizing = remember(committedHeight) {
    KeySizing(
      regularFont = (approxRowDp * 0.36f).coerceIn(9f, 15f).sp,
      compactFont = (approxRowDp * 0.31f).coerceIn(8.5f, 12.5f).sp,
      iconSize = (approxRowDp * 0.56f).coerceIn(12f, 20f).dp,
    )
  }

  Column(
    modifier = modifier
      .fillMaxWidth()
      .height(displayHeight)
      .clip(RoundedCornerShape(16.dp))
      .background(MaterialTheme.colorScheme.surfaceContainer),
  ) {
    // Upper-edge drag handle: stretches pixels on GPU during drag and rebuilds crisp keys on lift.
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(handleHeight)
        .testTag("keyboard_resize_handle")
        .pointerInput(Unit) {
          detectVerticalDragGestures(
            onDragStart = { currentOnResizeStart() },
            onDragEnd = { currentOnResizeEnd() },
            onDragCancel = { currentOnResizeEnd() },
          ) { change, dragAmount ->
            change.consume()
            currentOnResizeDelta(dragAmount)
          }
        },
      contentAlignment = Alignment.Center,
    ) {
      Box(
        modifier = Modifier
          .width(40.dp)
          .height(4.dp)
          .clip(CircleShape)
          .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)),
      )
    }

    Box(
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f)
        .clipToBounds(),
      contentAlignment = Alignment.BottomCenter,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .requiredHeight(committedGridHeight)
          .graphicsLayer {
            scaleY = previewScaleY
            transformOrigin = TransformOrigin(0.5f, 1f)
          }
          .padding(start = 4.dp, end = 4.dp, bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(rowGap),
      ) {
        when (uiState.layer) {
          KeyboardLayer.ALPHA -> {
            PcUtilityRow(controller, uiState, hapticsEnabled, sizing)
            NumberRow(shiftActive, controller, uiState, hapticsEnabled, sizing)
            AlphaRows(shiftActive, controller, uiState, hostLedState, hapticsEnabled, sizing)
          }
          KeyboardLayer.SYMBOLS -> {
            PcUtilityRow(controller, uiState, hapticsEnabled, sizing)
            SymbolRows(controller, uiState, hapticsEnabled, sizing)
          }
          KeyboardLayer.FN_MEDIA -> {
            FnAndMediaRows(controller, uiState, hostLedState, hapticsEnabled, sizing)
          }
        }
      }
    }
  }
}

private data class KeySizing(
  val regularFont: TextUnit,
  val compactFont: TextUnit,
  val iconSize: Dp,
)

@Composable
private fun ColumnScope.PcUtilityRow(
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hapticsEnabled: Boolean,
  sizing: KeySizing,
) {
  val specs = remember {
    listOf(
      KeySpec.Hid("esc", "Esc", HidKeycodes.KEY_ESCAPE, weight = 1f),
      KeySpec.Hid("tab", "Tab", HidKeycodes.KEY_TAB, weight = 1f),
      KeySpec.Modifier("ctrl", "Ctrl", ModifierKey.CTRL, weight = 1.05f),
      KeySpec.Modifier("alt", "Alt", ModifierKey.ALT, weight = 0.95f),
      KeySpec.Modifier("win", "Win", ModifierKey.SUPER, weight = 0.95f),
      KeySpec.SwitchLayer("fn", "Fn", KeyboardLayer.FN_MEDIA, weight = 0.9f),
      KeySpec.Hid("left", "Left", HidKeycodes.KEY_LEFT_ARROW, repeatable = true, icon = KeyIcon.ARROW_LEFT, weight = 0.85f),
      KeySpec.Hid("down", "Down", HidKeycodes.KEY_DOWN_ARROW, repeatable = true, icon = KeyIcon.ARROW_DOWN, weight = 0.85f),
      KeySpec.Hid("up", "Up", HidKeycodes.KEY_UP_ARROW, repeatable = true, icon = KeyIcon.ARROW_UP, weight = 0.85f),
      KeySpec.Hid("right", "Right", HidKeycodes.KEY_RIGHT_ARROW, repeatable = true, icon = KeyIcon.ARROW_RIGHT, weight = 0.85f),
    )
  }
  KeyRow(
    specs = specs,
    controller = controller,
    uiState = uiState,
    hapticsEnabled = hapticsEnabled,
    sizing = sizing,
    compact = true,
    modifier = Modifier.weight(0.85f),
  )
}

@Composable
private fun ColumnScope.NumberRow(
  shiftActive: Boolean,
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hapticsEnabled: Boolean,
  sizing: KeySizing,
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
  KeyRow(
    specs = specs,
    controller = controller,
    uiState = uiState,
    hapticsEnabled = hapticsEnabled,
    sizing = sizing,
    compact = true,
    modifier = Modifier.weight(0.85f),
  )
}

@Composable
private fun ColumnScope.AlphaRows(
  shiftActive: Boolean,
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hostLedState: HostLedState,
  hapticsEnabled: Boolean,
  sizing: KeySizing,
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
      KeySpec.Hid("space", "SPACE", HidKeycodes.KEY_SPACE, isSpacebar = true, weight = 4.2f),
      KeySpec.Hid("dot", if (shiftActive) ">" else ".", HidKeycodes.KEY_PERIOD, weight = 0.9f),
      KeySpec.Hid("slash", if (shiftActive) "?" else "/", HidKeycodes.KEY_SLASH, weight = 0.9f),
      KeySpec.Hid("enter", "Enter", HidKeycodes.KEY_ENTER, repeatable = true, weight = 1.6f),
    )
  }

  KeyRow(row1, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
  KeyRow(row2, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
  KeyRow(row3, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
  KeyRow(row4, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
}

@Composable
private fun ColumnScope.SymbolRows(
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hapticsEnabled: Boolean,
  sizing: KeySizing,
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
      KeySpec.Hid("space_sym", "SPACE", HidKeycodes.KEY_SPACE, isSpacebar = true, weight = 3.6f),
      KeySpec.Hid("end", "End", HidKeycodes.KEY_END, weight = 1.2f),
      KeySpec.Hid("bksp_sym", "Bksp", HidKeycodes.KEY_BACKSPACE, repeatable = true, weight = 1.4f),
      KeySpec.Hid("enter_sym", "Enter", HidKeycodes.KEY_ENTER, repeatable = true, weight = 1.5f),
    )
  }

  KeyRow(row1, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
  KeyRow(row2, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
  KeyRow(row3, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
  KeyRow(row4, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
}

@Composable
private fun ColumnScope.FnAndMediaRows(
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hostLedState: HostLedState,
  hapticsEnabled: Boolean,
  sizing: KeySizing,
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

  KeyRow(mediaRow, controller, uiState, hapticsEnabled, sizing, compact = true, modifier = Modifier.weight(1f))
  KeyRow(fnRow1, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
  KeyRow(fnRow2, controller, uiState, hapticsEnabled, sizing, modifier = Modifier.weight(1f))
  KeyRow(navRow, controller, uiState, hapticsEnabled, sizing, compact = true, modifier = Modifier.weight(1f))
  KeyRow(bottomRow, controller, uiState, hapticsEnabled, sizing, compact = true, modifier = Modifier.weight(1f))
}

@Composable
private fun KeyRow(
  specs: List<KeySpec>,
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hapticsEnabled: Boolean,
  sizing: KeySizing,
  compact: Boolean = false,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    specs.forEach { spec ->
      KeyButton(
        spec = spec,
        controller = controller,
        uiState = uiState,
        hapticsEnabled = hapticsEnabled,
        sizing = sizing,
        compact = compact,
        modifier = Modifier
          .weight(spec.weight)
          .fillMaxHeight(),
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
  sizing: KeySizing,
  compact: Boolean,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val haptics = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  var isLocallyPressed by remember { mutableStateOf(false) }
  var isSpaceScrubbing by remember { mutableStateOf(false) }

  val spaceTapQueue = remember(spec.id) {
    if (spec is KeySpec.Hid && spec.isSpacebar) Channel<Pair<String, Int>>(Channel.UNLIMITED) else null
  }
  if (spaceTapQueue != null) {
    LaunchedEffect(spaceTapQueue, controller) {
      for ((tapId, keycode) in spaceTapQueue) {
        controller.onKeyPress(tapId, keycode, requiresShift = false)
        delay(16L)
        controller.onKeyRelease(tapId, requiresShift = false)
        delay(12L)
      }
    }
  }

  val modifierState = (spec as? KeySpec.Modifier)?.let { uiState.modifierStates[it.modifierKey] }
  val isModifierHeld = (spec as? KeySpec.Modifier)?.let { it.modifierKey in uiState.heldModifiers } == true
  val isKeyHighlighted = isLocallyPressed ||
    isSpaceScrubbing ||
    spec.id in uiState.pressedKeyIds ||
    isModifierHeld ||
    modifierState == ModifierLatchState.ONE_SHOT ||
    modifierState == ModifierLatchState.LOCKED

  val containerColor = when {
    modifierState == ModifierLatchState.LOCKED || isModifierHeld -> MaterialTheme.colorScheme.primary
    modifierState == ModifierLatchState.ONE_SHOT -> MaterialTheme.colorScheme.primaryContainer
    isSpaceScrubbing || isLocallyPressed -> MaterialTheme.colorScheme.primaryContainer
    spec is KeySpec.SwitchLayer || spec is KeySpec.Modifier -> MaterialTheme.colorScheme.surfaceContainerHighest
    else -> MaterialTheme.colorScheme.surfaceContainerHigh
  }

  val contentColor = when {
    modifierState == ModifierLatchState.LOCKED || isModifierHeld -> MaterialTheme.colorScheme.onPrimary
    modifierState == ModifierLatchState.ONE_SHOT || isSpaceScrubbing || isLocallyPressed ->
      MaterialTheme.colorScheme.onPrimaryContainer
    else -> MaterialTheme.colorScheme.onSurface
  }

  Box(
    modifier = modifier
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
        if (spec is KeySpec.Hid && spec.isSpacebar) {
          val hidSpec = spec
          val activationSlopPx = with(density) { 10.dp.toPx() }
          val stepPx = with(density) { 14.dp.toPx() }
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val scrubber = SpacebarScrubber(activationSlopPx = activationSlopPx, stepPx = stepPx)
            scrubber.onDown(down.position.x)
            isLocallyPressed = true
            isSpaceScrubbing = false
            if (hapticsEnabled) {
              haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            var cancelled = false
            while (true) {
              val event = awaitPointerEvent()
              val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
              if (change == null) break
              if (!change.pressed) {
                if (change.isConsumed && !change.changedToUpIgnoreConsumed()) {
                  cancelled = true
                }
                change.consume()
                break
              }
              val arrows = scrubber.onMove(change.position.x)
              if (scrubber.isScrubbing && !isSpaceScrubbing) {
                isSpaceScrubbing = true
              }
              if (arrows.isNotEmpty()) {
                if (hapticsEnabled) {
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                arrows.forEach { arrowCode ->
                  spaceTapQueue?.trySend("space_scrub" to arrowCode)
                }
              }
              change.consume()
            }
            val didScrub = scrubber.isScrubbing
            isLocallyPressed = false
            isSpaceScrubbing = false
            if (!didScrub && !cancelled) {
              spaceTapQueue?.trySend(hidSpec.id to hidSpec.keycode)
            }
          }
        } else {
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
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    val iconType = (spec as? KeySpec.Hid)?.icon
    if (iconType != null) {
      Icon(
        imageVector = ArrowIcons.forKey(iconType),
        contentDescription = spec.label,
        tint = contentColor,
        modifier = Modifier.size(sizing.iconSize),
      )
    } else {
      val labelSuffix = when (modifierState) {
        ModifierLatchState.ONE_SHOT -> " *"
        ModifierLatchState.LOCKED -> " ^"
        else -> ""
      }
      val displayText = if (isSpaceScrubbing) "<  Cursor  >" else "${spec.label}$labelSuffix"
      Text(
        text = displayText,
        fontSize = if (compact) sizing.compactFont else sizing.regularFont,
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
