package io.bluekey.core.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Centralizes Android Bluetooth and notification runtime permission requirements across API 28–37.
 */
object BluetoothPermissionHelper {

  /** Permissions required before interacting with Bluetooth adapter, discovery, or HID profile. */
  fun requiredBluetoothPermissions(sdkInt: Int = Build.VERSION.SDK_INT): List<String> =
    if (sdkInt >= Build.VERSION_CODES.S) {
      listOf(
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_ADVERTISE,
      )
    } else {
      listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

  /** Optional notification permission (Android 13+) for ongoing foreground service visibility. */
  fun optionalNotificationPermissions(sdkInt: Int = Build.VERSION.SDK_INT): List<String> =
    if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
      listOf(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      emptyList()
    }

  fun allInitialPromptPermissions(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> =
    (requiredBluetoothPermissions(sdkInt) + optionalNotificationPermissions(sdkInt)).toTypedArray()

  fun hasBluetoothPermissions(
    context: Context,
    sdkInt: Int = Build.VERSION.SDK_INT,
  ): Boolean =
    requiredBluetoothPermissions(sdkInt).all { permission ->
      ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

  fun hasConnectPermission(
    context: Context,
    sdkInt: Int = Build.VERSION.SDK_INT,
  ): Boolean =
    if (sdkInt >= Build.VERSION_CODES.S) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      true
    }

  fun hasScanPermission(
    context: Context,
    sdkInt: Int = Build.VERSION.SDK_INT,
  ): Boolean =
    if (sdkInt >= Build.VERSION_CODES.S) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    }

  fun hasAdvertisePermission(
    context: Context,
    sdkInt: Int = Build.VERSION.SDK_INT,
  ): Boolean =
    if (sdkInt >= Build.VERSION_CODES.S) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      true
    }
}
