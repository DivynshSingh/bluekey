package io.bluekey.core.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import io.bluekey.core.permissions.BluetoothPermissionHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BluetoothDeviceItem(
  val name: String,
  val address: String,
  val isBonded: Boolean,
  val majorDeviceClass: Int,
)

/**
 * Shared Bluetooth adapter, bonding, and classic discovery registry.
 * Reused across Phase 1 (HID hosts) and future Phase 2 (broadcast/mesh peers).
 */
class BluetoothDeviceRegistry(context: Context) {
  private val appContext = context.applicationContext
  private val bluetoothManager =
    appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
  val adapter: BluetoothAdapter? = bluetoothManager?.adapter

  private val _isSupported = MutableStateFlow(adapter != null)
  val isSupported: StateFlow<Boolean> = _isSupported.asStateFlow()

  private val _isEnabled = MutableStateFlow(adapter?.isEnabled == true)
  val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

  private val _isDiscoverable = MutableStateFlow(false)
  val isDiscoverable: StateFlow<Boolean> = _isDiscoverable.asStateFlow()

  private val _isScanning = MutableStateFlow(false)
  val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

  private val _bondedDevices = MutableStateFlow<List<BluetoothDeviceItem>>(emptyList())
  val bondedDevices: StateFlow<List<BluetoothDeviceItem>> = _bondedDevices.asStateFlow()

  private val _discoveredDevices = MutableStateFlow<List<BluetoothDeviceItem>>(emptyList())
  val discoveredDevices: StateFlow<List<BluetoothDeviceItem>> = _discoveredDevices.asStateFlow()

  private val _lastBondEvent = MutableStateFlow<Pair<String, Int>?>(null)
  val lastBondEvent: StateFlow<Pair<String, Int>?> = _lastBondEvent.asStateFlow()

  private var receiverRegistered = false

  private val receiver = object : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context?, intent: Intent?) {
      when (intent?.action) {
        BluetoothAdapter.ACTION_STATE_CHANGED -> {
          val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
          _isEnabled.value = (state == BluetoothAdapter.STATE_ON)
          if (state != BluetoothAdapter.STATE_ON) {
            _isScanning.value = false
            _isDiscoverable.value = false
          }
          refreshBondedDevices()
        }
        BluetoothAdapter.ACTION_SCAN_MODE_CHANGED -> {
          val mode = intent.getIntExtra(
            BluetoothAdapter.EXTRA_SCAN_MODE,
            BluetoothAdapter.SCAN_MODE_NONE,
          )
          _isDiscoverable.value = (mode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE)
        }
        BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
          _isScanning.value = true
        }
        BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
          _isScanning.value = false
        }
        BluetoothDevice.ACTION_FOUND -> {
          val device = IntentCompat.getParcelableExtra(
            intent,
            BluetoothDevice.EXTRA_DEVICE,
            BluetoothDevice::class.java,
          ) ?: return
          addDiscoveredDevice(device)
        }
        BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
          val device = IntentCompat.getParcelableExtra(
            intent,
            BluetoothDevice.EXTRA_DEVICE,
            BluetoothDevice::class.java,
          ) ?: return
          val bondState = intent.getIntExtra(
            BluetoothDevice.EXTRA_BOND_STATE,
            BluetoothDevice.BOND_NONE,
          )
          _lastBondEvent.value = device.address to bondState
          refreshBondedDevices()
          if (bondState == BluetoothDevice.BOND_BONDED) {
            _discoveredDevices.value =
              _discoveredDevices.value.filterNot { it.address == device.address }
          }
        }
      }
    }
  }

  init {
    registerReceiver()
    refreshState()
  }

  private fun registerReceiver() {
    if (receiverRegistered) return
    val filter = IntentFilter().apply {
      addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
      addAction(BluetoothAdapter.ACTION_SCAN_MODE_CHANGED)
      addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
      addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
      addAction(BluetoothDevice.ACTION_FOUND)
      addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
    }
    ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    receiverRegistered = true
  }

  @SuppressLint("MissingPermission")
  fun refreshState() {
    val btAdapter = adapter
    _isSupported.value = btAdapter != null
    _isEnabled.value = btAdapter?.isEnabled == true
    if (btAdapter != null && BluetoothPermissionHelper.hasScanPermission(appContext)) {
      runCatching {
        _isDiscoverable.value =
          btAdapter.scanMode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE
      }
    }
    refreshBondedDevices()
  }

  @SuppressLint("MissingPermission")
  fun refreshBondedDevices() {
    val btAdapter = adapter ?: return
    if (!BluetoothPermissionHelper.hasConnectPermission(appContext) || !btAdapter.isEnabled) {
      _bondedDevices.value = emptyList()
      return
    }
    val bonded = runCatching { btAdapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
    _bondedDevices.value = bonded
      .map { device -> device.toItem(isBonded = true) }
      .sortedBy { it.name.lowercase() }
  }

  @SuppressLint("MissingPermission")
  fun startDiscovery(): Boolean {
    val btAdapter = adapter ?: return false
    if (!btAdapter.isEnabled || !BluetoothPermissionHelper.hasScanPermission(appContext)) {
      return false
    }
    _discoveredDevices.value = emptyList()
    if (btAdapter.isDiscovering) {
      btAdapter.cancelDiscovery()
    }
    val started = runCatching { btAdapter.startDiscovery() }.getOrDefault(false)
    _isScanning.value = started
    return started
  }

  @SuppressLint("MissingPermission")
  fun stopDiscovery() {
    val btAdapter = adapter ?: return
    if (!BluetoothPermissionHelper.hasScanPermission(appContext)) return
    runCatching {
      if (btAdapter.isDiscovering) btAdapter.cancelDiscovery()
    }
    _isScanning.value = false
  }

  @SuppressLint("MissingPermission")
  fun createBond(address: String): Boolean {
    val btAdapter = adapter ?: return false
    if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) return false
    stopDiscovery()
    val device = runCatching { btAdapter.getRemoteDevice(address) }.getOrNull() ?: return false
    return runCatching { device.createBond() }.getOrDefault(false)
  }

  @SuppressLint("MissingPermission")
  fun resolveDevice(address: String): BluetoothDevice? {
    val btAdapter = adapter ?: return null
    return runCatching { btAdapter.getRemoteDevice(address) }.getOrNull()
  }

  @SuppressLint("MissingPermission")
  private fun addDiscoveredDevice(device: BluetoothDevice) {
    if (!BluetoothPermissionHelper.hasConnectPermission(appContext)) return
    if (device.bondState == BluetoothDevice.BOND_BONDED) return
    val item = device.toItem(isBonded = false)
    if (item.name.isBlank() && _discoveredDevices.value.any { it.address == item.address }) return
    val updated = _discoveredDevices.value.filterNot { it.address == item.address } + item
    _discoveredDevices.value = updated.sortedBy { it.name.lowercase() }
  }

  @SuppressLint("MissingPermission")
  private fun BluetoothDevice.toItem(isBonded: Boolean): BluetoothDeviceItem {
    val safeName = runCatching { name }.getOrNull()?.takeIf { it.isNotBlank() } ?: address
    val majorClass = runCatching { bluetoothClass?.majorDeviceClass ?: 0 }.getOrDefault(0)
    return BluetoothDeviceItem(
      name = safeName,
      address = address,
      isBonded = isBonded,
      majorDeviceClass = majorClass,
    )
  }

  fun close() {
    stopDiscovery()
    if (receiverRegistered) {
      runCatching { appContext.unregisterReceiver(receiver) }
      receiverRegistered = false
    }
  }
}
