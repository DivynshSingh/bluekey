package io.bluekey.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import io.bluekey.BluekeyApplication
import io.bluekey.MainActivity
import io.bluekey.R
import io.bluekey.core.transport.TransportState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Connected-device Foreground Service keeping `BluetoothHidDevice` registered when the user
 * briefly switches apps or locks/rotates the screen.
 */
class BluekeyConnectionService : Service() {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  override fun onCreate() {
    super.onCreate()
    createNotificationChannel()
    val started = promoteForeground(buildNotification(getString(R.string.fgs_notification_waiting)))
    if (!started) {
      stopSelf()
      return
    }

    val coordinator = (application as BluekeyApplication).sessionCoordinator
    val notificationManager = getSystemService(NotificationManager::class.java)

    scope.launch {
      combine(coordinator.appVisible, coordinator.transport.state) { visible, state ->
        visible to state
      }.collect { (visible, state) ->
        if (!shouldKeepForegroundSession(visible, state)) {
          stopSelf()
          return@collect
        }
        val text = when (state) {
          is TransportState.Connected -> getString(R.string.fgs_notification_connected, state.hostName)
          is TransportState.Connecting -> "Connecting to ${state.hostName}..."
          else -> getString(R.string.fgs_notification_waiting)
        }
        notificationManager.notify(NOTIFICATION_ID, buildNotification(text))
      }
    }
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_DISCONNECT) {
      val coordinator = (application as BluekeyApplication).sessionCoordinator
      coordinator.disconnectHost()
      if (!coordinator.appVisible.value) {
        stopSelf()
      }
    }
    return START_NOT_STICKY
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onTaskRemoved(rootIntent: Intent?) {
    val coordinator = (application as BluekeyApplication).sessionCoordinator
    coordinator.releaseAllInputs()
    coordinator.disconnectHost()
    stopSelf()
    super.onTaskRemoved(rootIntent)
  }

  override fun onDestroy() {
    scope.cancel()
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    super.onDestroy()
  }

  private fun promoteForeground(notification: Notification): Boolean =
    runCatching {
      val serviceType =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
          0
        }
      ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }.isSuccess

  private fun createNotificationChannel() {
    val manager = getSystemService(NotificationManager::class.java)
    val channel = NotificationChannel(
      CHANNEL_ID,
      getString(R.string.fgs_channel_name),
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      description = getString(R.string.fgs_channel_description)
    }
    manager.createNotificationChannel(channel)
  }

  private fun buildNotification(contentText: String): Notification {
    val openIntent = PendingIntent.getActivity(
      this,
      0,
      Intent(this, MainActivity::class.java),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val disconnectIntent = PendingIntent.getService(
      this,
      1,
      Intent(this, BluekeyConnectionService::class.java).setAction(ACTION_DISCONNECT),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return Notification.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
      .setContentTitle(getString(R.string.fgs_notification_title))
      .setContentText(contentText)
      .setContentIntent(openIntent)
      .setOngoing(true)
      .setCategory(Notification.CATEGORY_SERVICE)
      .addAction(
        Notification.Action.Builder(
          null,
          getString(R.string.fgs_action_disconnect),
          disconnectIntent,
        ).build(),
      )
      .build()
  }

  companion object {
    const val CHANNEL_ID = "bluekey_connection"
    const val NOTIFICATION_ID = 1001
    const val ACTION_DISCONNECT = "io.bluekey.action.DISCONNECT"
  }
}
