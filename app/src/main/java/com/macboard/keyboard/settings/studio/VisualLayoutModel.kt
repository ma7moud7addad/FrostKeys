// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import androidx.annotation.DrawableRes
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.AbstractKeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.PopupSet
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.common.Constants
import java.util.concurrent.atomic.AtomicLong

enum class VisualKeyType {
    CHARACTER,
    ACTION,
    PHRASE,
    EMOJI,
}

enum class VisualPopupSource {
    LAYOUT,
    LANGUAGE,
    NUMBER_ROW,
    SYMBOLS,
}

/**
 * Single popup entry attached to a [VisualKey].
 */
data class VisualPopupItem(
    val id: String = nextVisualId("p"),
    val label: String,
    val keyType: VisualKeyType = VisualKeyType.CHARACTER,
) {
    fun displayLabel(): String {
        if (keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(label)?.shortCapLabel?.let { return it }
        }
        return label
    }
}

/**
 * Multi-source popup model for a single key in the Visual Layout Studio.
 *
 * When [isExplicit] is `false`, the key uses standard HeliBoard auto-popup resolution and
 * [languagePopups], [numberPopup], and [symbolPopup] reflect the live preview resolved from the
 * language/symbols/number-row sources. Once edited, [isExplicit] flips to `true` and the key
 * compiles with `"explicitPopup": true` so the live keyboard renders exclusively these popups.
 */
data class VisualKeyPopups(
    val layoutPopups: List<VisualPopupItem> = emptyList(),
    val languagePopups: List<VisualPopupItem> = emptyList(),
    val numberPopup: VisualPopupItem? = null,
    val symbolPopup: VisualPopupItem? = null,
    val mainHintItemId: String? = null,
    val isExplicit: Boolean = false,
) {
    /** Ordered, label-deduplicated list of all active popups, with [mainHintItemId] placed first. */
    fun allItemsInOrder(): List<VisualPopupItem> {
        val raw = buildList {
            numberPopup?.let { add(it) }
            addAll(layoutPopups)
            symbolPopup?.let { add(it) }
            addAll(languagePopups)
        }
        val deduped = LinkedHashMap<String, VisualPopupItem>()
        for (item in raw) {
            if (item.label.isNotEmpty() && !deduped.containsKey(item.label)) {
                deduped[item.label] = item
            }
        }
        val list = deduped.values.toMutableList()
        if (mainHintItemId != null) {
            val idx = list.indexOfFirst { it.id == mainHintItemId }
            if (idx > 0) {
                val chosen = list.removeAt(idx)
                list.add(0, chosen)
            }
        }
        return list
    }

    /** Top-right corner hint label displayed on the keycap preview. */
    fun primaryHintLabel(): String? {
        val first = allItemsInOrder().firstOrNull() ?: return null
        if (first.keyType == VisualKeyType.ACTION) return first.displayLabel()
        return first.label.takeIf { it.isNotEmpty() }
    }

    fun totalCount(): Int = allItemsInOrder().size
}

/**
 * Immutable representation of a single key inside the Visual Layout Studio.
 *
 * [width] is stored as a relative multiplier where `1.0f` = normal key width (`0.1f` in HeliBoard
 * JSON). Range is `0.5f..3.0f` (or `-1.0f` when preserved from an auto-fill key like `space`).
 */
data class VisualKey(
    val id: String = nextVisualId("k"),
    val label: String,
    val outputText: String? = null,
    val keyCode: Int? = null,
    val width: Float = 1.0f,
    val keyType: VisualKeyType = VisualKeyType.CHARACTER,
    val preservedRawNode: AbstractKeyData? = null,
    val preservedPopup: PopupSet<out AbstractKeyData>? = null,
    val popups: VisualKeyPopups = VisualKeyPopups(),
    val contentEdited: Boolean = false,
) {
    /** Display label rendered on the Studio's WYSIWYG keycap. */
    fun displayCapLabel(): String {
        if (keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(label)?.shortCapLabel?.let { return it }
        }
        return label
    }

    /** Optional pure VectorDrawable icon resource for action/tool keys. */
    @DrawableRes
    fun displayIconResId(): Int? =
        if (keyType == VisualKeyType.ACTION) StudioToolPresets.byJsonLabel(label)?.iconResId else null

    fun displayIconRotationDegrees(): Float =
        if (keyType == VisualKeyType.ACTION) StudioToolPresets.byJsonLabel(label)?.iconRotationDegrees ?: 0f else 0f
}

data class VisualKeyRow(
    val id: String = nextVisualId("r"),
    val keys: List<VisualKey>,
)

data class VisualLayoutState(
    val rows: List<VisualKeyRow>,
    val selectedKeyId: String? = null,
) {
    fun findKeyPosition(keyId: String?): Pair<Int, Int>? {
        if (keyId == null) return null
        rows.forEachIndexed { rIdx, row ->
            val kIdx = row.keys.indexOfFirst { it.id == keyId }
            if (kIdx >= 0) return rIdx to kIdx
        }
        return null
    }

    fun selectedKey(): VisualKey? {
        val (rIdx, kIdx) = findKeyPosition(selectedKeyId) ?: return null
        return rows.getOrNull(rIdx)?.keys?.getOrNull(kIdx)
    }

    fun totalKeyCount(): Int = rows.sumOf { it.keys.size }
}

private val visualIdCounter = AtomicLong(1L)

internal fun nextVisualId(prefix: String): String = "$prefix${visualIdCounter.getAndIncrement()}"

data class ToolKeyPreset(
    val jsonLabel: String,
    val title: String,
    val shortCapLabel: String,
    val keyCode: Int,
    @param:DrawableRes val iconResId: Int? = null,
    val iconRotationDegrees: Float = 0f,
)

object StudioToolPresets {
    // IMPORTANT: Every iconResId here MUST be a pure <vector> drawable (never <rotate>/<selector>),
    // because Compose painterResource() throws IllegalArgumentException on <rotate> XML drawables.
    val all: List<ToolKeyPreset> = listOf(
        ToolKeyPreset(KeyLabel.DELETE, "Delete", "⌫", KeyCode.DELETE, R.drawable.sym_keyboard_delete_rounded),
        ToolKeyPreset(KeyLabel.SHIFT, "Shift", "⇧", KeyCode.SHIFT, R.drawable.ic_arrow_left_rounded, 90f),
        ToolKeyPreset(KeyLabel.ACTION, "Enter", "↵", Constants.CODE_ENTER, R.drawable.sym_keyboard_return_rounded),
        ToolKeyPreset(KeyLabel.SPACE, "Space", "␣", Constants.CODE_SPACE, R.drawable.sym_keyboard_space_rounded),
        ToolKeyPreset(KeyLabel.LANGUAGE_SWITCH, "Language", "Lang", KeyCode.LANGUAGE_SWITCH, R.drawable.sym_keyboard_language_switch_lxx),
        ToolKeyPreset("emoji", "Emoji", "Emoji", KeyCode.EMOJI, R.drawable.sym_keyboard_smiley_rounded),
        ToolKeyPreset("clipboard", "Clipboard", "Clip", KeyCode.CLIPBOARD, R.drawable.sym_keyboard_clipboard_rounded),
        ToolKeyPreset("copy", "Copy", "Copy", KeyCode.CLIPBOARD_COPY, R.drawable.sym_keyboard_copy_rounded),
        ToolKeyPreset("paste", "Paste", "Paste", KeyCode.CLIPBOARD_PASTE, R.drawable.sym_keyboard_paste_rounded),
        ToolKeyPreset("cut", "Cut", "Cut", KeyCode.CLIPBOARD_CUT, R.drawable.sym_keyboard_cut_rounded),
        ToolKeyPreset("undo", "Undo", "Undo", KeyCode.UNDO, R.drawable.ic_undo_rounded),
        ToolKeyPreset("redo", "Redo", "Redo", KeyCode.REDO, R.drawable.ic_redo_rounded),
        ToolKeyPreset("select_all", "Select All", "All", KeyCode.CLIPBOARD_SELECT_ALL, R.drawable.ic_select_all_rounded),
        ToolKeyPreset("clear_clipboard", "Clear Clip", "Clear", KeyCode.CLIPBOARD_CLEAR_HISTORY, R.drawable.sym_keyboard_clear_clipboard_rounded),
        ToolKeyPreset("voice", "Voice", "Voice", KeyCode.VOICE_INPUT, R.drawable.sym_keyboard_voice_rounded),
        ToolKeyPreset("left", "Left", "←", KeyCode.ARROW_LEFT, R.drawable.ic_dpad_left_rounded, 0f),
        ToolKeyPreset("right", "Right", "→", KeyCode.ARROW_RIGHT, R.drawable.ic_dpad_left_rounded, 180f),
        ToolKeyPreset("up", "Up", "↑", KeyCode.ARROW_UP, R.drawable.ic_dpad_left_rounded, 90f),
        ToolKeyPreset("down", "Down", "↓", KeyCode.ARROW_DOWN, R.drawable.ic_dpad_left_rounded, 270f),
        ToolKeyPreset(KeyLabel.TAB, "Tab", "Tab", KeyCode.TAB, R.drawable.sym_keyboard_tab_rounded),
        ToolKeyPreset(KeyLabel.ZWNJ, "ZWNJ", "ZWNJ", KeyCode.ZWNJ, R.drawable.sym_keyboard_zwnj_lxx),
        ToolKeyPreset(KeyLabel.SYMBOL, "Symbols", "?123", KeyCode.SYMBOL, null),
        ToolKeyPreset(KeyLabel.NUMPAD, "Numpad", "123", KeyCode.NUMPAD, R.drawable.sym_keyboard_numpad_key_lxx),
        ToolKeyPreset(KeyLabel.DPAD, "D-Pad", "D-Pad", KeyCode.DPAD, R.drawable.ic_dpad_rounded),
        ToolKeyPreset("settings", "Settings", "Prefs", KeyCode.SETTINGS, R.drawable.sym_keyboard_settings_rounded),
    )

    private val byLabelMap = all.associateBy { it.jsonLabel }

    fun byJsonLabel(label: String): ToolKeyPreset? = byLabelMap[label]
}

data class EmojiCategory(
    val title: String,
    val emojis: List<String>,
)

object StudioEmojiCategories {
    val all: List<EmojiCategory> = listOf(
        EmojiCategory(
            "Smileys",
            listOf(
                "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "😇",
                "🙂", "😉", "😍", "🥰", "😘", "😋", "😜", "🤪", "😎", "🤩",
                "🥳", "😏", "😒", "😞", "😔", "😢", "😭", "😤", "😠", "😡",
                "🤯", "😳", "🥺", "😱", "😴", "🤔", "🫡", "🤗", "🤭", "🤫",
            )
        ),
        EmojiCategory(
            "Gestures",
            listOf(
                "👍", "👎", "👌", "🤌", "✌️", "🤞", "🤟", "🤘", "🤙", "👏",
                "🙌", "🫶", "🤝", "🙏", "💪", "👋", "🤚", "🖐️", "✋", "☝️",
                "👆", "👇", "👈", "👉", "🫵", "✍️", "👀", "🧠", "🫀", "🎉",
            )
        ),
        EmojiCategory(
            "Hearts",
            listOf(
                "❤️", "🧡", "💛", "💚", "🩵", "💙", "💜", "🖤", "🤍", "🤎",
                "💔", "❤️‍🔥", "💕", "💞", "💓", "💗", "💖", "💘", "💝", "✨",
                "⭐", "🌟", "💫", "🔥", "💯", "✅", "❌", "⚡", "🌈", "☀️",
            )
        ),
        EmojiCategory(
            "Objects & Symbols",
            listOf(
                "📌", "📎", "📝", "📅", "⏰", "🔔", "📱", "💻", "⌨️", "🎧",
                "📷", "🎬", "🎵", "🎮", "🏆", "🎯", "💡", "🔑", "🔒", "🚀",
                "✈️", "🚗", "🏠", "☕", "🍕", "🎂", "🌹", "🌸", "🌙", "🕌",
            )
        ),
    )
}
