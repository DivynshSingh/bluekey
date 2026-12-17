package io.bluekey.feature.controller

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.bluekey.core.transport.TransportState
import io.bluekey.feature.devices.DevicesSheet
import io.bluekey.feature.devices.DevicesViewModel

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

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .systemBarsPadding()
      .padding(horizontal = 8.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    ControllerStatusBar(
      transportState = transportState,
      capsLockOn = hostLedState.capsLock,
      onOpenDevices = { showDevicesSheet = true },
      onOpenSettings = onOpenSettings,
    )

    // Upper trackpad automatically fills available height (expands full-screen when keyboard hidden).
    TrackpadSurface(
      processor = viewModel.trackpadProcessor,
      isConnected = transportState is TransportState.Connected,
      hapticsEnabled = settings.hapticsEnabled,
      modifier = Modifier.weight(1f),
    )

    TrackpadDividerBar(
      showClickBar = settings.showClickBar,
      keyboardExpanded = settings.keyboardExpanded,
      hapticsEnabled = settings.hapticsEnabled,
      processor = viewModel.trackpadProcessor,
      onToggleKeyboard = viewModel::toggleKeyboardExpanded,
    )

    AnimatedVisibility(
      visible = settings.keyboardExpanded,
      enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
      exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut(),
    ) {
      VirtualKeyboard(
        controller = viewModel.keyboardController,
        uiState = keyboardUiState,
        hostLedState = hostLedState,
        hapticsEnabled = settings.hapticsEnabled,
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
private fun ControllerStatusBar(
  transportState: TransportState,
  capsLockOn: Boolean,
  onOpenDevices: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val (dotColor, statusLabel) = when (transportState) {
    is TransportState.Connected -> Color(0xFF2E7D32) to transportState.hostName
    is TransportState.Connecting -> Color(0xFFF9A825) to "Connecting..."
    TransportState.Ready -> MaterialTheme.colorScheme.primary to "Ready (Tap to connect)"
    TransportState.Registering -> Color(0xFFF9A825) to "Starting HID..."
    TransportState.BluetoothOff -> MaterialTheme.colorScheme.error to "Bluetooth Off"
    TransportState.PermissionsRequired -> MaterialTheme.colorScheme.error to "Grant BT Access"
    is TransportState.ProfileUnavailable -> MaterialTheme.colorScheme.error to "HID Unsupported"
    is TransportState.Error -> MaterialTheme.colorScheme.error to "Error"
    TransportState.Unsupported -> MaterialTheme.colorScheme.error to "No Bluetooth"
    TransportState.Idle -> MaterialTheme.colorScheme.outline to "Idle"
  }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .height(44.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      modifier = Modifier
        .weight(1f)
        .height(40.dp)
        .clip(RoundedCornerShape(12.dp))
        .clickable(onClick = onOpenDevices),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 12.dp),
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
          modifier = Modifier.weight(1f),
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

    OutlinedButton(
      onClick = onOpenDevices,
      shape = RoundedCornerShape(12.dp),
      modifier = Modifier.height(40.dp),
    ) {
      Text("PC", style = MaterialTheme.typography.labelLarge)
    }

    TextButton(
      onClick = onOpenSettings,
      modifier = Modifier.height(40.dp),
    ) {
      Text("Settings", style = MaterialTheme.typography.labelLarge)
    }
  }
}
