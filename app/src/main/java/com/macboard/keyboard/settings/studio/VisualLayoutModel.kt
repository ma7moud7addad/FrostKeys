// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import androidx.annotation.DrawableRes
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.AbstractKeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyType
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

/**
 * Visual background/tint style type of a key in Layout Studio and HeliBoard JSON (`"type"`).
 * Cycles cleanly: `Normal` -> `Function` -> `Action` -> `Normal`.
 */
enum class VisualKeyStyleType(val displayLabel: String, val jsonType: String) {
    NORMAL("Normal", "normal"),
    FUNCTION("Function", "function"),
    ACTION("Action", "action");

    fun next(): VisualKeyStyleType = when (this) {
        NORMAL -> FUNCTION
        FUNCTION -> ACTION
        ACTION -> NORMAL
    }

    companion object {
        /** Labels that `TextKeyData.getDefaultBackground` maps to `BACKGROUND_TYPE_FUNCTIONAL`. */
        private val DEFAULT_FUNCTIONAL_LABELS = setOf(
            KeyLabel.SYMBOL_ALPHA, KeyLabel.SYMBOL, KeyLabel.ALPHA, KeyLabel.COMMA, KeyLabel.PERIOD,
            KeyLabel.DELETE, KeyLabel.COM, KeyLabel.LANGUAGE_SWITCH, KeyLabel.NUMPAD, KeyLabel.CTRL,
            KeyLabel.ALT, KeyLabel.FN, KeyLabel.META, KeyLabel.EMOJI_SEARCH, KeyLabel.SHIFT,
            "emoji",
        )

        fun fromKeyType(type: KeyType?): VisualKeyStyleType? = when (type) {
            KeyType.CHARACTER, KeyType.NUMERIC -> NORMAL
            KeyType.FUNCTION, KeyType.MODIFIER, KeyType.SYSTEM_GUI, KeyType.LOCK -> FUNCTION
            KeyType.ENTER_EDITING -> ACTION
            else -> null
        }

        /** Matches `TextKeyData.getDefaultBackground` 1:1 for any key label when `type == null`. */
        fun defaultForLabel(label: String): VisualKeyStyleType = when (label) {
            KeyLabel.ACTION -> ACTION
            KeyLabel.SPACE, KeyLabel.ZWNJ -> NORMAL
            in DEFAULT_FUNCTIONAL_LABELS -> FUNCTION
            else -> NORMAL
        }

        fun defaultForBottomRole(role: BottomKeyRole, label: String = ""): VisualKeyStyleType = when (role) {
            BottomKeyRole.ACTION -> ACTION
            BottomKeyRole.SPACE, BottomKeyRole.ZWNJ -> NORMAL
            BottomKeyRole.OTHER -> defaultForLabel(label)
            else -> FUNCTION
        }
    }
}

enum class VisualPopupSource {
    LAYOUT,
    LANGUAGE_PRIORITY,
    LANGUAGE,
    NUMBER_ROW,
    SYMBOLS,
}

/**
 * Returns `true` for internal HeliBoard popup/key metadata directives (such as `!fixedColumnOrder!3`,
 * `!autoColumnOrder!7`, `!needsDividers!`, `!noPanelAutoMoreKey!`, `!hasLabels!`, `!icon/...`,
 * `!code/...`, `!text/...`) while preserving a literal single `"!"` exclamation mark.
 */
fun isHeliBoardDirective(raw: String): Boolean {
    val t = raw.trim()
    return t.length > 1 && t.startsWith("!")
}

/**
 * Unescapes HeliBoard simple-layout escape sequences (`\!`, `\,`, `\%`, `\\`) for display.
 */
fun cleanHeliBoardPopupToken(raw: String): String =
    raw.replace("\\!", "!").replace("\\,", ",").replace("\\%", "%").replace("\\\\", "\\")

/**
 * Resolves all HeliBoard currency placeholders (`$$$`, `$$$1`..`$$$5`) into real locale currency
 * symbols using [resolver], with standard fallback symbols (`£`, `¢`, `€`, `¥`, `¤`).
 */
fun resolveCurrencyPlaceholder(
    raw: String,
    resolver: PopupSourceResolver? = null,
    fallbackPrimary: String = "$",
): String {
    if (resolver != null) return resolver.resolveCurrencyLabel(raw)
    return when (raw) {
        KeyLabel.CURRENCY -> fallbackPrimary
        KeyLabel.CURRENCY1 -> "£"
        KeyLabel.CURRENCY2 -> "¢"
        KeyLabel.CURRENCY3 -> "€"
        KeyLabel.CURRENCY4 -> "¥"
        KeyLabel.CURRENCY5 -> "¤"
        else -> raw
    }
}

/**
 * Single popup entry attached to a [VisualKey].
 */
data class VisualPopupItem(
    val id: String = nextVisualId("p"),
    val label: String,
    val keyType: VisualKeyType = VisualKeyType.CHARACTER,
) {
    fun displayLabel(currencySymbol: String = "$", resolver: PopupSourceResolver? = null): String {
        if (label == KeyLabel.COMMA) return resolver?.labelComma ?: ","
        if (label == KeyLabel.PERIOD) return resolver?.labelPeriod ?: "."
        if (keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(label)?.shortCapLabel?.let { return it }
        }
        val cleaned = cleanHeliBoardPopupToken(label)
        val displayPart = if (!cleaned.startsWith("!")) cleaned.substringBefore("|") else cleaned
        val resolved = resolveCurrencyPlaceholder(displayPart, resolver, currencySymbol)
        return com.macboard.keyboard.latin.common.formatCombiningMarkForDisplay(resolved)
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
    val languagePriorityPopups: List<VisualPopupItem> = emptyList(),
    val languagePopups: List<VisualPopupItem> = emptyList(),
    val numberPopup: VisualPopupItem? = null,
    val symbolPopup: VisualPopupItem? = null,
    val mainHintItemId: String? = null,
    val isExplicit: Boolean = false,
    val languagePriorityPopupsEdited: Boolean = false,
    val languagePopupsEdited: Boolean = false,
) {
    /** Ordered, label-deduplicated list of all active popups, with [mainHintItemId] placed first. */
    fun allItemsInOrder(): List<VisualPopupItem> {
        val raw = buildList {
            addAll(languagePriorityPopups)
            numberPopup?.let { add(it) }
            addAll(layoutPopups)
            symbolPopup?.let { add(it) }
            addAll(languagePopups)
        }
        val deduped = LinkedHashMap<String, VisualPopupItem>()
        for (item in raw) {
            if (item.label.isNotEmpty() && !isHeliBoardDirective(item.label) && !deduped.containsKey(item.label)) {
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

    /** Top-right corner hint label displayed on the keycap preview (skips internal directives & action labels). */
    fun primaryHintLabel(currencySymbol: String = "$", resolver: PopupSourceResolver? = null): String? {
        val first = allItemsInOrder().firstOrNull { it.keyType != VisualKeyType.ACTION } ?: return null
        val lbl = first.displayLabel(currencySymbol, resolver)
        return lbl.takeIf { it.isNotEmpty() && !isHeliBoardDirective(it) }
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
    DPAD,
    EMOJI_BOTTOM,
    CLIPBOARD_BOTTOM;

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
        EMOJI_BOTTOM -> com.macboard.keyboard.latin.utils.LayoutType.EMOJI_BOTTOM
        CLIPBOARD_BOTTOM -> com.macboard.keyboard.latin.utils.LayoutType.CLIPBOARD_BOTTOM
    }

    fun takesSideFunctionalKeys(): Boolean =
        this == MAIN || this == SHIFT || this == SYMBOLS || this == MORE_SYMBOLS || this == DPAD

    fun takesBottomFunctionalRow(): Boolean =
        this == MAIN || this == SHIFT || this == SYMBOLS || this == MORE_SYMBOLS || this == DPAD

    fun functionalRowMode(): FunctionalRowMode = when (this) {
        SYMBOLS -> FunctionalRowMode.SYMBOLS
        MORE_SYMBOLS -> FunctionalRowMode.MORE_SYMBOLS
        DPAD -> FunctionalRowMode.DPAD
        else -> FunctionalRowMode.ALPHABET
    }
}

/**
 * Mode selector for `LayoutType.FUNCTIONAL` Row 1 (Bottom Functional Row) so editing Main's
 * bottom row never leaks into Symbols, More Symbols, or D-Pad.
 */
enum class FunctionalRowMode {
    ALPHABET,
    SYMBOLS,
    MORE_SYMBOLS,
    DPAD,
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
        val first = popups.firstOrNull { it.keyType != VisualKeyType.ACTION && !isHeliBoardDirective(it.label) }
            ?: return null
        val cleaned = cleanHeliBoardPopupToken(first.label)
        return cleaned.takeIf { it.isNotEmpty() && !isHeliBoardDirective(it) }
    }

    fun resetToDefault(): BottomRowContextConfig = copy(
        label = defaultLabel,
        keyType = defaultKeyType,
        labelEdited = false,
        popups = defaultPopups,
        popupsEdited = false,
    )
}

enum class Row0Side {
    LEFT,
    RIGHT,
}

enum class ConditionalToggleKind {
    EMOJI,
    LANGUAGE,
}

/**
 * Editable key in `LayoutType.FUNCTIONAL`:
 * - [functionalRow] == 0: Row 0 side keys (placed on [Row0Side.LEFT] or [Row0Side.RIGHT] of last content row)
 * - [functionalRow] == 1: Row 1 bottom functional row (`?123`/`ABC`, Comma, Space, ZWNJ, Period, Enter)
 */
data class VisualBottomKey(
    val id: String = nextVisualId("bk"),
    val role: BottomKeyRole,
    val functionalRow: Int = 1,
    val row0Side: Row0Side = if (role == BottomKeyRole.DELETE_SIDE) Row0Side.RIGHT else Row0Side.LEFT,
    val width: Float, // -1f = Auto/Fill (Space), or 0.2f..3.0f
    val defaultWidth: Float,
    val widthEdited: Boolean = false,
    val supportsContexts: Boolean,
    val contexts: Map<BottomRowContext, BottomRowContextConfig>,
    val groupId: Int = com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyData.GROUP_DEFAULT,
    val labelFlags: Int = 0,
    val originalJsonNode: AbstractKeyData? = null,
    val conditionalToggle: ConditionalToggleKind? = null,
    val hiddenByPreference: Boolean = false,
    val styleType: VisualKeyStyleType = VisualKeyStyleType.defaultForBottomRole(
        role,
        contexts[BottomRowContext.NORMAL]?.label ?: "",
    ),
    val defaultStyleType: VisualKeyStyleType = styleType,
    val styleTypeEdited: Boolean = false,
) {
    fun configFor(context: BottomRowContext): BottomRowContextConfig =
        contexts[if (supportsContexts) context else BottomRowContext.NORMAL]
            ?: contexts[BottomRowContext.NORMAL]
            ?: contexts.values.first()

    fun isEdited(): Boolean = widthEdited || styleTypeEdited || contexts.values.any { it.isEdited }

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
        styleType = defaultStyleType,
        styleTypeEdited = false,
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
    val styleType: VisualKeyStyleType = VisualKeyStyleType.defaultForLabel(label),
    val styleTypeEdited: Boolean = false,
    val preservedKeyType: KeyType? = null,
) {
    /** Display label rendered on the Studio's WYSIWYG keycap. */
    fun displayCapLabel(
        shiftLayer: Boolean = false,
        currencySymbol: String = "$",
        resolver: PopupSourceResolver? = null,
    ): String {
        if (keyType == VisualKeyType.PLACEHOLDER) return ""
        if (shiftLayer && shiftLabel != null) {
            if (shiftKeyType == VisualKeyType.ACTION) {
                StudioToolPresets.byJsonLabel(shiftLabel)?.shortCapLabel?.let { return it }
            }
            return formatSpecialDisplayLabel(shiftLabel, currencySymbol, resolver)
        }
        if (keyType == VisualKeyType.ACTION) {
            StudioToolPresets.byJsonLabel(label)?.shortCapLabel?.let { return it }
        }
        return formatSpecialDisplayLabel(label, currencySymbol, resolver)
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

    private fun formatSpecialDisplayLabel(
        raw: String,
        currencySymbol: String,
        resolver: PopupSourceResolver?,
    ): String = when (raw) {
        KeyLabel.CURRENCY,
        KeyLabel.CURRENCY1,
        KeyLabel.CURRENCY2,
        KeyLabel.CURRENCY3,
        KeyLabel.CURRENCY4,
        KeyLabel.CURRENCY5 -> resolveCurrencyPlaceholder(raw, resolver, currencySymbol)
        "!string/label_pause_key" -> "Pause"
        "!string/label_wait_key" -> "Wait"
        "!icon/gifs|!code/-10053" -> "GIF"
        "!icon/stickers|!code/-10054" -> "Stickers"
        "emoji_search" -> "🔍"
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
    val sideKeysByMode: Map<FunctionalRowMode, List<VisualBottomKey>> = emptyMap(),
    val bottomKeysByMode: Map<FunctionalRowMode, List<VisualBottomKey>> = emptyMap(),
    val hasRow0PlaceholderByMode: Map<FunctionalRowMode, Boolean> = emptyMap(),
    val activeFunctionalMode: FunctionalRowMode = FunctionalRowMode.ALPHABET,
    val selectedBottomKeyId: String? = null,
    val activeBottomContext: BottomRowContext = BottomRowContext.NORMAL,
    val baseLayoutName: String = "",
    val rawJsonOverride: String? = null,
    val rawFunctionalJsonOverride: String? = null,
    val showEmojiKey: Boolean = false,
    val showLanguageSwitchKey: Boolean = false,
) {
    fun row0FunctionalKeys(mode: FunctionalRowMode = activeFunctionalMode): List<VisualBottomKey> =
        sideKeysByMode[mode] ?: bottomKeys.filter { it.functionalRow == 0 }

    fun row1FunctionalKeys(mode: FunctionalRowMode = activeFunctionalMode): List<VisualBottomKey> =
        bottomKeysByMode[mode] ?: bottomKeys.filter { it.functionalRow == 1 }

    fun visibleRow1FunctionalKeys(mode: FunctionalRowMode = activeFunctionalMode): List<VisualBottomKey> =
        row1FunctionalKeys(mode).filter { !it.hiddenByPreference }

    fun hasRow0Placeholder(mode: FunctionalRowMode = activeFunctionalMode): Boolean =
        hasRow0PlaceholderByMode[mode] ?: true

    fun effectiveHasRow0PlaceholderByMode(): Map<FunctionalRowMode, Boolean> =
        FunctionalRowMode.entries.associateWith { mode -> hasRow0Placeholder(mode) }

    fun bottomKeysForMode(mode: FunctionalRowMode = activeFunctionalMode): List<VisualBottomKey> =
        row0FunctionalKeys(mode) + visibleRow1FunctionalKeys(mode)

    fun effectiveSideKeysByMode(): Map<FunctionalRowMode, List<VisualBottomKey>> =
        FunctionalRowMode.entries.associateWith { mode -> row0FunctionalKeys(mode) }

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
        bottomKeys.firstOrNull { it.id == id && !it.hiddenByPreference }?.let { return it }
        sideKeysByMode.values.forEach { list ->
            list.firstOrNull { it.id == id && !it.hiddenByPreference }?.let { return it }
        }
        bottomKeysByMode.values.forEach { list ->
            list.firstOrNull { it.id == id && !it.hiddenByPreference }?.let { return it }
        }
        return null
    }

    fun hasShiftLayer(): Boolean =
        rows.any { row -> row.keys.any { it.shiftLabel != null || it.preservedRawNode is com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.ShiftStateSelector } }

    fun hasBottomRowEdits(): Boolean =
        rawFunctionalJsonOverride != null ||
            bottomKeys.any { it.isEdited() } ||
            sideKeysByMode.values.any { list -> list.any { it.isEdited() } } ||
            bottomKeysByMode.values.any { list -> list.any { it.isEdited() } }

    fun totalKeyCount(): Int = rows.sumOf { it.keys.size }
}

/**
 * Pure-Kotlin 1:1 mirror of `KeyboardParser.adjustBottomFunctionalRowAndBaseKeys`:
 * when a page that takes functional keys (e.g. `More Symbols` / `symbols_shifted.txt`) ends with a
 * 2-key row (`[<, >]`), those 2 keys replace `COMMA` and `PERIOD` inside Row 4 (the Bottom Row)
 * instead of rendering as an extra row, and Row 0 side keys (`?123`/`؟٣٢١` + `Delete`) wrap Row 2
 * — producing the exact 4-row layout of the live keyboard.
 */
sealed interface StudioBottomSlot {
    data class Functional(val key: VisualBottomKey) : StudioBottomSlot
    data class MergedContent(val key: VisualKey, val originalRowIndex: Int, val originalKeyIndex: Int) : StudioBottomSlot
}

data class StudioCanvasRowPlan(
    val contentRows: List<VisualKeyRow>,
    val mergedBottomCommaKey: VisualKey?,
    val mergedBottomPeriodKey: VisualKey?,
    val leftEdgeKeys: List<VisualBottomKey>,
    val rightEdgeKeys: List<VisualBottomKey>,
    val hasRow0Placeholder: Boolean = true,
    val bottomSlots: List<StudioBottomSlot>,
) {
    val shiftSideKey: VisualBottomKey?
        get() = (leftEdgeKeys + rightEdgeKeys).firstOrNull { it.role == BottomKeyRole.SHIFT_SIDE }
    val deleteSideKey: VisualBottomKey?
        get() = (leftEdgeKeys + rightEdgeKeys).firstOrNull { it.role == BottomKeyRole.DELETE_SIDE }
    val showLeftShiftOnLastRow: Boolean
        get() = leftEdgeKeys.any { it.role == BottomKeyRole.SHIFT_SIDE }
    val showRightDeleteOnLastRow: Boolean
        get() = rightEdgeKeys.any { it.role == BottomKeyRole.DELETE_SIDE }

    val totalVisualRowCount: Int
        get() = contentRows.size + if (bottomSlots.isNotEmpty()) 1 else 0

    fun keyCountInVisualRow(rowIndex: Int): Int {
        if (rowIndex in contentRows.indices) {
            val base = contentRows[rowIndex].keys.size
            val isLast = rowIndex == contentRows.lastIndex
            val extraLeft = if (isLast) leftEdgeKeys.size else 0
            val extraRight = if (isLast) rightEdgeKeys.size else 0
            return base + extraLeft + extraRight
        }
        if (rowIndex == contentRows.size && bottomSlots.isNotEmpty()) {
            return bottomSlots.size
        }
        return 0
    }

    companion object {
        fun build(
            state: VisualLayoutState,
            functionalKeys: List<VisualBottomKey>,
            activePage: StudioPage,
            hasNoShiftKey: Boolean,
            hasRow0Placeholder: Boolean = state.hasRow0Placeholder(activePage.functionalRowMode()),
        ): StudioCanvasRowPlan {
            val rawRow0 = functionalKeys.filter { it.functionalRow == 0 }
            val visibleRow0 = if (activePage.takesSideFunctionalKeys()) {
                rawRow0.filter { bk ->
                    if (bk.role == BottomKeyRole.SHIFT_SIDE) {
                        activePage == StudioPage.SYMBOLS || activePage == StudioPage.MORE_SYMBOLS || activePage == StudioPage.DPAD || !hasNoShiftKey
                    } else true
                }
            } else emptyList()

            val leftEdgeKeys: List<VisualBottomKey>
            val rightEdgeKeys: List<VisualBottomKey>
            if (!hasRow0Placeholder) {
                // Mirrors KeyboardParser.getFunctionalKeysBySide: when placeholder is omitted,
                // splitAt returns (allKeys, emptyList()) so all Row 0 keys sit on the left side.
                leftEdgeKeys = visibleRow0
                rightEdgeKeys = emptyList()
            } else {
                leftEdgeKeys = visibleRow0.filter { it.row0Side == Row0Side.LEFT }
                rightEdgeKeys = visibleRow0.filter { it.row0Side == Row0Side.RIGHT }
            }

            val row1Keys = functionalKeys.filter { it.functionalRow == 1 && !it.hiddenByPreference }

            val hasTwoKeyBottomMerge = activePage.takesBottomFunctionalRow() &&
                row1Keys.isNotEmpty() &&
                state.rows.size >= 2 &&
                state.rows.last().keys.size == 2

            val contentRows = if (hasTwoKeyBottomMerge) state.rows.dropLast(1) else state.rows
            val mergedComma = if (hasTwoKeyBottomMerge) state.rows.last().keys[0] else null
            val mergedPeriod = if (hasTwoKeyBottomMerge) state.rows.last().keys[1] else null

            val bottomSlots: List<StudioBottomSlot> = if (activePage.takesBottomFunctionalRow() && row1Keys.isNotEmpty()) {
                var replacedComma = false
                var replacedPeriod = false
                val lastRowIdx = state.rows.lastIndex
                row1Keys.map { bk ->
                    when {
                        mergedComma != null && !replacedComma && bk.role == BottomKeyRole.COMMA -> {
                            replacedComma = true
                            StudioBottomSlot.MergedContent(mergedComma, lastRowIdx, 0)
                        }
                        mergedPeriod != null && !replacedPeriod && bk.role == BottomKeyRole.PERIOD -> {
                            replacedPeriod = true
                            StudioBottomSlot.MergedContent(mergedPeriod, lastRowIdx, 1)
                        }
                        else -> StudioBottomSlot.Functional(bk)
                    }
                }
            } else emptyList()

            return StudioCanvasRowPlan(
                contentRows = contentRows,
                mergedBottomCommaKey = mergedComma,
                mergedBottomPeriodKey = mergedPeriod,
                leftEdgeKeys = leftEdgeKeys,
                rightEdgeKeys = rightEdgeKeys,
                hasRow0Placeholder = hasRow0Placeholder,
                bottomSlots = bottomSlots,
            )
        }
    }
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
