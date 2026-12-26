// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.utils

import android.content.Context
import android.content.ClipData
import android.content.SharedPreferences
import android.os.Build
import android.view.View
import android.view.View.DragShadowBuilder
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.content.edit
import androidx.core.view.forEach
import com.macboard.keyboard.keyboard.internal.KeyboardIconsSet
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.common.Constants.Separators
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.ToolbarKey.*
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.EnumMap
import java.util.Locale

const val MAX_PINNED_TOOLBAR_KEYS = 5
const val TOOLBAR_DRAG_CLIP_LABEL = "MacBoardToolbarKey"

enum class ToolbarDragSource {
    ACCESS_POINT_MENU,
    PINNED_ROW,
}

data class ToolbarDragState(
    val key: ToolbarKey,
    val source: ToolbarDragSource,
    val sourceView: View? = null,
)

@Suppress("DEPRECATION")
fun View.startDragAndDropCompat(
    clipData: ClipData,
    shadowBuilder: DragShadowBuilder,
    localState: Any?,
    flags: Int = 0,
): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
    startDragAndDrop(clipData, shadowBuilder, localState, flags)
} else {
    startDrag(clipData, shadowBuilder, localState, flags)
}

fun createToolbarKey(context: Context, key: ToolbarKey): ImageButton {
    val button = ImageButton(context, null, R.attr.suggestionWordStyle)
    button.scaleType = ImageView.ScaleType.CENTER
    button.tag = key
    button.contentDescription = key.name.lowercase().getStringResourceOrName("", context)
    updateToolbarButtonActivatedState(button)
    button.setImageDrawable(KeyboardIconsSet.instance.getNewDrawable(key.name, context))
    return button
}

fun setToolbarButtonsActivatedStateOnPrefChange(buttonsGroup: ViewGroup, key: String?) {
    // settings need to be updated when buttons change
    if (key != Settings.PREF_AUTO_CORRECTION
        && key != Settings.PREF_ALWAYS_INCOGNITO_MODE
        && key?.startsWith(Settings.PREF_ONE_HANDED_MODE_PREFIX) == false)
        return

    GlobalScope.launch {
        delay(10) // need to wait until SettingsValues are reloaded
        buttonsGroup.forEach { if (it is ImageButton) updateToolbarButtonActivatedState(it) }
    }
}

fun updateToolbarButtonActivatedState(button: ImageButton) {
    button.isActivated = when (button.tag) {
        INCOGNITO -> button.context.prefs().getBoolean(Settings.PREF_ALWAYS_INCOGNITO_MODE, Defaults.PREF_ALWAYS_INCOGNITO_MODE)
        ONE_HANDED -> Settings.getValues().mOneHandedModeEnabled
        SPLIT -> Settings.getValues().mIsSplitKeyboardEnabled
        AUTOCORRECT -> Settings.getValues().mAutoCorrectionEnabledPerUserSettings
        else -> true
    }
}

fun getCodeForToolbarKey(key: ToolbarKey) = Settings.getInstance().getCustomToolbarKeyCode(key) ?: when (key) {
    VOICE -> KeyCode.VOICE_INPUT
    CLIPBOARD -> KeyCode.CLIPBOARD
    NUMPAD -> KeyCode.NUMPAD
    DPAD -> KeyCode.DPAD
    UNDO -> KeyCode.UNDO
    REDO -> KeyCode.REDO
    SETTINGS -> KeyCode.SETTINGS
    SELECT_ALL -> KeyCode.CLIPBOARD_SELECT_ALL
    SELECT_WORD -> KeyCode.CLIPBOARD_SELECT_WORD
    COPY -> KeyCode.CLIPBOARD_COPY
    CUT -> KeyCode.CLIPBOARD_CUT
    PASTE -> KeyCode.CLIPBOARD_PASTE
    ONE_HANDED -> KeyCode.TOGGLE_ONE_HANDED_MODE
    INCOGNITO -> KeyCode.TOGGLE_INCOGNITO_MODE
    AUTOCORRECT -> KeyCode.TOGGLE_AUTOCORRECT
    CLEAR_CLIPBOARD -> KeyCode.CLIPBOARD_CLEAR_HISTORY
    CLOSE_HISTORY -> KeyCode.ALPHA
    EMOJI -> KeyCode.EMOJI
    LEFT -> KeyCode.ARROW_LEFT
    RIGHT -> KeyCode.ARROW_RIGHT
    UP -> KeyCode.ARROW_UP
    DOWN -> KeyCode.ARROW_DOWN
    WORD_LEFT -> KeyCode.WORD_LEFT
    WORD_RIGHT -> KeyCode.WORD_RIGHT
    PAGE_UP -> KeyCode.PAGE_UP
    PAGE_DOWN -> KeyCode.PAGE_DOWN
    FULL_LEFT -> KeyCode.MOVE_START_OF_LINE
    FULL_RIGHT -> KeyCode.MOVE_END_OF_LINE
    PAGE_START -> KeyCode.MOVE_START_OF_PAGE
    PAGE_END -> KeyCode.MOVE_END_OF_PAGE
    SPLIT -> KeyCode.SPLIT_LAYOUT
    AI_TOOLS -> KeyCode.AI_TOOLS
    GIFS -> KeyCode.GIFS
    STICKERS -> KeyCode.STICKERS
    RESIZE -> KeyCode.RESIZE_KEYBOARD
    BACKGROUND_GATHERING -> KeyCode.BACKGROUND_GATHERING
    TOOLBAR_EXPAND -> KeyCode.TOOLBAR_EXPAND
}

fun getCodeForToolbarKeyLongClick(key: ToolbarKey): Int {
    // VOICE long-press is strictly reserved for Gemini AI Voice push-to-talk recording.
    if (key == VOICE) return KeyCode.UNSPECIFIED
    return Settings.getInstance().getCustomToolbarLongpressCode(key) ?: when (key) {
        CLIPBOARD -> KeyCode.CLIPBOARD_PASTE
        UNDO -> KeyCode.REDO
        REDO -> KeyCode.UNDO
        SELECT_ALL -> KeyCode.CLIPBOARD_SELECT_WORD
        SELECT_WORD -> KeyCode.CLIPBOARD_SELECT_ALL
        COPY -> KeyCode.CLIPBOARD_CUT
        PASTE -> KeyCode.CLIPBOARD
        LEFT -> KeyCode.WORD_LEFT
        RIGHT -> KeyCode.WORD_RIGHT
        UP -> KeyCode.PAGE_UP
        DOWN -> KeyCode.PAGE_DOWN
        WORD_LEFT -> KeyCode.MOVE_START_OF_LINE
        WORD_RIGHT -> KeyCode.MOVE_END_OF_LINE
        PAGE_UP -> KeyCode.MOVE_START_OF_PAGE
        PAGE_DOWN -> KeyCode.MOVE_END_OF_PAGE
        BACKGROUND_GATHERING -> KeyCode.BACKGROUND_GATHERING_TEMP_OFF
        else -> KeyCode.UNSPECIFIED
    }
}

// names need to be aligned with resources strings (using lowercase of key.name)
enum class ToolbarKey {
    VOICE, CLIPBOARD, NUMPAD, DPAD, UNDO, REDO, SETTINGS, SELECT_ALL, SELECT_WORD, COPY, CUT, PASTE, ONE_HANDED, SPLIT,
    INCOGNITO, AUTOCORRECT, CLEAR_CLIPBOARD, CLOSE_HISTORY, EMOJI, LEFT, RIGHT, UP, DOWN, WORD_LEFT, WORD_RIGHT,
    PAGE_UP, PAGE_DOWN, FULL_LEFT, FULL_RIGHT, PAGE_START, PAGE_END, AI_TOOLS, GIFS, STICKERS, RESIZE, BACKGROUND_GATHERING,
    TOOLBAR_EXPAND
}

enum class ToolbarMode {
    EXPANDABLE, TOOLBAR_KEYS, SUGGESTION_STRIP, HIDDEN,
}

const val TOOLBAR_KEY_NONE = "NONE"
internal const val LEGACY_ACCESS_POINT_MENU_NAME = "ACCESS_POINT_MENU"

val toolbarKeyStrings = entries.associateWithTo(EnumMap(ToolbarKey::class.java)) { it.toString().lowercase(Locale.US) }

val defaultToolbarPref by lazy {
    val default = listOf(SETTINGS, VOICE, CLIPBOARD, UNDO, REDO, SELECT_WORD, COPY, PASTE, LEFT, RIGHT, RESIZE)
    val others = entries.filterNot { it in default || it == CLOSE_HISTORY || it == TOOLBAR_EXPAND }
    default.joinToString(Separators.ENTRY) { it.name + Separators.KV + true } + Separators.ENTRY +
            others.joinToString(Separators.ENTRY) { it.name + Separators.KV + false }
}

val defaultPinnedToolbarPref = entries.filterNot { it == CLOSE_HISTORY || it == TOOLBAR_EXPAND }.joinToString(Separators.ENTRY) {
    it.name + Separators.KV + false
}

val defaultLeftToolbarKey = EMOJI.name
val defaultPersistentToolbarKey = CLIPBOARD.name
val defaultBottomLeftToolbarKey = TOOLBAR_EXPAND.name
val defaultBottomRightToolbarKey = VOICE.name

/** All ToolbarKeys selectable for any of the 4 corner slots (includes TOOLBAR_EXPAND, excludes CLOSE_HISTORY). */
fun selectableCornerToolbarKeys(): List<ToolbarKey> = entries.filterNot { it == CLOSE_HISTORY }

/** add missing keys, typically because a new key has been added */
fun upgradeToolbarPrefs(prefs: SharedPreferences) {
    upgradeToolbarPref(prefs, Settings.PREF_TOOLBAR_KEYS, defaultToolbarPref)
    upgradeToolbarPref(prefs, Settings.PREF_PINNED_TOOLBAR_KEYS, defaultPinnedToolbarPref)
}

private fun upgradeToolbarPref(prefs: SharedPreferences, pref: String, default: String) {
    if (!prefs.contains(pref)) return
    val list = prefs.getString(pref, default)!!.split(Separators.ENTRY).toMutableList()
    val splitDefault = default.split(Separators.ENTRY)
    splitDefault.forEach { entry ->
        val keyWithSeparator = entry.substringBefore(Separators.KV) + Separators.KV
        if (list.none { it.startsWith(keyWithSeparator) }) {
            val enableResizeByDefault = pref == Settings.PREF_TOOLBAR_KEYS &&
                entry.substringBefore(Separators.KV) == RESIZE.name
            list.add("$keyWithSeparator$enableResizeByDefault")
        }
    }
    // likely not needed, but better prepare for possibility of key removal
    list.removeAll {
        val keyName = it.substringBefore(Separators.KV)
        if ((pref == Settings.PREF_TOOLBAR_KEYS || pref == Settings.PREF_PINNED_TOOLBAR_KEYS) &&
            (keyName == TOOLBAR_EXPAND.name || keyName == LEGACY_ACCESS_POINT_MENU_NAME)
        ) {
            true
        } else {
            try {
                ToolbarKey.valueOf(keyName)
                false
            } catch (_: IllegalArgumentException) {
                true
            }
        }
    }
    prefs.edit { putString(pref, list.joinToString(Separators.ENTRY)) }
}

fun getEnabledToolbarKeys(prefs: SharedPreferences) =
    getEnabledToolbarKeys(prefs, Settings.PREF_TOOLBAR_KEYS, defaultToolbarPref)
        .filterNot { it == TOOLBAR_EXPAND }

fun getPinnedToolbarKeys(prefs: SharedPreferences, excludedKey: ToolbarKey? = null) =
    getEnabledToolbarKeys(prefs, Settings.PREF_PINNED_TOOLBAR_KEYS, defaultPinnedToolbarPref)
        .filterNot { it == excludedKey || it == TOOLBAR_EXPAND }
        .take(MAX_PINNED_TOOLBAR_KEYS)

fun getToolbarKeyFromDragData(localState: Any?, clipData: ClipData?): ToolbarKey? {
    (localState as? ToolbarDragState)?.let { return it.key }
    val keyName = clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
    return runCatching { ToolbarKey.valueOf(keyName ?: "") }.getOrNull()
}

fun getCornerToolbarKey(prefs: SharedPreferences, prefKey: String, defaultValue: String): ToolbarKey? {
    val stored = prefs.getString(prefKey, defaultValue)
    if (stored == TOOLBAR_KEY_NONE) return null
    if (stored == LEGACY_ACCESS_POINT_MENU_NAME) {
        prefs.edit { putString(prefKey, TOOLBAR_EXPAND.name) }
        return TOOLBAR_EXPAND
    }
    val key = runCatching { ToolbarKey.valueOf(stored ?: "") }.getOrNull()
    if (key != null && key != CLOSE_HISTORY) return key

    prefs.edit { putString(prefKey, defaultValue) }
    if (defaultValue == TOOLBAR_KEY_NONE) return null
    return runCatching { ToolbarKey.valueOf(defaultValue) }.getOrNull()
}

fun getLeftToolbarKey(prefs: SharedPreferences): ToolbarKey? =
    getCornerToolbarKey(prefs, Settings.PREF_LEFT_TOOLBAR_KEY, Defaults.PREF_LEFT_TOOLBAR_KEY)

fun getPersistentToolbarKey(prefs: SharedPreferences): ToolbarKey? =
    getCornerToolbarKey(prefs, Settings.PREF_PERSISTENT_TOOLBAR_KEY, Defaults.PREF_PERSISTENT_TOOLBAR_KEY)

fun getBottomLeftToolbarKey(prefs: SharedPreferences): ToolbarKey? =
    getCornerToolbarKey(prefs, Settings.PREF_BOTTOM_LEFT_TOOLBAR_KEY, Defaults.PREF_BOTTOM_LEFT_TOOLBAR_KEY)

fun getBottomRightToolbarKey(prefs: SharedPreferences): ToolbarKey? =
    getCornerToolbarKey(prefs, Settings.PREF_BOTTOM_RIGHT_TOOLBAR_KEY, Defaults.PREF_BOTTOM_RIGHT_TOOLBAR_KEY)

fun addPinnedKey(prefs: SharedPreferences, key: ToolbarKey): Boolean {
    val persistentKey = getPersistentToolbarKey(prefs)
    if (key == persistentKey) return false

    val enabledKeys = getPinnedToolbarKeys(prefs, persistentKey)
    if (key !in enabledKeys && enabledKeys.size >= MAX_PINNED_TOOLBAR_KEYS) return false

    // remove the existing version of this key and add the enabled one after the last currently enabled key
    val string = prefs.getString(Settings.PREF_PINNED_TOOLBAR_KEYS, defaultPinnedToolbarPref)!!
    val keys = string.split(Separators.ENTRY).toMutableList()
    keys.removeAll { it.startsWith(key.name + Separators.KV) }
    val lastEnabledIndex = keys.indexOfLast { it.endsWith("true") }
    keys.add(lastEnabledIndex + 1, key.name + Separators.KV + "true")
    prefs.edit { putString(Settings.PREF_PINNED_TOOLBAR_KEYS, keys.joinToString(Separators.ENTRY)) }
    return true
}

fun pinToolbarKeyAt(prefs: SharedPreferences, key: ToolbarKey, index: Int): List<ToolbarKey> {
    val persistentKey = getPersistentToolbarKey(prefs)
    if (key == persistentKey || key == CLOSE_HISTORY) return getPinnedToolbarKeys(prefs, persistentKey)

    val pinnedKeys = getPinnedToolbarKeys(prefs, persistentKey).toMutableList()
    pinnedKeys.remove(key)
    pinnedKeys.add(index.coerceIn(0, pinnedKeys.size), key)
    return setPinnedToolbarKeys(prefs, pinnedKeys)
}

fun setPinnedToolbarKeys(prefs: SharedPreferences, keys: List<ToolbarKey>): List<ToolbarKey> {
    val persistentKey = getPersistentToolbarKey(prefs)
    val pinnedKeys = keys
        .filterNot { it == CLOSE_HISTORY || it == persistentKey }
        .distinct()
        .take(MAX_PINNED_TOOLBAR_KEYS)
    val result = (
            pinnedKeys.map { it.name + Separators.KV + true } +
                    entries
                        .filterNot { it == CLOSE_HISTORY || it in pinnedKeys }
                        .map { it.name + Separators.KV + false }
            ).joinToString(Separators.ENTRY)
    prefs.edit { putString(Settings.PREF_PINNED_TOOLBAR_KEYS, result) }
    return pinnedKeys
}

fun removePinnedKey(prefs: SharedPreferences, key: ToolbarKey) {
    // just set it to disabled
    val string = prefs.getString(Settings.PREF_PINNED_TOOLBAR_KEYS, defaultPinnedToolbarPref)!!
    val result = string.split(Separators.ENTRY).joinToString(Separators.ENTRY) {
        if (it.startsWith(key.name + Separators.KV))
            key.name + Separators.KV + "false"
        else it
    }
    prefs.edit { putString(Settings.PREF_PINNED_TOOLBAR_KEYS, result) }
}

private fun getEnabledToolbarKeys(prefs: SharedPreferences, pref: String, default: String): List<ToolbarKey> {
    val string = prefs.getString(pref, default)!!
    val keys = string.split(Separators.ENTRY).mapNotNull {
        val split = it.split(Separators.KV)
        if (split.last() == "true") {
            try {
                ToolbarKey.valueOf(split.first())
            } catch (_: IllegalArgumentException) {
                null
            }
        } else null
    }
    if (keys.isEmpty()) {
        prefs.edit().putString(pref, default).apply()
        return default.split(Separators.ENTRY).mapNotNull {
            val split = it.split(Separators.KV)
            if (split.last() == "true") {
                try {
                    ToolbarKey.valueOf(split.first())
                } catch (_: IllegalArgumentException) {
                    null
                }
            } else null
        }
    }
    return keys
}

fun writeCustomKeyCodes(prefs: SharedPreferences, codes: EnumMap<ToolbarKey, Pair<Int?, Int?>>) {
    val string = codes.mapNotNull { entry ->
        val sanitized = if (entry.key == VOICE) entry.value?.first to null else entry.value
        sanitized?.let { "${entry.key.name},${it.first},${it.second}" }
    }.joinToString(";")
    prefs.edit { putString(Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES, string) }
}

fun readCustomKeyCodes(prefs: SharedPreferences): EnumMap<ToolbarKey, Pair<Int?, Int?>> {
    val map = EnumMap<ToolbarKey, Pair<Int?, Int?>>(ToolbarKey::class.java)
    prefs.getString(Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES, Defaults.PREF_TOOLBAR_CUSTOM_KEY_CODES)!!
        .split(";").forEach {
            runCatching {
                val s = it.split(",")
                val rawKey = s[0]
                val key = if (rawKey == LEGACY_ACCESS_POINT_MENU_NAME) TOOLBAR_EXPAND else ToolbarKey.valueOf(rawKey)
                val longPress = if (key == VOICE) null else s[2].toIntOrNull()
                map[key] = s[1].toIntOrNull() to longPress
            }
        }
    return map
}

fun getCustomKeyCode(key: ToolbarKey, prefs: SharedPreferences): Int? {
    if (customToolbarKeyCodes == null)
        customToolbarKeyCodes = readCustomKeyCodes(prefs)
    return customToolbarKeyCodes!![key]?.first
}

fun getCustomLongpressKeyCode(key: ToolbarKey, prefs: SharedPreferences): Int? {
    if (key == VOICE) return null
    if (customToolbarKeyCodes == null)
        customToolbarKeyCodes = readCustomKeyCodes(prefs)
    return customToolbarKeyCodes!![key]?.second
}

fun clearCustomToolbarKeyCodes() {
    customToolbarKeyCodes = null
}

private var customToolbarKeyCodes: EnumMap<ToolbarKey, Pair<Int?, Int?>>? = null
