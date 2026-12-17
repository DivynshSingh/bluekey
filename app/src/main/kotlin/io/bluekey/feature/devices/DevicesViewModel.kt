package io.bluekey.feature.devices

import android.bluetooth.BluetoothClass
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.bluekey.core.bluetooth.BluetoothDeviceItem
import io.bluekey.core.bluetooth.BluetoothDeviceRegistry
import io.bluekey.core.transport.HidDiagnostics
import io.bluekey.core.transport.TransportState
import io.bluekey.service.SessionCoordinator
import kotlinx.coroutines.flow.StateFlow

class DevicesViewModel(
  private val coordinator: SessionCoordinator,
) : ViewModel() {

  private val registry: BluetoothDeviceRegistry = coordinator.deviceRegistry

  val isBluetoothEnabled: StateFlow<Boolean> = registry.isEnabled
  val isDiscoverable: StateFlow<Boolean> = registry.isDiscoverable
  val isScanning: StateFlow<Boolean> = registry.isScanning
  val bondedDevices: StateFlow<List<BluetoothDeviceItem>> = registry.bondedDevices
  val discoveredDevices: StateFlow<List<BluetoothDeviceItem>> = registry.discoveredDevices
  val transportState: StateFlow<TransportState> = coordinator.transport.state
  val diagnostics: StateFlow<HidDiagnostics> = coordinator.transport.diagnostics

  fun refresh() {
    coordinator.onPermissionsUpdated()
  }

  fun startDiscovery() {
    registry.startDiscovery()
  }

  fun stopDiscovery() {
    registry.stopDiscovery()
  }

  fun pairDevice(address: String) {
    registry.createBond(address)
  }

  fun connectToHost(address: String) {
    coordinator.connectToHost(address)
  }

  fun disconnectHost() {
    coordinator.disconnectHost()
  }

  fun isLikelyPc(majorDeviceClass: Int): Boolean =
    majorDeviceClass == BluetoothClass.Device.Major.COMPUTER

  companion object {
    fun factory(coordinator: SessionCoordinator): ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
          DevicesViewModel(coordinator) as T
      }
  }
}
