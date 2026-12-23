package com.hayeco.flipspaces.spatial

import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.hayeco.flipspaces.ShortcutKeys
import com.hayeco.flipspaces.core.spatial.KeyMod
import com.hayeco.flipspaces.core.spatial.SpaceKey
import java.text.Normalizer

/** Unreleased: the spatial keyboard's keys as the key events a window's app gets, the same as the trackpad's typing. */
internal class SpaceKeyboardKeys(private val map: KeyCharacterMap = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)) {
    /** The events that type [c], or null when Android's virtual keyboard has no keys for it. */
    fun type(c: Char): List<ShortcutKeys.Key>? =
        (map.getEvents(charArrayOf(c)) ?: map.getEvents(composed(c) ?: return null))?.map { ShortcutKeys.Key(it.action, it.keyCode, it.metaState) }

    /** An accented letter as Android's dead key for the accent, then the letter. */
    private fun composed(c: Char): CharArray? =
        Normalizer.normalize(c.toString(), Normalizer.Form.NFD).takeIf { it.length == 2 }?.let { charArrayOf(it[1], it[0]) }

    private val known = HashMap<Char, Boolean>()

    fun canType(c: Char): Boolean = known.getOrPut(c) { type(c) != null }

    fun press(key: SpaceKey, mods: Set<KeyMod>): List<ShortcutKeys.Key> {
        val code = when (key) {
            // The plain face's key: Shift is among the modifiers when it is held.
            is SpaceKey.Type -> type(key.lower)?.firstOrNull { it.action == KeyEvent.ACTION_DOWN && !ShortcutKeys.isModifier(it.keyCode) }?.keyCode
            is SpaceKey.Plain -> code(key)
            else -> null
        } ?: return emptyList()
        return ShortcutKeys.combo(code, mods.mapTo(HashSet(), ::mod))
    }

    private fun mod(m: KeyMod) = when (m) {
        KeyMod.CTRL -> ShortcutKeys.Mod.CTRL
        KeyMod.ALT -> ShortcutKeys.Mod.ALT
        KeyMod.SHIFT -> ShortcutKeys.Mod.SHIFT
        KeyMod.WIN -> ShortcutKeys.Mod.WIN
    }

    private fun code(key: SpaceKey.Plain): Int = when (key) {
        SpaceKey.Plain.BACKSPACE -> KeyEvent.KEYCODE_DEL
        SpaceKey.Plain.TAB -> KeyEvent.KEYCODE_TAB
        SpaceKey.Plain.ENTER -> KeyEvent.KEYCODE_ENTER
        SpaceKey.Plain.SPACE -> KeyEvent.KEYCODE_SPACE
        SpaceKey.Plain.ESCAPE -> KeyEvent.KEYCODE_ESCAPE
        SpaceKey.Plain.DELETE -> KeyEvent.KEYCODE_FORWARD_DEL
        SpaceKey.Plain.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        SpaceKey.Plain.UP -> KeyEvent.KEYCODE_DPAD_UP
        SpaceKey.Plain.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        SpaceKey.Plain.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
    }
}
