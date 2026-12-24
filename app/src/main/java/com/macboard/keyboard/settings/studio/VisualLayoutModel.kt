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
    PLACEHOLDER,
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
    fun displayLabel(currencySymbol: String = "$"): String {
        if (keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(label)?.shortCapLabel?.let { return it }
        }
        if (label == KeyLabel.CURRENCY) return currencySymbol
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
    fun primaryHintLabel(currencySymbol: String = "$"): String? {
        val first = allItemsInOrder().firstOrNull() ?: return null
        if (first.keyType == VisualKeyType.ACTION) return first.displayLabel(currencySymbol)
        val lbl = first.displayLabel(currencySymbol)
        return lbl.takeIf { it.isNotEmpty() }
    }

    fun totalCount(): Int = allItemsInOrder().size
}

enum class StudioPage {
    MAIN,
    SHIFT,
    SYMBOLS,
    MORE_SYMBOLS,
    NUMBER_ROW,
    NUMBER,
    NUMPAD,
    NUMPAD_LANDSCAPE,
    PHONE,
    PHONE_SYMBOLS,
    DPAD;

    fun toLayoutType(): com.macboard.keyboard.latin.utils.LayoutType = when (this) {
        MAIN, SHIFT -> com.macboard.keyboard.latin.utils.LayoutType.MAIN
        SYMBOLS -> com.macboard.keyboard.latin.utils.LayoutType.SYMBOLS
        MORE_SYMBOLS -> com.macboard.keyboard.latin.utils.LayoutType.MORE_SYMBOLS
        NUMBER_ROW -> com.macboard.keyboard.latin.utils.LayoutType.NUMBER_ROW
        NUMBER -> com.macboard.keyboard.latin.utils.LayoutType.NUMBER
        NUMPAD -> com.macboard.keyboard.latin.utils.LayoutType.NUMPAD
        NUMPAD_LANDSCAPE -> com.macboard.keyboard.latin.utils.LayoutType.NUMPAD_LANDSCAPE
        PHONE -> com.macboard.keyboard.latin.utils.LayoutType.PHONE
        PHONE_SYMBOLS -> com.macboard.keyboard.latin.utils.LayoutType.PHONE_SYMBOLS
        DPAD -> com.macboard.keyboard.latin.utils.LayoutType.DPAD
    }

    fun takesSideFunctionalKeys(): Boolean =
        this == MAIN || this == SHIFT || this == SYMBOLS || this == MORE_SYMBOLS

    fun takesBottomFunctionalRow(): Boolean =
        this == MAIN || this == SHIFT || this == SYMBOLS || this == MORE_SYMBOLS || this == DPAD

    fun functionalRowMode(): FunctionalRowMode = when (this) {
        SYMBOLS -> FunctionalRowMode.SYMBOLS
        MORE_SYMBOLS -> FunctionalRowMode.MORE_SYMBOLS
        else -> FunctionalRowMode.ALPHABET
    }
}

/**
 * Mode selector for `LayoutType.FUNCTIONAL` Row 1 (Bottom Functional Row) so editing Main's
 * bottom row never leaks into Symbols or More Symbols, and Symbols natively exposes `1234` + `D-Pad`.
 */
enum class FunctionalRowMode {
    ALPHABET,
    SYMBOLS,
    MORE_SYMBOLS,
}

/**
 * Drag payload for direct palette-to-keyboard insertion from Tools, Emojis, or Unicodes.
 */
data class PaletteDragItem(
    val label: String,
    val keyType: VisualKeyType,
    val keyCode: Int? = null,
    val displayCap: String = label,
    @param:DrawableRes val iconResId: Int? = null,
    val iconRotationDegrees: Float = 0f,
)

/**
 * Pure-Kotlin helper ("watching eye") that determines the exact set of [LayoutType]s modified
 * across the Studio session (including switching a page's active preset OR editing its content)
 * so Save only writes/binds the layouts that actually changed.
 */
object StudioDirtyTracker {
    fun dirtyLayoutTypes(
        mainController: VisualLayoutStudioController,
        secondaryControllers: Map<com.macboard.keyboard.latin.utils.LayoutType, VisualLayoutStudioController>,
    ): Set<com.macboard.keyboard.latin.utils.LayoutType> = buildSet {
        if (mainController.isMainDirty) add(com.macboard.keyboard.latin.utils.LayoutType.MAIN)
        if (mainController.isBottomRowDirty) add(com.macboard.keyboard.latin.utils.LayoutType.FUNCTIONAL)
        for ((type, ctrl) in secondaryControllers) {
            if (ctrl.isDirty) add(type)
        }
    }
}

enum class BottomRowContext(val jsonField: String) {
    NORMAL("default"),
    URL("uri"),
    EMAIL("email"),
}

enum class BottomKeyRole {
    SHIFT_SIDE,
    DELETE_SIDE,
    SYMBOL_ALPHA,
    COMMA,
    NUMPAD,
    SPACE,
    ZWNJ,
    DPAD,
    PERIOD,
    ACTION,
    OTHER,
}

/**
 * Per-context (`Normal` / `URL` / `Email`) configuration of a single Functional key.
 */
data class BottomRowContextConfig(
    val label: String,
    val keyType: VisualKeyType = VisualKeyType.CHARACTER,
    val labelEdited: Boolean = false,
    val popups: List<VisualPopupItem> = emptyList(),
    val popupsEdited: Boolean = false,
    val defaultLabel: String = label,
    val defaultKeyType: VisualKeyType = keyType,
    val defaultPopups: List<VisualPopupItem> = popups,
) {
    val isEdited: Boolean get() = labelEdited || popupsEdited

    fun primaryHintLabel(): String? {
        val first = popups.firstOrNull() ?: return null
        if (first.keyType == VisualKeyType.ACTION) return first.displayLabel()
        return first.label.takeIf { it.isNotEmpty() }
    }

    fun resetToDefault(): BottomRowContextConfig = copy(
        label = defaultLabel,
        keyType = defaultKeyType,
        labelEdited = false,
        popups = defaultPopups,
        popupsEdited = false,
    )
}

/**
 * Editable key in `LayoutType.FUNCTIONAL`:
 * - [functionalRow] == 0: Row 0 side keys (`SHIFT_SIDE` on left of last row, `DELETE_SIDE` on right)
 * - [functionalRow] == 1: Row 1 bottom functional row (`?123`/`ABC`, Comma, Space, ZWNJ, Period, Enter)
 */
data class VisualBottomKey(
    val id: String = nextVisualId("bk"),
    val role: BottomKeyRole,
    val functionalRow: Int = 1,
    val width: Float, // -1f = Auto/Fill (Space), or 0.2f..3.0f
    val defaultWidth: Float,
    val widthEdited: Boolean = false,
    val supportsContexts: Boolean,
    val contexts: Map<BottomRowContext, BottomRowContextConfig>,
    val groupId: Int = com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyData.GROUP_DEFAULT,
    val labelFlags: Int = 0,
    val originalJsonNode: AbstractKeyData? = null,
) {
    fun configFor(context: BottomRowContext): BottomRowContextConfig =
        contexts[if (supportsContexts) context else BottomRowContext.NORMAL]
            ?: contexts[BottomRowContext.NORMAL]
            ?: contexts.values.first()

    fun isEdited(): Boolean = widthEdited || contexts.values.any { it.isEdited }

    fun displayCapLabel(
        context: BottomRowContext,
        page: StudioPage = StudioPage.MAIN,
        resolver: PopupSourceResolver? = null,
        spaceBarText: String? = null,
    ): String {
        val cfg = configFor(context)
        if (cfg.keyType == VisualKeyType.PLACEHOLDER) return ""
        if (!cfg.labelEdited) {
            if (role == BottomKeyRole.SHIFT_SIDE) {
                return when (page) {
                    StudioPage.SYMBOLS -> resolver?.labelShiftSymbol ?: "=\\<"
                    StudioPage.MORE_SYMBOLS -> resolver?.labelSymbol ?: "?123"
                    else -> "⇧"
                }
            }
            if (role == BottomKeyRole.SYMBOL_ALPHA) {
                return when (page) {
                    StudioPage.MAIN, StudioPage.SHIFT -> resolver?.labelSymbol ?: "?123"
                    else -> resolver?.labelAlphabet ?: "ABC"
                }
            }
            if (role == BottomKeyRole.SPACE && !spaceBarText.isNullOrBlank()) {
                return spaceBarText
            }
            if (role == BottomKeyRole.NUMPAD) return "1234"
            if (role == BottomKeyRole.DPAD) return "❖"
        }
        if (cfg.keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(cfg.label)?.shortCapLabel?.let { return it }
        }
        return when (cfg.label) {
            KeyLabel.SYMBOL_ALPHA -> if (page == StudioPage.MAIN || page == StudioPage.SHIFT) resolver?.labelSymbol ?: "?123" else resolver?.labelAlphabet ?: "ABC"
            KeyLabel.SPACE -> spaceBarText?.takeIf { it.isNotBlank() } ?: "␣"
            KeyLabel.ACTION -> "↵"
            KeyLabel.ZWNJ -> "ZWNJ"
            KeyLabel.NUMPAD -> "1234"
            KeyLabel.DPAD -> "❖"
            else -> cfg.label
        }
    }

    @DrawableRes
    fun displayIconResId(
        context: BottomRowContext,
        page: StudioPage = StudioPage.MAIN,
        spaceBarText: String? = null,
    ): Int? {
        val cfg = configFor(context)
        if (cfg.keyType == VisualKeyType.PLACEHOLDER) return R.drawable.ic_studio_placeholder
        if (!cfg.labelEdited && role == BottomKeyRole.SHIFT_SIDE && (page == StudioPage.SYMBOLS || page == StudioPage.MORE_SYMBOLS)) {
            return null // Show text label `=\<` or `?123` on Symbols / More Symbols
        }
        if (!cfg.labelEdited && role == BottomKeyRole.SPACE && !spaceBarText.isNullOrBlank()) {
            return null // Show user's custom spacebar text (e.g. مسافة / space)
        }
        return if (cfg.keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(cfg.label)?.iconResId
        } else null
    }

    fun displayIconRotationDegrees(
        context: BottomRowContext,
        page: StudioPage = StudioPage.MAIN,
        spaceBarText: String? = null,
    ): Float {
        if (displayIconResId(context, page, spaceBarText) == null) return 0f
        val cfg = configFor(context)
        return if (cfg.keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(cfg.label)?.iconRotationDegrees ?: 0f
        } else 0f
    }

    fun resetToDefault(): VisualBottomKey = copy(
        width = defaultWidth,
        widthEdited = false,
        contexts = contexts.mapValues { (_, cfg) -> cfg.resetToDefault() },
    )
}

/**
 * Immutable representation of a single key inside the Visual Layout Studio.
 *
 * [width] is stored as a relative multiplier where `1.0f` = normal key width (`0.1f` in HeliBoard
 * JSON). Range is `0.2f..3.0f` (or `-1.0f` when preserved from an auto-fill key like `space`).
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
    val shiftLabel: String? = null,
    val shiftKeyType: VisualKeyType = VisualKeyType.CHARACTER,
    val shiftEdited: Boolean = false,
) {
    /** Display label rendered on the Studio's WYSIWYG keycap. */
    fun displayCapLabel(shiftLayer: Boolean = false, currencySymbol: String = "$"): String {
        if (keyType == VisualKeyType.PLACEHOLDER) return ""
        if (shiftLayer && shiftLabel != null) {
            if (shiftKeyType == VisualKeyType.ACTION) {
                StudioToolPresets.byJsonLabel(shiftLabel)?.shortCapLabel?.let { return it }
            }
            return formatSpecialDisplayLabel(shiftLabel, currencySymbol)
        }
        if (keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(label)?.shortCapLabel?.let { return it }
        }
        return formatSpecialDisplayLabel(label, currencySymbol)
    }

    /** Optional pure VectorDrawable icon resource for action/tool keys. */
    @DrawableRes
    fun displayIconResId(shiftLayer: Boolean = false): Int? {
        if (keyType == VisualKeyType.PLACEHOLDER) return null
        if (shiftLayer && shiftLabel != null) {
            return if (shiftKeyType == VisualKeyType.ACTION) StudioToolPresets.byJsonLabel(shiftLabel)?.iconResId else null
        }
        return if (keyType == VisualKeyType.ACTION) StudioToolPresets.byJsonLabel(label)?.iconResId else null
    }

    fun displayIconRotationDegrees(shiftLayer: Boolean = false): Float {
        if (keyType == VisualKeyType.PLACEHOLDER) return 0f
        if (shiftLayer && shiftLabel != null) {
            return if (shiftKeyType == VisualKeyType.ACTION) StudioToolPresets.byJsonLabel(shiftLabel)?.iconRotationDegrees ?: 0f else 0f
        }
        return if (keyType == VisualKeyType.ACTION) StudioToolPresets.byJsonLabel(label)?.iconRotationDegrees ?: 0f else 0f
    }

    private fun formatSpecialDisplayLabel(raw: String, currencySymbol: String): String = when (raw) {
        KeyLabel.CURRENCY -> currencySymbol
        "!string/label_pause_key" -> "Pause"
        "!string/label_wait_key" -> "Wait"
        "\\#" -> "#"
        else -> raw
    }
}

data class VisualKeyRow(
    val id: String = nextVisualId("r"),
    val keys: List<VisualKey>,
)

data class VisualLayoutState(
    val rows: List<VisualKeyRow>,
    val selectedKeyId: String? = null,
    val bottomKeys: List<VisualBottomKey> = emptyList(),
    val bottomKeysByMode: Map<FunctionalRowMode, List<VisualBottomKey>> = emptyMap(),
    val activeFunctionalMode: FunctionalRowMode = FunctionalRowMode.ALPHABET,
    val selectedBottomKeyId: String? = null,
    val activeBottomContext: BottomRowContext = BottomRowContext.NORMAL,
    val baseLayoutName: String = "",
) {
    fun row0FunctionalKeys(): List<VisualBottomKey> = bottomKeys.filter { it.functionalRow == 0 }

    fun row1FunctionalKeys(mode: FunctionalRowMode = activeFunctionalMode): List<VisualBottomKey> =
        bottomKeysByMode[mode] ?: bottomKeys.filter { it.functionalRow == 1 }

    fun bottomKeysForMode(mode: FunctionalRowMode = activeFunctionalMode): List<VisualBottomKey> =
        row0FunctionalKeys() + row1FunctionalKeys(mode)

    fun effectiveBottomKeysByMode(): Map<FunctionalRowMode, List<VisualBottomKey>> =
        FunctionalRowMode.entries.associateWith { mode -> row1FunctionalKeys(mode) }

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

    fun selectedBottomKey(): VisualBottomKey? {
        val id = selectedBottomKeyId ?: return null
        bottomKeys.firstOrNull { it.id == id }?.let { return it }
        bottomKeysByMode.values.forEach { list ->
            list.firstOrNull { it.id == id }?.let { return it }
        }
        return null
    }

    fun hasShiftLayer(): Boolean =
        rows.any { row -> row.keys.any { it.shiftLabel != null || it.preservedRawNode is com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.ShiftStateSelector } }

    fun hasBottomRowEdits(): Boolean =
        bottomKeys.any { it.isEdited() } || bottomKeysByMode.values.any { list -> list.any { it.isEdited() } }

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
    const val PLACEHOLDER_LABEL = "__placeholder__"

    // IMPORTANT: Every iconResId here MUST be a pure <vector> drawable (never <rotate>/<selector>),
    // because Compose painterResource() throws IllegalArgumentException on <rotate> XML drawables.
    val all: List<ToolKeyPreset> = listOf(
        ToolKeyPreset(PLACEHOLDER_LABEL, "Placeholder", "", KeyCode.UNSPECIFIED, R.drawable.ic_studio_placeholder),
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
