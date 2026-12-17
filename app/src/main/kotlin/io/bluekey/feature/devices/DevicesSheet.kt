package io.bluekey.feature.devices

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.bluekey.core.bluetooth.BluetoothDeviceItem
import io.bluekey.core.permissions.BluetoothPermissionHelper
import io.bluekey.core.transport.HidDiagnostics
import io.bluekey.core.transport.TransportState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesSheet(
  viewModel: DevicesViewModel,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  val isBtEnabled by viewModel.isBluetoothEnabled.collectAsStateWithLifecycle()
  val isDiscoverable by viewModel.isDiscoverable.collectAsStateWithLifecycle()
  val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
  val bondedDevices by viewModel.bondedDevices.collectAsStateWithLifecycle()
  val discoveredDevices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
  val transportState by viewModel.transportState.collectAsStateWithLifecycle()
  val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()

  val hasBtPermissions = BluetoothPermissionHelper.hasBluetoothPermissions(context)

  val permissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions(),
  ) {
    viewModel.refresh()
  }

  val enableBtLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult(),
  ) {
    viewModel.refresh()
  }

  val discoverableLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult(),
  ) {
    viewModel.refresh()
  }

  DisposableEffect(viewModel) {
    viewModel.refresh()
    onDispose { viewModel.stopDiscovery() }
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = "Connect PC Host",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
      )

      if (!hasBtPermissions) {
        AlertBanner(
          title = "Bluetooth Permissions Required",
          body = "Bluekey needs Nearby Devices access to register as a wireless keyboard & trackpad.",
          actionLabel = "Grant Access",
          onAction = {
            permissionLauncher.launch(BluetoothPermissionHelper.allInitialPromptPermissions())
          },
        )
      } else if (!isBtEnabled) {
        AlertBanner(
          title = "Bluetooth Is Off",
          body = "Turn on Bluetooth to connect to your PC.",
          actionLabel = "Enable Bluetooth",
          onAction = {
            if (BluetoothPermissionHelper.hasConnectPermission(context)) {
              enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }
          },
        )
      }

      if (diagnostics.descriptorRefreshNeeded) {
        AlertBanner(
          title = "HID Profile Updated",
          body = "If your PC does not respond to clicks or scroll after an update, Forget Bluekey on your PC and pair again once.",
          actionLabel = null,
          onAction = {},
        )
      }

      if (transportState is TransportState.ProfileUnavailable) {
        AlertBanner(
          title = "HID Profile Unavailable",
          body = (transportState as TransportState.ProfileUnavailable).reason,
          actionLabel = "Retry",
          onAction = { viewModel.refresh() },
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = {
            if (!hasBtPermissions) {
              permissionLauncher.launch(BluetoothPermissionHelper.allInitialPromptPermissions())
            } else if (BluetoothPermissionHelper.hasAdvertisePermission(context)) {
              val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
              }
              discoverableLauncher.launch(intent)
            }
          },
          enabled = isBtEnabled || !hasBtPermissions,
          modifier = Modifier.weight(1f),
        ) {
          Text(if (isDiscoverable) "Discoverable (On)" else "Make Discoverable")
        }

        OutlinedButton(
          onClick = {
            if (!hasBtPermissions) {
              permissionLauncher.launch(BluetoothPermissionHelper.allInitialPromptPermissions())
            } else if (isScanning) {
              viewModel.stopDiscovery()
            } else {
              viewModel.startDiscovery()
            }
          },
          enabled = isBtEnabled || !hasBtPermissions,
          modifier = Modifier.weight(1f),
        ) {
          Text(if (isScanning) "Stop Scan" else "Scan Nearby PCs")
        }
      }

      LazyColumn(
        modifier = Modifier
          .fillMaxWidth()
          .height(280.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        item {
          Text(
            text = "Paired Devices (Pair from PC Bluetooth Settings if empty)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (bondedDevices.isEmpty()) {
          item {
            Text(
              text = "No paired devices yet. Tap 'Make Discoverable', then add this phone in your PC's Bluetooth settings.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(vertical = 4.dp),
            )
          }
        } else {
          items(bondedDevices, key = { "bonded_${it.address}" }) { device ->
            val isConnected =
              transportState is TransportState.Connected &&
                (transportState as TransportState.Connected).hostAddress == device.address
            val isConnecting =
              transportState is TransportState.Connecting &&
                (transportState as TransportState.Connecting).hostAddress == device.address
            DeviceRow(
              device = device,
              isPc = viewModel.isLikelyPc(device.majorDeviceClass),
              isConnected = isConnected,
              isConnecting = isConnecting,
              actionLabel = when {
                isConnected -> "Disconnect"
                isConnecting -> "Cancel"
                else -> "Connect"
              },
              onClick = {
                if (isConnected || isConnecting) {
                  viewModel.disconnectHost()
                } else {
                  viewModel.connectToHost(device.address)
                }
              },
            )
          }
        }

        if (discoveredDevices.isNotEmpty() || isScanning) {
          item {
            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = if (isScanning) "Scanning Nearby Devices..." else "Nearby Unpaired Devices",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          items(discoveredDevices, key = { "scan_${it.address}" }) { device ->
            DeviceRow(
              device = device,
              isPc = viewModel.isLikelyPc(device.majorDeviceClass),
              isConnected = false,
              isConnecting = false,
              actionLabel = "Pair",
              onClick = { viewModel.pairDevice(device.address) },
            )
          }
        }
      }

      DiagnosticsFooter(diagnostics)
    }
  }
}

@Composable
private fun DeviceRow(
  device: BluetoothDeviceItem,
  isPc: Boolean,
  isConnected: Boolean,
  isConnecting: Boolean,
  actionLabel: String,
  onClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .background(
        if (isConnected) {
          MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
          MaterialTheme.colorScheme.surfaceContainerLow
        },
        RoundedCornerShape(12.dp),
      )
      .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = device.name + if (isPc) " (PC)" else "",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
      )
      Text(
        text = when {
          isConnected -> "${device.address} • Connected"
          isConnecting -> "${device.address} • Connecting..."
          else -> device.address
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (isConnected) {
      OutlinedButton(onClick = onClick) { Text(actionLabel) }
    } else {
      Button(onClick = onClick) { Text(actionLabel) }
    }
  }
}

@Composable
private fun AlertBanner(
  title: String,
  body: String,
  actionLabel: String?,
  onAction: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
    ),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onErrorContainer,
        )
        Text(
          text = body,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
        )
      }
      if (actionLabel != null) {
        TextButton(onClick = onAction) {
          Text(actionLabel)
        }
      }
    }
  }
}

@Composable
private fun DiagnosticsFooter(diagnostics: HidDiagnostics) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp))
      .padding(10.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Text(
      text = "HID Diagnostics: ${diagnostics.statusMessage}",
      style = MaterialTheme.typography.labelMedium,
      fontWeight = FontWeight.Medium,
    )
    Text(
      text = "BT=${diagnostics.bluetoothEnabled} • Proxy=${diagnostics.proxyBound} • " +
        "SDP=${diagnostics.appRegistered} • Proto=${diagnostics.protocolMode}",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
