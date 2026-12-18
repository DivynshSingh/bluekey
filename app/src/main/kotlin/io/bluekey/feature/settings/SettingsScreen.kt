package io.bluekey.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.bluekey.data.ErgonomicScrollRegion
import io.bluekey.data.SettingsStore
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
  settingsStore: SettingsStore,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val settings by settingsStore.settings.collectAsStateWithLifecycle()

  Scaffold(
    modifier = modifier.fillMaxSize(),
    topBar = {
      TopAppBar(
        title = { Text("Bluekey Settings") },
        navigationIcon = {
          TextButton(onClick = onBack) {
            Text("Back")
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      SliderPreference(
        title = "Pointer Sensitivity",
        valueText = "${(settings.pointerSensitivity * 100).roundToInt()}%",
        value = settings.pointerSensitivity,
        valueRange = 0.5f..3.0f,
        onValueChange = { v -> settingsStore.update { it.copy(pointerSensitivity = v) } },
      )

      SliderPreference(
        title = "Pointer Acceleration",
        valueText = "${(settings.pointerAcceleration * 100).roundToInt()}%",
        value = settings.pointerAcceleration,
        valueRange = 0.0f..1.5f,
        onValueChange = { v -> settingsStore.update { it.copy(pointerAcceleration = v) } },
      )

      SliderPreference(
        title = "Scroll Speed",
        valueText = "${(settings.scrollSensitivity * 100).roundToInt()}%",
        value = settings.scrollSensitivity,
        valueRange = 0.4f..2.5f,
        onValueChange = { v -> settingsStore.update { it.copy(scrollSensitivity = v) } },
      )

      SwitchPreference(
        title = "Natural Scroll Direction",
        subtitle = "Matches laptop trackpad two-finger scroll direction",
        checked = settings.naturalScroll,
        onCheckedChange = { checked -> settingsStore.update { it.copy(naturalScroll = checked) } },
      )

      SwitchPreference(
        title = "Ergonomic Scroll",
        subtitle = "Single-finger input starting in your chosen scroll region acts as scrolling until you lift your finger",
        checked = settings.ergonomicScrollEnabled,
        onCheckedChange = { checked ->
          settingsStore.update { it.copy(ergonomicScrollEnabled = checked) }
        },
      )

      AnimatedVisibility(visible = settings.ergonomicScrollEnabled) {
        ErgonomicScrollRegionPicker(
          selected = settings.ergonomicScrollRegion,
          onSelect = { region ->
            settingsStore.update { it.copy(ergonomicScrollRegion = region) }
          },
        )
      }

      SwitchPreference(
        title = "Show Click Bar",
        subtitle = "Dedicated Left / Middle / Right buttons below the trackpad",
        checked = settings.showClickBar,
        onCheckedChange = { checked -> settingsStore.update { it.copy(showClickBar = checked) } },
      )

      SwitchPreference(
        title = "Haptic Feedback",
        subtitle = "Subtle vibration on clicks, modifier locks, and key taps",
        checked = settings.hapticsEnabled,
        onCheckedChange = { checked -> settingsStore.update { it.copy(hapticsEnabled = checked) } },
      )

      SwitchPreference(
        title = "Disconnect PC Audio Profiles (A2DP / HFP)",
        subtitle = "Prevents Linux/macOS hosts from switching PC audio output to your phone upon HID connect",
        checked = settings.disconnectAudioProfiles,
        onCheckedChange = { checked ->
          settingsStore.update { it.copy(disconnectAudioProfiles = checked) }
        },
      )

      Card(
        colors = CardDefaults.cardColors(
          containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = "PC Pairing Tips",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "1. Tap 'PC' -> 'Make Discoverable' and pair from your PC's Bluetooth menu.\n" +
              "2. If your PC was paired before an app update and stops accepting clicks or keys, Forget Bluekey on the PC and pair again once to refresh cached HID descriptors.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
private fun SliderPreference(
  title: String,
  valueText: String,
  value: Float,
  valueRange: ClosedFloatingPointRange<Float>,
  onValueChange: (Float) -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(
        valueText,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    Slider(
      value = value,
      onValueChange = onValueChange,
      valueRange = valueRange,
    )
  }
}

@Composable
private fun SwitchPreference(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .toggleable(
        value = checked,
        role = Role.Switch,
        onValueChange = onCheckedChange,
      )
      .padding(vertical = 2.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(
        subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(checked = checked, onCheckedChange = null)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ErgonomicScrollRegionPicker(
  selected: ErgonomicScrollRegion,
  onSelect: (ErgonomicScrollRegion) -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = "Choose Scroll Region",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
      )
      Text(
        text = "Start a single-finger swipe inside the highlighted strip to scroll continuously until you lift your finger.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      // Visual preview of the active edge region on the trackpad
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(64.dp)
          .clip(RoundedCornerShape(10.dp))
          .background(MaterialTheme.colorScheme.surfaceContainer)
          .border(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant,
            RoundedCornerShape(10.dp),
          ),
      ) {
        val stripColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        val regionModifier = when (selected) {
          ErgonomicScrollRegion.RIGHT_EDGE ->
            Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.24f).fillMaxHeight()
          ErgonomicScrollRegion.LEFT_EDGE ->
            Modifier.align(Alignment.CenterStart).fillMaxWidth(0.24f).fillMaxHeight()
          ErgonomicScrollRegion.TOP_EDGE ->
            Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(0.28f)
          ErgonomicScrollRegion.BOTTOM_EDGE ->
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.28f)
        }
        Box(modifier = regionModifier.background(stripColor))
        Text(
          text = "${selected.label} Active",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.align(Alignment.Center),
        )
      }
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        ErgonomicScrollRegion.entries.forEach { region ->
          FilterChip(
            selected = region == selected,
            onClick = { onSelect(region) },
            label = { Text(region.label) },
          )
        }
      }
    }
  }
}
