// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.AbstractKeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.PopupSet
import com.macboard.keyboard.latin.common.Constants
import java.util.concurrent.atomic.AtomicLong

enum class VisualKeyType {
    CHARACTER,
    ACTION,
    PHRASE,
    EMOJI,
}

/**
 * Immutable representation of a single key inside the Visual Layout Studio.
 *
 * [width] is stored as a relative multiplier where `1.0f` = normal key width (`0.1f` in HeliBoard
 * JSON). Range is `0.5f..3.0f` (or `-1.0f` when preserved from an auto-fill key like `space`).
 * [preservedRawNode] and [preservedPopup] keep existing ShiftStateSelector / CaseSelector /
 * inline popup data untouched when the key's content is not overwritten.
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
    val contentEdited: Boolean = false,
) {
    /** Display label rendered on the Studio's WYSIWYG keycap. */
    fun displayCapLabel(): String {
        if (keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(label)?.shortCapLabel?.let { return it }
        }
        return label
    }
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
)

object StudioToolPresets {
    val all: List<ToolKeyPreset> = listOf(
        ToolKeyPreset(KeyLabel.DELETE, "Delete", "⌫", KeyCode.DELETE),
        ToolKeyPreset(KeyLabel.SHIFT, "Shift", "⇧", KeyCode.SHIFT),
        ToolKeyPreset(KeyLabel.ACTION, "Enter", "↵", Constants.CODE_ENTER),
        ToolKeyPreset(KeyLabel.SPACE, "Space", "␣", Constants.CODE_SPACE),
        ToolKeyPreset(KeyLabel.LANGUAGE_SWITCH, "Language", "🌐", KeyCode.LANGUAGE_SWITCH),
        ToolKeyPreset("emoji", "Emoji", "☺", KeyCode.EMOJI),
        ToolKeyPreset("clipboard", "Clipboard", "📋", KeyCode.CLIPBOARD),
        ToolKeyPreset("copy", "Copy", "Copy", KeyCode.CLIPBOARD_COPY),
        ToolKeyPreset("paste", "Paste", "Paste", KeyCode.CLIPBOARD_PASTE),
        ToolKeyPreset("cut", "Cut", "Cut", KeyCode.CLIPBOARD_CUT),
        ToolKeyPreset("undo", "Undo", "↶", KeyCode.UNDO),
        ToolKeyPreset("redo", "Redo", "↷", KeyCode.REDO),
        ToolKeyPreset("select_all", "Select All", "All", KeyCode.CLIPBOARD_SELECT_ALL),
        ToolKeyPreset("clear_clipboard", "Clear Clip", "Clear", KeyCode.CLIPBOARD_CLEAR_HISTORY),
        ToolKeyPreset("voice", "Voice", "🎤", KeyCode.VOICE_INPUT),
        ToolKeyPreset("left", "Left", "←", KeyCode.ARROW_LEFT),
        ToolKeyPreset("right", "Right", "→", KeyCode.ARROW_RIGHT),
        ToolKeyPreset("up", "Up", "↑", KeyCode.ARROW_UP),
        ToolKeyPreset("down", "Down", "↓", KeyCode.ARROW_DOWN),
        ToolKeyPreset(KeyLabel.TAB, "Tab", "⇥", KeyCode.TAB),
        ToolKeyPreset(KeyLabel.ZWNJ, "ZWNJ", "‌ZWNJ", KeyCode.ZWNJ),
        ToolKeyPreset(KeyLabel.SYMBOL, "Symbols", "?123", KeyCode.SYMBOL),
        ToolKeyPreset(KeyLabel.NUMPAD, "Numpad", "123", KeyCode.NUMPAD),
        ToolKeyPreset(KeyLabel.DPAD, "D-Pad", "✥", KeyCode.DPAD),
        ToolKeyPreset("settings", "Settings", "⚙", KeyCode.SETTINGS),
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
