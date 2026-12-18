package io.bluekey.feature.controller

import io.bluekey.core.protocol.ConsumerUsage
import io.bluekey.core.protocol.HidKeycodes
import io.bluekey.core.protocol.InputCommand
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardStateControllerTest {

  @Test
  fun oneShotModifierLatchesAndClearsAfterNextKeyRelease() {
    val commands = mutableListOf<InputCommand>()
    val controller = KeyboardStateController { commands += it }

    // Tap Shift -> ONE_SHOT
    controller.onModifierPress(ModifierKey.SHIFT)
    controller.onModifierRelease(ModifierKey.SHIFT)
    assertEquals(ModifierLatchState.ONE_SHOT, controller.uiState.value.modifierStates[ModifierKey.SHIFT])

    // Press & release 'a' -> emits Shift+A then clears ONE_SHOT
    controller.onKeyPress("alpha_a", HidKeycodes.KEY_A)
    val downCmd = commands.last() as InputCommand.KeyboardState
    assertEquals(HidKeycodes.MOD_LEFT_SHIFT, downCmd.modifiersMask)
    assertArrayEquals(byteArrayOf(HidKeycodes.KEY_A.toByte()), downCmd.activeKeycodes)

    controller.onKeyRelease("alpha_a")
    assertEquals(ModifierLatchState.OFF, controller.uiState.value.modifierStates[ModifierKey.SHIFT])
    val upCmd = commands.last() as InputCommand.KeyboardState
    assertEquals(0, upCmd.modifiersMask)
    assertTrue(upCmd.activeKeycodes.isEmpty())
  }

  @Test
  fun heldModifierChordDoesNotLatchOneShot() {
    val commands = mutableListOf<InputCommand>()
    val controller = KeyboardStateController { commands += it }

    controller.onModifierPress(ModifierKey.CTRL)
    controller.onKeyPress("alpha_c", HidKeycodes.KEY_C)
    val chord = commands.last() as InputCommand.KeyboardState
    assertEquals(HidKeycodes.MOD_LEFT_CTRL, chord.modifiersMask)
    assertArrayEquals(byteArrayOf(HidKeycodes.KEY_C.toByte()), chord.activeKeycodes)

    controller.onKeyRelease("alpha_c")
    controller.onModifierRelease(ModifierKey.CTRL)

    assertEquals(ModifierLatchState.OFF, controller.uiState.value.modifierStates[ModifierKey.CTRL])
    val finalCmd = commands.last() as InputCommand.KeyboardState
    assertEquals(0, finalCmd.modifiersMask)
  }

  @Test
  fun shiftedSymbolSynthesisPreservesLockedUserShift() {
    val commands = mutableListOf<InputCommand>()
    val controller = KeyboardStateController { commands += it }

    // Double-tap Shift -> LOCKED
    controller.onModifierPress(ModifierKey.SHIFT)
    controller.onModifierRelease(ModifierKey.SHIFT)
    controller.onModifierPress(ModifierKey.SHIFT)
    controller.onModifierRelease(ModifierKey.SHIFT)
    assertEquals(ModifierLatchState.LOCKED, controller.uiState.value.modifierStates[ModifierKey.SHIFT])

    // Press '@' (requiresShift = true)
    controller.onKeyPress("sym_at", HidKeycodes.KEY_2, requiresShift = true)
    controller.onKeyRelease("sym_at", requiresShift = true)

    assertEquals(ModifierLatchState.LOCKED, controller.uiState.value.modifierStates[ModifierKey.SHIFT])
    val afterRelease = commands.last() as InputCommand.KeyboardState
    assertEquals(HidKeycodes.MOD_LEFT_SHIFT, afterRelease.modifiersMask)
  }

  @Test
  fun releaseAllClearsHeldKeysModifiersAndConsumerUsage() {
    val commands = mutableListOf<InputCommand>()
    val controller = KeyboardStateController { commands += it }

    controller.onModifierPress(ModifierKey.ALT)
    controller.onKeyPress("tab", HidKeycodes.KEY_TAB)
    controller.onConsumerPress(ConsumerUsage.PLAY_PAUSE)
    controller.releaseAll()

    val kbd = commands[commands.size - 2] as InputCommand.KeyboardState
    val consumer = commands.last() as InputCommand.ConsumerKey
    assertEquals(0, kbd.modifiersMask)
    assertTrue(kbd.activeKeycodes.isEmpty())
    assertEquals(ConsumerUsage.NONE.usageId, consumer.usageId)
  }

  @Test
  fun transientCtrlSetsAndClearsCtrlWithoutCorruptingUserLatches() {
    val commands = mutableListOf<InputCommand>()
    val controller = KeyboardStateController { commands += it }

    controller.onModifierPress(ModifierKey.SHIFT)
    controller.onModifierRelease(ModifierKey.SHIFT)

    controller.setTransientCtrl(true)
    val withCtrl = commands.last() as InputCommand.KeyboardState
    assertEquals(HidKeycodes.MOD_LEFT_SHIFT or HidKeycodes.MOD_LEFT_CTRL, withCtrl.modifiersMask)

    controller.setTransientCtrl(false)
    val releasedCtrl = commands.last() as InputCommand.KeyboardState
    assertEquals(HidKeycodes.MOD_LEFT_SHIFT, releasedCtrl.modifiersMask)
    assertEquals(ModifierLatchState.ONE_SHOT, controller.uiState.value.modifierStates[ModifierKey.SHIFT])
  }

  @Test
  fun spacebarScrubberEmitsLeftAndRightArrowStepsWithoutTriggeringUnderSlop() {
    val scrubber = SpacebarScrubber(activationSlopPx = 20f, stepPx = 25f)
    scrubber.onDown(200f)

    // Tiny jitter below 20px does not activate scrubbing
    assertTrue(scrubber.onMove(212f).isEmpty())
    assertTrue(!scrubber.isScrubbing)

    // Drag right to +55px -> activates scrubbing & emits two RIGHT steps (55 / 25 = 2)
    val rightArrows = scrubber.onMove(255f)
    assertTrue(scrubber.isScrubbing)
    assertEquals(listOf(HidKeycodes.KEY_RIGHT_ARROW, HidKeycodes.KEY_RIGHT_ARROW), rightArrows)

    // Drag left by -30px -> emits one LEFT step
    val leftArrows = scrubber.onMove(225f)
    assertEquals(listOf(HidKeycodes.KEY_LEFT_ARROW), leftArrows)
  }
}
