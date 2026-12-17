package io.bluekey

import android.app.Application
import io.bluekey.core.bluetooth.BluetoothDeviceRegistry
import io.bluekey.data.SettingsRepository
import io.bluekey.service.SessionCoordinator

class BluekeyApplication : Application() {
  lateinit var settingsRepository: SettingsRepository
    private set

  lateinit var deviceRegistry: BluetoothDeviceRegistry
    private set

  lateinit var sessionCoordinator: SessionCoordinator
    private set

  override fun onCreate() {
    super.onCreate()
    settingsRepository = SettingsRepository(this)
    deviceRegistry = BluetoothDeviceRegistry(this)
    sessionCoordinator = SessionCoordinator(
      context = this,
      settingsStore = settingsRepository,
      deviceRegistry = deviceRegistry,
    )
  }

  override fun onTerminate() {
    sessionCoordinator.transport.close()
    deviceRegistry.close()
    super.onTerminate()
  }
}
