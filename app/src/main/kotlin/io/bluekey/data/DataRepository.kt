package io.bluekey.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.bluekey.core.protocol.HidReportDescriptor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ErgonomicScrollRegion(val label: String) {
  RIGHT_EDGE("Right Edge"),
  LEFT_EDGE("Left Edge"),
  TOP_EDGE("Top Edge"),
  BOTTOM_EDGE("Bottom Edge");

  companion object {
    fun fromName(raw: String?): ErgonomicScrollRegion =
      entries.firstOrNull { it.name == raw } ?: RIGHT_EDGE
  }
}

data class BluekeySettings(
  val pointerSensitivity: Float = 1.35f,
  val pointerAcceleration: Float = 0.65f,
  val scrollSensitivity: Float = 1.0f,
  val naturalScroll: Boolean = true,
  val showClickBar: Boolean = true,
  val hapticsEnabled: Boolean = true,
  val keyboardExpanded: Boolean = true,
  val keyboardHeightDp: Float = DEFAULT_KEYBOARD_HEIGHT_DP,
  val ergonomicScrollEnabled: Boolean = false,
  val ergonomicScrollRegion: ErgonomicScrollRegion = ErgonomicScrollRegion.RIGHT_EDGE,
  val disconnectAudioProfiles: Boolean = false,
  val lastHostAddress: String? = null,
) {
  companion object {
    const val DEFAULT_KEYBOARD_HEIGHT_DP = 264f
  }
}

interface SettingsStore {
  val settings: StateFlow<BluekeySettings>
  val descriptorRefreshNeeded: Boolean

  fun update(transform: (BluekeySettings) -> BluekeySettings)

  fun markDescriptorRevisionCurrent()
}

class SettingsRepository(context: Context) : SettingsStore {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val _settings = MutableStateFlow(readSettings())
  override val settings: StateFlow<BluekeySettings> = _settings.asStateFlow()

  override val descriptorRefreshNeeded: Boolean
    get() {
      val hasExistingInstall = prefs.contains(KEY_LAST_HOST_ADDRESS) ||
        prefs.contains(KEY_DESCRIPTOR_REVISION)
      val saved = prefs.getInt(KEY_DESCRIPTOR_REVISION, 0)
      return hasExistingInstall && saved < HidReportDescriptor.HID_DESCRIPTOR_REVISION
    }

  init {
    if (!prefs.contains(KEY_DESCRIPTOR_REVISION) && !prefs.contains(KEY_LAST_HOST_ADDRESS)) {
      prefs.edit { putInt(KEY_DESCRIPTOR_REVISION, HidReportDescriptor.HID_DESCRIPTOR_REVISION) }
    }
  }

  override fun update(transform: (BluekeySettings) -> BluekeySettings) {
    val updated = transform(_settings.value)
    _settings.value = updated
    writeSettings(updated)
  }

  override fun markDescriptorRevisionCurrent() {
    prefs.edit { putInt(KEY_DESCRIPTOR_REVISION, HidReportDescriptor.HID_DESCRIPTOR_REVISION) }
  }

  private fun readSettings(): BluekeySettings =
    BluekeySettings(
      pointerSensitivity = prefs.getFloat(KEY_POINTER_SENSITIVITY, 1.35f),
      pointerAcceleration = prefs.getFloat(KEY_POINTER_ACCEL, 0.65f),
      scrollSensitivity = prefs.getFloat(KEY_SCROLL_SENSITIVITY, 1.0f),
      naturalScroll = prefs.getBoolean(KEY_NATURAL_SCROLL, true),
      showClickBar = prefs.getBoolean(KEY_SHOW_CLICK_BAR, true),
      hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
      keyboardExpanded = prefs.getBoolean(KEY_KEYBOARD_EXPANDED, true),
      keyboardHeightDp = prefs.getFloat(
        KEY_KEYBOARD_HEIGHT_DP,
        BluekeySettings.DEFAULT_KEYBOARD_HEIGHT_DP,
      ),
      ergonomicScrollEnabled = prefs.getBoolean(KEY_ERGONOMIC_SCROLL_ENABLED, false),
      ergonomicScrollRegion = ErgonomicScrollRegion.fromName(
        prefs.getString(KEY_ERGONOMIC_SCROLL_REGION, null),
      ),
      disconnectAudioProfiles = prefs.getBoolean(KEY_DISCONNECT_AUDIO_PROFILES, false),
      lastHostAddress = prefs.getString(KEY_LAST_HOST_ADDRESS, null),
    )

  private fun writeSettings(value: BluekeySettings) {
    prefs.edit {
      putFloat(KEY_POINTER_SENSITIVITY, value.pointerSensitivity)
      putFloat(KEY_POINTER_ACCEL, value.pointerAcceleration)
      putFloat(KEY_SCROLL_SENSITIVITY, value.scrollSensitivity)
      putBoolean(KEY_NATURAL_SCROLL, value.naturalScroll)
      putBoolean(KEY_SHOW_CLICK_BAR, value.showClickBar)
      putBoolean(KEY_HAPTICS, value.hapticsEnabled)
      putBoolean(KEY_KEYBOARD_EXPANDED, value.keyboardExpanded)
      putFloat(KEY_KEYBOARD_HEIGHT_DP, value.keyboardHeightDp)
      putBoolean(KEY_ERGONOMIC_SCROLL_ENABLED, value.ergonomicScrollEnabled)
      putString(KEY_ERGONOMIC_SCROLL_REGION, value.ergonomicScrollRegion.name)
      putBoolean(KEY_DISCONNECT_AUDIO_PROFILES, value.disconnectAudioProfiles)
      if (value.lastHostAddress == null) {
        remove(KEY_LAST_HOST_ADDRESS)
      } else {
        putString(KEY_LAST_HOST_ADDRESS, value.lastHostAddress)
      }
    }
  }

  private companion object {
    const val PREFS_NAME = "bluekey_settings"
    const val KEY_POINTER_SENSITIVITY = "pointer_sensitivity"
    const val KEY_POINTER_ACCEL = "pointer_accel"
    const val KEY_SCROLL_SENSITIVITY = "scroll_sensitivity"
    const val KEY_NATURAL_SCROLL = "natural_scroll"
    const val KEY_SHOW_CLICK_BAR = "show_click_bar"
    const val KEY_HAPTICS = "haptics_enabled"
    const val KEY_KEYBOARD_EXPANDED = "keyboard_expanded"
    const val KEY_KEYBOARD_HEIGHT_DP = "keyboard_height_dp"
    const val KEY_ERGONOMIC_SCROLL_ENABLED = "ergonomic_scroll_enabled"
    const val KEY_ERGONOMIC_SCROLL_REGION = "ergonomic_scroll_region"
    const val KEY_DISCONNECT_AUDIO_PROFILES = "disconnect_audio_profiles"
    const val KEY_LAST_HOST_ADDRESS = "last_host_address"
    const val KEY_DESCRIPTOR_REVISION = "hid_descriptor_revision"
  }
}
