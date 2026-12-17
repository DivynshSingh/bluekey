package io.bluekey.feature.controller

import io.bluekey.core.protocol.ConsumerUsage
import io.bluekey.core.protocol.HidKeycodes
import io.bluekey.core.protocol.InputCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class KeyboardLayer {
  ALPHA,
  SYMBOLS,
  FN_MEDIA,
}

enum class ModifierKey(val hidMask: Int, val label: String) {
  SHIFT(HidKeycodes.MOD_LEFT_SHIFT, "Shift"),
  CTRL(HidKeycodes.MOD_LEFT_CTRL, "Ctrl"),
  ALT(HidKeycodes.MOD_LEFT_ALT, "Alt"),
  SUPER(HidKeycodes.MOD_LEFT_GUI, "Win"),
}

enum class ModifierLatchState {
  OFF,
  ONE_SHOT,
  LOCKED,
}

data class KeyboardUiState(
  val layer: KeyboardLayer = KeyboardLayer.ALPHA,
  val modifierStates: Map<ModifierKey, ModifierLatchState> = ModifierKey.entries.associateWith {
    ModifierLatchState.OFF
  },
  val heldModifiers: Set<ModifierKey> = emptySet(),
  val pressedKeyIds: Set<String> = emptySet(),
) {
  fun isShiftActive(): Boolean =
    ModifierKey.SHIFT in heldModifiers ||
      modifierStates[ModifierKey.SHIFT] != ModifierLatchState.OFF
}

/**
 * Pure Kotlin state machine for the collapsible hardware-style PC keyboard.
 *
 * Supports:
 * - True press & release HID 6KRO reporting for real chorded shortcuts (e.g. holding Ctrl + tapping C)
 * - Tap-to-latch one-shot & double-tap locked modifiers
 * - Shifted symbol synthesis (pressing `@` automatically includes LEFT_SHIFT without clobbering user Shift)
 * - Atomic `releaseAll()` failsafe on keyboard collapse, app pause, or BT disconnect
 */
class KeyboardStateController(
  private val onCommand: (InputCommand) -> Unit,
) {
  private val _uiState = MutableStateFlow(KeyboardUiState())
  val uiState: StateFlow<KeyboardUiState> = _uiState.asStateFlow()

  private val heldKeyMap = linkedMapOf<String, Int>() // keyId -> hidKeycode
  private var autoShiftCount = 0
  private val heldModifierMaskCount = mutableMapOf<ModifierKey, Boolean>()
  private var modifierUsedAsChord = mutableSetOf<ModifierKey>()
  private val latchedModifiers = ModifierKey.entries.associateWith { ModifierLatchState.OFF }.toMutableMap()
  private var activeConsumerUsage: ConsumerUsage? = null
  private var currentLayer = KeyboardLayer.ALPHA

  fun setLayer(layer: KeyboardLayer) {
    if (currentLayer == layer) return
    releaseActiveKeysOnly()
    currentLayer = layer
    publishUiState()
  }

  fun onModifierPress(modifier: ModifierKey) {
    heldModifierMaskCount[modifier] = true
    modifierUsedAsChord.remove(modifier)
    emitCurrentKeyboardReport()
    publishUiState()
  }

  fun onModifierRelease(modifier: ModifierKey) {
    val wasHeld = heldModifierMaskCount.remove(modifier) == true
    val usedAsChord = modifierUsedAsChord.remove(modifier)
    if (wasHeld && !usedAsChord) {
      latchedModifiers[modifier] = when (latchedModifiers[modifier] ?: ModifierLatchState.OFF) {
        ModifierLatchState.OFF -> ModifierLatchState.ONE_SHOT
        ModifierLatchState.ONE_SHOT -> ModifierLatchState.LOCKED
        ModifierLatchState.LOCKED -> ModifierLatchState.OFF
      }
    }
    emitCurrentKeyboardReport()
    publishUiState()
  }

  fun onKeyPress(keyId: String, keycode: Int, requiresShift: Boolean = false) {
    if (heldKeyMap.containsKey(keyId)) return
    // Mark any physically held modifiers as used in a chord so releasing them won't latch ONE_SHOT.
    heldModifierMaskCount.keys.forEach { modifierUsedAsChord.add(it) }

    if (heldKeyMap.size >= 6) {
      val oldestKey = heldKeyMap.keys.firstOrNull()
      if (oldestKey != null) heldKeyMap.remove(oldestKey)
    }
    heldKeyMap[keyId] = keycode
    if (requiresShift) {
      autoShiftCount++
    }
    emitCurrentKeyboardReport()
    publishUiState()
  }

  fun onKeyRelease(keyId: String, requiresShift: Boolean = false) {
    val removed = heldKeyMap.remove(keyId)
    if (removed != null && requiresShift && autoShiftCount > 0) {
      autoShiftCount--
    }
    if (heldKeyMap.isEmpty()) {
      clearOneShotLatches()
    }
    emitCurrentKeyboardReport()
    publishUiState()
  }

  fun onConsumerPress(usage: ConsumerUsage) {
    activeConsumerUsage = usage
    onCommand(InputCommand.ConsumerKey(usage.usageId))
  }

  fun onConsumerRelease() {
    if (activeConsumerUsage != null) {
      activeConsumerUsage = null
      onCommand(InputCommand.ConsumerKey(ConsumerUsage.NONE.usageId))
    }
  }

  fun releaseAll() {
    heldKeyMap.clear()
    autoShiftCount = 0
    heldModifierMaskCount.clear()
    modifierUsedAsChord.clear()
    ModifierKey.entries.forEach { latchedModifiers[it] = ModifierLatchState.OFF }
    activeConsumerUsage = null
    onCommand(InputCommand.KeyboardState(0, ByteArray(0)))
    onCommand(InputCommand.ConsumerKey(ConsumerUsage.NONE.usageId))
    publishUiState()
  }

  private fun releaseActiveKeysOnly() {
    if (heldKeyMap.isEmpty() && activeConsumerUsage == null) return
    heldKeyMap.clear()
    autoShiftCount = 0
    if (activeConsumerUsage != null) {
      activeConsumerUsage = null
      onCommand(InputCommand.ConsumerKey(ConsumerUsage.NONE.usageId))
    }
    emitCurrentKeyboardReport()
  }

  private fun clearOneShotLatches() {
    ModifierKey.entries.forEach { mod ->
      if (latchedModifiers[mod] == ModifierLatchState.ONE_SHOT) {
        latchedModifiers[mod] = ModifierLatchState.OFF
      }
    }
  }

  private fun currentModifiersMask(): Int {
    var mask = 0
    heldModifierMaskCount.keys.forEach { mask = mask or it.hidMask }
    latchedModifiers.forEach { (mod, state) ->
      if (state != ModifierLatchState.OFF) {
        mask = mask or mod.hidMask
      }
    }
    if (autoShiftCount > 0) {
      mask = mask or HidKeycodes.MOD_LEFT_SHIFT
    }
    return mask
  }

  private fun emitCurrentKeyboardReport() {
    val keycodes = heldKeyMap.values.map { it.toByte() }.toByteArray()
    onCommand(InputCommand.KeyboardState(currentModifiersMask(), keycodes))
  }

  private fun publishUiState() {
    _uiState.value = KeyboardUiState(
      layer = currentLayer,
      modifierStates = latchedModifiers.toMap(),
      heldModifiers = heldModifierMaskCount.keys.toSet(),
      pressedKeyIds = heldKeyMap.keys.toSet(),
    )
  }
}
