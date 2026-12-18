package io.bluekey.feature.controller

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.bluekey.core.protocol.MouseButtons
import io.bluekey.core.transport.TransportState
import io.bluekey.feature.devices.DevicesSheet
import io.bluekey.feature.devices.DevicesViewModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ControllerScreen(
  viewModel: ControllerViewModel,
  devicesViewModel: DevicesViewModel,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val transportState by viewModel.transportState.collectAsStateWithLifecycle()
  val hostLedState by viewModel.hostLedState.collectAsStateWithLifecycle()
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val keyboardUiState by viewModel.keyboardUiState.collectAsStateWithLifecycle()

  var showDevicesSheet by remember { mutableStateOf(false) }

  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner, viewModel) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> viewModel.onLifecycleVisibilityChanged(true)
        Lifecycle.Event.ON_STOP -> viewModel.onLifecycleVisibilityChanged(false)
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  BoxWithConstraints(
    modifier = modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .systemBarsPadding()
      .padding(horizontal = 8.dp, vertical = 6.dp),
  ) {
    val density = LocalDensity.current
    val isLandscape = maxWidth > maxHeight && maxHeight < 520.dp
    val outerGap = if (isLandscape) 4.dp else 6.dp
    val statusHeight = 44.dp
    val dividerHeight = 40.dp
    val rightColumnOverheadDp =
      if (isLandscape) outerGap.value else statusHeight.value + dividerHeight.value + (outerGap.value * 3f)
    val bounds = remember(maxHeight, isLandscape, rightColumnOverheadDp) {
      computeKeyboardHeightBounds(
        availableHeightDp = maxHeight.value,
        isLandscape = isLandscape,
        rightColumnOverheadDp = rightColumnOverheadDp,
      )
    }
    val committedHeightDp = settings.keyboardHeightDp.coerceIn(bounds.minDp, bounds.maxDp)
    var dragPreviewHeightDp by remember { mutableStateOf<Float?>(null) }
    val displayHeightDp = (dragPreviewHeightDp ?: committedHeightDp).coerceIn(bounds.minDp, bounds.maxDp)
    val currentCommitted by rememberUpdatedState(committedHeightDp)
    val currentBounds by rememberUpdatedState(bounds)
    val onResizeStart: () -> Unit = {
      dragPreviewHeightDp = currentCommitted
    }
    val onResizeDeltaPx: (Float) -> Unit = { dragDeltaPx ->
      val dragDeltaDp = with(density) { dragDeltaPx.toDp().value }
      val base = dragPreviewHeightDp ?: currentCommitted
      dragPreviewHeightDp = (base - dragDeltaDp).coerceIn(currentBounds.minDp, currentBounds.maxDp)
    }
    val onResizeEnd: () -> Unit = {
      val finalDp = dragPreviewHeightDp
      dragPreviewHeightDp = null
      if (finalDp != null) {
        viewModel.setKeyboardHeightDp(finalDp.coerceIn(currentBounds.minDp, currentBounds.maxDp))
      }
    }

    Column(
      modifier = Modifier.fillMaxSize(),
      verticalArrangement = Arrangement.spacedBy(outerGap),
    ) {
      if (isLandscape) {
        Box(
          modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .testTag("landscape_trackpad_container"),
        ) {
          TrackpadSurface(
            processor = viewModel.trackpadProcessor,
            isConnected = transportState is TransportState.Connected,
            hapticsEnabled = settings.hapticsEnabled,
            ergonomicScrollEnabled = settings.ergonomicScrollEnabled,
            ergonomicScrollRegion = settings.ergonomicScrollRegion,
            modifier = Modifier.fillMaxSize(),
          )

          HostStatusPill(
            transportState = transportState,
            capsLockOn = hostLedState.capsLock,
            expandLabel = false,
            onClick = { showDevicesSheet = true },
            modifier = Modifier
              .align(Alignment.TopStart)
              .padding(8.dp)
              .height(34.dp)
              .widthIn(min = 96.dp, max = 188.dp)
              .testTag("landscape_host_pill"),
          )

          Row(
            modifier = Modifier
              .align(Alignment.TopEnd)
              .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
          ) {
            if (settings.showClickBar) {
              LandscapeMouseCluster(
                hapticsEnabled = settings.hapticsEnabled,
                processor = viewModel.trackpadProcessor,
              )
            }

            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              SettingsGearButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(34.dp),
              )
              Surface(
                onClick = viewModel::toggleKeyboardExpanded,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                modifier = Modifier.size(width = 34.dp, height = 26.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = if (settings.keyboardExpanded) ChevronDownIcon else ChevronUpIcon,
                    contentDescription = if (settings.keyboardExpanded) "Hide Keys" else "Show Keys",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }
        }
      } else {
        ControllerStatusBar(
          transportState = transportState,
          capsLockOn = hostLedState.capsLock,
          barHeight = statusHeight,
          onOpenDevices = { showDevicesSheet = true },
          onOpenSettings = onOpenSettings,
        )

        TrackpadSurface(
          processor = viewModel.trackpadProcessor,
          isConnected = transportState is TransportState.Connected,
          hapticsEnabled = settings.hapticsEnabled,
          ergonomicScrollEnabled = settings.ergonomicScrollEnabled,
          ergonomicScrollRegion = settings.ergonomicScrollRegion,
          modifier = Modifier.weight(1f),
        )

        TrackpadDividerBar(
          showClickBar = settings.showClickBar,
          keyboardExpanded = settings.keyboardExpanded,
          hapticsEnabled = settings.hapticsEnabled,
          processor = viewModel.trackpadProcessor,
          onToggleKeyboard = viewModel::toggleKeyboardExpanded,
        )
      }

      ExpandableKeyboardSection(
        visible = settings.keyboardExpanded,
        controller = viewModel.keyboardController,
        uiState = keyboardUiState,
        hostLedState = hostLedState,
        hapticsEnabled = settings.hapticsEnabled,
        committedHeightDp = committedHeightDp,
        displayHeightDp = displayHeightDp,
        onResizeStart = onResizeStart,
        onResizeDeltaPx = onResizeDeltaPx,
        onResizeEnd = onResizeEnd,
      )
    }
  }

  if (showDevicesSheet) {
    DevicesSheet(
      viewModel = devicesViewModel,
      onDismiss = { showDevicesSheet = false },
    )
  }
}

@Composable
private fun ExpandableKeyboardSection(
  visible: Boolean,
  controller: KeyboardStateController,
  uiState: KeyboardUiState,
  hostLedState: io.bluekey.core.protocol.HostLedState,
  hapticsEnabled: Boolean,
  committedHeightDp: Float,
  displayHeightDp: Float,
  onResizeStart: () -> Unit,
  onResizeDeltaPx: (Float) -> Unit,
  onResizeEnd: () -> Unit,
) {
  AnimatedVisibility(
    visible = visible,
    enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
    exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut(),
  ) {
    VirtualKeyboard(
      controller = controller,
      uiState = uiState,
      hostLedState = hostLedState,
      hapticsEnabled = hapticsEnabled,
      committedHeight = committedHeightDp.dp,
      displayHeight = displayHeightDp.dp,
      onResizeStart = onResizeStart,
      onResizeDeltaPx = onResizeDeltaPx,
      onResizeEnd = onResizeEnd,
    )
  }
}

@Composable
private fun HostStatusPill(
  transportState: TransportState,
  capsLockOn: Boolean,
  expandLabel: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val (dotColor, statusLabel) = when (transportState) {
    is TransportState.Connected -> Color(0xFF2E7D32) to transportState.hostName
    is TransportState.Connecting -> Color(0xFFF9A825) to "Connecting..."
    TransportState.Ready -> MaterialTheme.colorScheme.primary to "Tap to connect"
    TransportState.Registering -> Color(0xFFF9A825) to "Starting HID..."
    TransportState.BluetoothOff -> MaterialTheme.colorScheme.error to "Bluetooth Off"
    TransportState.PermissionsRequired -> MaterialTheme.colorScheme.error to "Grant BT Access"
    is TransportState.ProfileUnavailable -> MaterialTheme.colorScheme.error to "HID Unsupported"
    is TransportState.Error -> MaterialTheme.colorScheme.error to "Error"
    TransportState.Unsupported -> MaterialTheme.colorScheme.error to "No Bluetooth"
    TransportState.Idle -> MaterialTheme.colorScheme.outline to "Idle"
  }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
    modifier = modifier
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Box(
        modifier = Modifier
          .size(10.dp)
          .clip(CircleShape)
          .background(dotColor),
      )
      Text(
        text = statusLabel,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = if (expandLabel) Modifier.weight(1f) else Modifier,
      )
      if (capsLockOn) {
        Surface(
          shape = RoundedCornerShape(6.dp),
          color = MaterialTheme.colorScheme.tertiaryContainer,
        ) {
          Text(
            text = "CAPS",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun SettingsGearButton(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
    modifier = modifier,
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = SettingsGearIcon,
        contentDescription = "Settings",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp),
      )
    }
  }
}

@Composable
private fun ControllerStatusBar(
  transportState: TransportState,
  capsLockOn: Boolean,
  barHeight: Dp,
  onOpenDevices: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val buttonHeight = (barHeight - 4.dp).coerceAtLeast(32.dp)

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .height(barHeight),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    HostStatusPill(
      transportState = transportState,
      capsLockOn = capsLockOn,
      expandLabel = true,
      onClick = onOpenDevices,
      modifier = Modifier
        .weight(1f)
        .height(buttonHeight),
    )

    IconButton(
      onClick = onOpenSettings,
      modifier = Modifier.size(buttonHeight),
    ) {
      Icon(
        imageVector = SettingsGearIcon,
        contentDescription = "Settings",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(22.dp),
      )
    }
  }
}

@Composable
private fun LandscapeMouseCluster(
  hapticsEnabled: Boolean,
  processor: TrackpadGestureProcessor,
) {
  val haptics = LocalHapticFeedback.current
  val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
  val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)

  Column(
    modifier = Modifier
      .size(width = 86.dp, height = 64.dp)
      .clip(shape)
      .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f))
      .border(1.5.dp, borderColor, shape)
      .testTag("landscape_mouse_cluster"),
  ) {
    Row(modifier = Modifier.weight(1.05f).fillMaxWidth()) {
      MouseClusterSegment(
        label = "L",
        hapticsEnabled = hapticsEnabled,
        onPressChange = { pressed ->
          if (pressed && hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          processor.setClickBarButton(MouseButtons.LEFT, pressed)
        },
        modifier = Modifier.weight(1f).fillMaxHeight(),
      )
      Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(borderColor))
      MouseClusterSegment(
        label = "R",
        hapticsEnabled = hapticsEnabled,
        onPressChange = { pressed ->
          if (pressed && hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          processor.setClickBarButton(MouseButtons.RIGHT, pressed)
        },
        modifier = Modifier.weight(1f).fillMaxHeight(),
      )
    }
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(borderColor))
    MouseClusterSegment(
      label = "Mid",
      hapticsEnabled = hapticsEnabled,
      onPressChange = { pressed ->
        if (pressed && hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        processor.setClickBarButton(MouseButtons.MIDDLE, pressed)
      },
      modifier = Modifier.weight(0.95f).fillMaxWidth(),
    )
  }
}

@Composable
private fun MouseClusterSegment(
  label: String,
  hapticsEnabled: Boolean,
  onPressChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  var pressed by remember { mutableStateOf(false) }

  Box(
    modifier = modifier
      .background(
        if (pressed) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
      )
      .pointerInput(hapticsEnabled) {
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          pressed = true
          onPressChange(true)
          try {
            waitForUpOrCancellation()
          } finally {
            pressed = false
            onPressChange(false)
          }
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
      color = if (pressed) {
        MaterialTheme.colorScheme.onPrimaryContainer
      } else {
        MaterialTheme.colorScheme.onSurface
      },
    )
  }
}

private val SettingsGearIcon: ImageVector by lazy {
  val teeth = 8
  val outerR = 10.2f
  val innerR = 7.4f
  val holeR = 3.3f
  ImageVector.Builder(
    name = "SettingsGear",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
  ).apply {
    path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
      val step = (2.0 * PI) / teeth
      for (i in 0 until teeth) {
        val base = i * step
        val pts = listOf(
          base - step * 0.24 to innerR,
          base - step * 0.14 to outerR,
          base + step * 0.14 to outerR,
          base + step * 0.24 to innerR,
        )
        pts.forEachIndexed { idx, (ang, r) ->
          val x = 12f + (cos(ang) * r).toFloat()
          val y = 12f + (sin(ang) * r).toFloat()
          if (i == 0 && idx == 0) moveTo(x, y) else lineTo(x, y)
        }
      }
      close()
      // Center hole cutout via EvenOdd fill
      moveTo(12f + holeR, 12f)
      val holeSteps = 20
      for (j in 1..holeSteps) {
        val a = (2.0 * PI * j) / holeSteps
        lineTo(12f + (cos(a) * holeR).toFloat(), 12f + (sin(a) * holeR).toFloat())
      }
      close()
    }
  }.build()
}

private val ChevronDownIcon: ImageVector by lazy {
  ImageVector.Builder("ChevronDown", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black)) {
      moveTo(7.41f, 8.59f)
      lineTo(12f, 13.17f)
      lineTo(16.59f, 8.59f)
      lineTo(18f, 10f)
      lineTo(12f, 16f)
      lineTo(6f, 10f)
      close()
    }
  }.build()
}

private val ChevronUpIcon: ImageVector by lazy {
  ImageVector.Builder("ChevronUp", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black)) {
      moveTo(7.41f, 15.41f)
      lineTo(12f, 10.83f)
      lineTo(16.59f, 15.41f)
      lineTo(18f, 14f)
      lineTo(12f, 8f)
      lineTo(6f, 14f)
      close()
    }
  }.build()
}

internal data class KeyboardHeightBounds(
  val minDp: Float,
  val maxDp: Float,
)

internal fun computeKeyboardHeightBounds(
  availableHeightDp: Float,
  isLandscape: Boolean,
  rightColumnOverheadDp: Float,
): KeyboardHeightBounds {
  val roomAfterChrome = (availableHeightDp - rightColumnOverheadDp).coerceAtLeast(96f)
  val targetMinTrackpad = if (isLandscape) 90f else 110f
  val minTrackpadDp = minOf(targetMinTrackpad, roomAfterChrome * 0.30f)
  val maxKeyboardDp = (roomAfterChrome - minTrackpadDp).coerceAtLeast(96f)
  val preferredMinDp = if (isLandscape) 124f else 164f
  val minKeyboardDp = minOf(preferredMinDp, maxKeyboardDp)
  return KeyboardHeightBounds(minDp = minKeyboardDp, maxDp = maxKeyboardDp)
}
