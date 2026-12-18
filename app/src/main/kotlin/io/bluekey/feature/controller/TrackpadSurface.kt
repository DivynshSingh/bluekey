package io.bluekey.feature.controller

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.bluekey.core.protocol.MouseButtons
import io.bluekey.data.ErgonomicScrollRegion

@Composable
fun TrackpadSurface(
  processor: TrackpadGestureProcessor,
  isConnected: Boolean,
  hapticsEnabled: Boolean,
  ergonomicScrollEnabled: Boolean = false,
  ergonomicScrollRegion: ErgonomicScrollRegion = ErgonomicScrollRegion.RIGHT_EDGE,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val haptics = LocalHapticFeedback.current
  val activePoints = remember { mutableStateListOf<Offset>() }
  var surfaceSize by remember { mutableStateOf(IntSize.Zero) }
  var ergonomicActiveNow by remember { mutableStateOf(false) }

  // Keep touch slop density-scaled cleanly
  val tapSlopPx = with(density) { 10.dp.toPx() }
  val pinchSlopPx = with(density) { 9.dp.toPx() }
  val pinchStepPx = with(density) { 10.dp.toPx() }
  LaunchedEffect(processor, tapSlopPx, pinchSlopPx, pinchStepPx) {
    processor.config = processor.config.copy(
      tapSlopPx = tapSlopPx,
      pinchSlopPx = pinchSlopPx,
      pinchPixelsPerStep = pinchStepPx,
    )
  }

  val borderColor =
    if (isConnected) {
      MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
      MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }
  val bgColor = MaterialTheme.colorScheme.surfaceContainerLow
  val glowColor = MaterialTheme.colorScheme.primary

  Box(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .clipToBounds()
      .background(bgColor)
      .border(1.dp, borderColor, RoundedCornerShape(16.dp))
      .onSizeChanged { surfaceSize = it }
      .pointerInput(processor, hapticsEnabled) {
        awaitPointerEventScope {
          while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed && !it.isConsumed }
            activePoints.clear()
            pressed.forEach { activePoints.add(it.position) }

            val mapped = pressed.map { change ->
              TrackpadPointer(
                id = change.id.value,
                x = change.position.x,
                y = change.position.y,
              )
            }
            val wasDragLock = (processor.currentButtonsMask and MouseButtons.LEFT) != 0
            processor.onPointerFrame(
              pointers = mapped,
              uptimeMillis = event.changes.firstOrNull()?.uptimeMillis ?: System.currentTimeMillis(),
              surfaceWidthPx = surfaceSize.width.toFloat(),
              surfaceHeightPx = surfaceSize.height.toFloat(),
            )
            ergonomicActiveNow = processor.ergonomicScrollActive
            val isDragLockNow = (processor.currentButtonsMask and MouseButtons.LEFT) != 0
            if (!wasDragLock && isDragLockNow && hapticsEnabled) {
              haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            event.changes.forEach { it.consume() }
          }
        }
      },
  ) {
    // Subtle corner grid dots + ergonomic scroll region strip + active finger glow
    Canvas(modifier = Modifier.fillMaxSize()) {
      if (ergonomicScrollEnabled) {
        val fraction = processor.config.ergonomicScrollFraction.coerceIn(0.08f, 0.45f)
        val stripAlpha = if (ergonomicActiveNow) 0.20f else 0.09f
        val (topLeft, rectSize) = when (ergonomicScrollRegion) {
          ErgonomicScrollRegion.RIGHT_EDGE ->
            Offset(size.width * (1f - fraction), 0f) to Size(size.width * fraction, size.height)
          ErgonomicScrollRegion.LEFT_EDGE ->
            Offset.Zero to Size(size.width * fraction, size.height)
          ErgonomicScrollRegion.TOP_EDGE ->
            Offset.Zero to Size(size.width, size.height * fraction)
          ErgonomicScrollRegion.BOTTOM_EDGE ->
            Offset(0f, size.height * (1f - fraction)) to Size(size.width, size.height * fraction)
        }
        drawRect(
          color = glowColor.copy(alpha = stripAlpha),
          topLeft = topLeft,
          size = rectSize,
        )
      }

      val dotColor = borderColor.copy(alpha = 0.35f)
      val step = 28.dp.toPx()
      var y = step
      while (y < size.height - step / 2f) {
        var x = step
        while (x < size.width - step / 2f) {
          drawCircle(color = dotColor, radius = 1.2.dp.toPx(), center = Offset(x, y))
          x += step
        }
        y += step
      }

      activePoints.forEach { point ->
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(glowColor.copy(alpha = 0.28f), Color.Transparent),
            center = point,
            radius = 56.dp.toPx(),
          ),
          radius = 56.dp.toPx(),
          center = point,
        )
        drawCircle(
          color = glowColor.copy(alpha = 0.55f),
          radius = 12.dp.toPx(),
          center = point,
        )
      }
    }

    if (activePoints.isEmpty()) {
      Column(
        modifier = Modifier
          .align(Alignment.Center)
          .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = if (isConnected) "TRACKPAD" else "PAIR & CONNECT A PC TO CONTROL",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold,
          letterSpacing = 1.2.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
          textAlign = TextAlign.Center,
        )
        Text(
          text = if (ergonomicScrollEnabled) {
            "1F Move/Tap • 2F Scroll/Pinch/Right • ${ergonomicScrollRegion.label} Scroll"
          } else {
            "1F Move / Tap Click • 2F Scroll / Pinch / Right • 3F Mid"
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
          textAlign = TextAlign.Center,
        )
      }
    }
  }
}

@Composable
fun TrackpadDividerBar(
  showClickBar: Boolean,
  keyboardExpanded: Boolean,
  hapticsEnabled: Boolean,
  processor: TrackpadGestureProcessor,
  onToggleKeyboard: () -> Unit,
  compact: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val haptics = LocalHapticFeedback.current
  val barHeight = if (compact) 34.dp else 40.dp
  val buttonHeight = if (compact) 30.dp else 36.dp

  Row(
    modifier = modifier
      .fillMaxWidth()
      .height(barHeight),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (showClickBar) {
      TrackpadClickButton(
        label = "Left",
        modifier = Modifier.weight(1.4f).height(buttonHeight),
        onPressChange = { pressed ->
          if (pressed && hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          processor.setClickBarButton(MouseButtons.LEFT, pressed)
        },
      )
      TrackpadClickButton(
        label = "Mid",
        modifier = Modifier.weight(0.8f).height(buttonHeight),
        onPressChange = { pressed ->
          if (pressed && hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          processor.setClickBarButton(MouseButtons.MIDDLE, pressed)
        },
      )
      TrackpadClickButton(
        label = "Right",
        modifier = Modifier.weight(1.4f).height(buttonHeight),
        onPressChange = { pressed ->
          if (pressed && hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          processor.setClickBarButton(MouseButtons.RIGHT, pressed)
        },
      )
    } else {
      Box(modifier = Modifier.weight(1f))
    }

    KeyboardToggleButton(
      keyboardExpanded = keyboardExpanded,
      hapticsEnabled = hapticsEnabled,
      onToggleKeyboard = onToggleKeyboard,
      modifier = Modifier.height(buttonHeight),
    )
  }
}

@Composable
internal fun KeyboardToggleButton(
  keyboardExpanded: Boolean,
  hapticsEnabled: Boolean,
  onToggleKeyboard: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val haptics = LocalHapticFeedback.current
  Surface(
    onClick = {
      if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
      onToggleKeyboard()
    },
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.secondaryContainer,
    modifier = modifier,
  ) {
    Box(
      modifier = Modifier.padding(horizontal = 12.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = if (keyboardExpanded) "Hide Keys v" else "Show Keys ^",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        maxLines = 1,
      )
    }
  }
}

@Composable
internal fun TrackpadClickButton(
  label: String,
  onPressChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  var isPressed by remember { mutableStateOf(false) }

  Box(
    modifier = modifier
      .clip(RoundedCornerShape(10.dp))
      .background(
        if (isPressed) {
          MaterialTheme.colorScheme.primaryContainer
        } else {
          MaterialTheme.colorScheme.surfaceContainerHigh
        },
      )
      .border(
        width = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(10.dp),
      )
      .pointerInput(Unit) {
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          isPressed = true
          onPressChange(true)
          try {
            waitForUpOrCancellation()
          } finally {
            isPressed = false
            onPressChange(false)
          }
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      fontWeight = FontWeight.Medium,
      color = if (isPressed) {
        MaterialTheme.colorScheme.onPrimaryContainer
      } else {
        MaterialTheme.colorScheme.onSurfaceVariant
      },
    )
  }
}
