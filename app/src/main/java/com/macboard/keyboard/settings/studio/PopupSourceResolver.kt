// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import android.content.Context
import com.macboard.keyboard.keyboard.KeyboardId
import com.macboard.keyboard.keyboard.KeyboardLayoutSet
import com.macboard.keyboard.keyboard.internal.KeyboardParams
import com.macboard.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_NORMAL
import com.macboard.keyboard.keyboard.internal.keyboard_parser.addLocaleKeyTextsToParams
import com.macboard.keyboard.latin.RichInputMethodSubtype
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.SettingsSubtype
import com.macboard.keyboard.latin.utils.LayoutType
import com.macboard.keyboard.latin.utils.LayoutUtils
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.prefs
import java.util.Locale

/**
 * Resolves the 3 automatic HeliBoard popup sources (`Language`, `Number Row`, `Symbols`) for any
 * key `(label, rowIndex, colIndex)` in a given locale/subtype so the Visual Layout Studio can
 * display and edit each popup source independently.
 */
class PopupSourceResolver private constructor(
    private val params: KeyboardParams,
    private val symbolsRows: List<List<String>>,
    private val numberRowLabels: List<String>,
) {
    fun resolveLanguagePriorityPopups(keyLabel: String): List<VisualPopupItem> {
        val raw = params.mLocaleKeyboardInfos.getPriorityPopupKeys(keyLabel).orEmpty()
        val seen = LinkedHashSet<String>()
        val items = mutableListOf<VisualPopupItem>()
        for (entry in raw) {
            if (entry.isBlank() || isHeliBoardDirective(entry)) continue
            val cleaned = cleanHeliBoardPopupToken(entry)
            if (cleaned.isNotEmpty() && !isHeliBoardDirective(cleaned) && seen.add(cleaned)) {
                items.add(VisualPopupItem(label = cleaned, keyType = VisualKeyType.CHARACTER))
            }
        }
        return items
    }

    fun resolveLanguagePopups(keyLabel: String): List<VisualPopupItem> {
        val priorityLabels = resolveLanguagePriorityPopups(keyLabel).map { it.label }.toHashSet()
        val raw = params.mLocaleKeyboardInfos.getPopupKeys(keyLabel).orEmpty()
        val seen = LinkedHashSet<String>()
        val items = mutableListOf<VisualPopupItem>()
        for (entry in raw) {
            if (entry.isBlank() || isHeliBoardDirective(entry)) continue
            val cleaned = cleanHeliBoardPopupToken(entry)
            if (cleaned.isNotEmpty() && !isHeliBoardDirective(cleaned) &&
                cleaned !in priorityLabels && seen.add(cleaned)
            ) {
                items.add(VisualPopupItem(label = cleaned, keyType = VisualKeyType.CHARACTER))
            }
        }
        return items
    }

    fun resolveNumberRowPopup(rowIndex: Int, colIndex: Int): VisualPopupItem? {
        if (rowIndex != 0 || colIndex !in numberRowLabels.indices) return null
        val digit = numberRowLabels[colIndex]
        return if (digit.isNotEmpty()) VisualPopupItem(label = digit, keyType = VisualKeyType.CHARACTER) else null
    }

    fun resolveSymbolPopup(rowIndex: Int, colIndex: Int): VisualPopupItem? {
        val raw = symbolsRows.getOrNull(rowIndex)?.getOrNull(colIndex) ?: return null
        val sym = resolveCurrencyLabel(raw)
        return if (sym.isNotEmpty()) VisualPopupItem(label = sym, keyType = VisualKeyType.CHARACTER) else null
    }

    val labelSymbol: String get() = params.mLocaleKeyboardInfos.labelSymbol.replace("\\?", "?")
    val labelAlphabet: String get() = params.mLocaleKeyboardInfos.labelAlphabet
    val labelShiftSymbol: String get() = params.mLocaleKeyboardInfos.getShiftSymbolLabel(false).replace("\\\\", "\\")
    val labelComma: String get() = params.mLocaleKeyboardInfos.labelComma
    val labelPeriod: String get() = params.mLocaleKeyboardInfos.labelPeriod
    val currencySymbol: String get() = params.mLocaleKeyboardInfos.currencyKey.first
    val hasZwnjKey: Boolean get() = params.mLocaleKeyboardInfos.hasZwnjKey
    val hasNoShiftKey: Boolean get() = params.mId.mSubtype.hasExtraValue(
        com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY
    )

    fun resolveCurrencyLabel(raw: String): String = when (raw) {
        com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.CURRENCY -> currencySymbol
        com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.CURRENCY1 -> params.mLocaleKeyboardInfos.currencyKey.second.getOrElse(0) { currencySymbol }
        com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.CURRENCY2 -> params.mLocaleKeyboardInfos.currencyKey.second.getOrElse(1) { currencySymbol }
        com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.CURRENCY3 -> params.mLocaleKeyboardInfos.currencyKey.second.getOrElse(2) { currencySymbol }
        com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.CURRENCY4 -> params.mLocaleKeyboardInfos.currencyKey.second.getOrElse(3) { currencySymbol }
        com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.CURRENCY5 -> params.mLocaleKeyboardInfos.currencyKey.second.getOrElse(4) { currencySymbol }
        else -> raw
    }

    fun resolvePunctuationPopups(): List<VisualPopupItem> {
        val raw = params.mLocaleKeyboardInfos.getPopupKeys("punctuation").orEmpty()
        val seen = LinkedHashSet<String>()
        val items = mutableListOf<VisualPopupItem>()
        for (entry in raw) {
            if (entry.isBlank() || isHeliBoardDirective(entry)) continue
            val cleaned = cleanHeliBoardPopupToken(entry)
            if (cleaned.isNotEmpty() && !isHeliBoardDirective(cleaned) && seen.add(cleaned)) {
                items.add(VisualPopupItem(label = cleaned, keyType = VisualKeyType.CHARACTER))
            }
        }
        return items
    }

    fun resolveTldPopups(): List<VisualPopupItem> {
        val raw = params.mLocaleKeyboardInfos.tlds
        val seen = LinkedHashSet<String>()
        val items = mutableListOf<VisualPopupItem>()
        for (entry in raw) {
            if (entry.isBlank() || isHeliBoardDirective(entry)) continue
            if (seen.add(entry)) {
                items.add(VisualPopupItem(label = entry, keyType = VisualKeyType.PHRASE))
            }
        }
        return items
    }

    fun resolveCommaPopups(context: BottomRowContext): List<VisualPopupItem> {
        val ctxKey = when (context) {
            BottomRowContext.NORMAL -> com.macboard.keyboard.keyboard.internal.keyboard_parser.CommaPopupOverrideStore.CONTEXT_NORMAL
            BottomRowContext.URL -> com.macboard.keyboard.keyboard.internal.keyboard_parser.CommaPopupOverrideStore.CONTEXT_URL
            BottomRowContext.EMAIL -> com.macboard.keyboard.keyboard.internal.keyboard_parser.CommaPopupOverrideStore.CONTEXT_EMAIL
        }
        val overrideTokens = com.macboard.keyboard.keyboard.internal.keyboard_parser.CommaPopupOverrideStore.getOverride(ctxKey)
        if (overrideTokens != null) {
            return overrideTokens.map { token ->
                val isTool = StudioToolPresets.byJsonLabel(token) != null ||
                    token == com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.LANGUAGE_SWITCH ||
                    token == "one_handed"
                VisualPopupItem(
                    label = token,
                    keyType = if (isTool) VisualKeyType.ACTION else VisualKeyType.CHARACTER,
                )
            }
        }
        val items = mutableListOf(
            VisualPopupItem(label = "clipboard", keyType = VisualKeyType.ACTION),
            VisualPopupItem(label = "emoji", keyType = VisualKeyType.ACTION),
            VisualPopupItem(label = com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.LANGUAGE_SWITCH, keyType = VisualKeyType.ACTION),
            VisualPopupItem(label = "one_handed", keyType = VisualKeyType.ACTION),
            VisualPopupItem(label = "settings", keyType = VisualKeyType.ACTION),
        )
        if (context == BottomRowContext.URL || context == BottomRowContext.EMAIL) {
            items.add(
                VisualPopupItem(
                    label = com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.COMMA,
                    keyType = VisualKeyType.CHARACTER,
                )
            )
        }
        return items
    }

    fun resolveActionPopups(): List<VisualPopupItem> = listOf(
        VisualPopupItem(label = "clipboard", keyType = VisualKeyType.ACTION),
        VisualPopupItem(label = "emoji", keyType = VisualKeyType.ACTION),
    )

    fun resolveDefaultsForKey(
        keyLabel: String,
        rowIndex: Int,
        colIndex: Int,
        layoutPopups: List<VisualPopupItem> = emptyList(),
    ): VisualKeyPopups {
        return VisualKeyPopups(
            layoutPopups = layoutPopups,
            languagePriorityPopups = resolveLanguagePriorityPopups(keyLabel),
            languagePopups = resolveLanguagePopups(keyLabel),
            numberPopup = resolveNumberRowPopup(rowIndex, colIndex),
            symbolPopup = resolveSymbolPopup(rowIndex, colIndex),
            mainHintItemId = null,
            isExplicit = false,
        )
    }

    companion object {
        fun create(
            context: Context,
            locale: Locale,
            subtype: SettingsSubtype? = null,
        ): PopupSourceResolver {
            val params = KeyboardParams()
            val ims = subtype?.toAdditionalSubtype()
                ?: SubtypeSettings.getResourceSubtypesForLocale(locale).firstOrNull()
            params.mId = if (ims != null) {
                KeyboardLayoutSet.getFakeKeyboardId(KeyboardId.ELEMENT_ALPHABET, RichInputMethodSubtype.get(ims))
            } else {
                KeyboardLayoutSet.getFakeKeyboardId(KeyboardId.ELEMENT_ALPHABET)
            }
            val popupSetting = runCatching {
                context.prefs().getString(Settings.PREF_MORE_POPUP_KEYS, com.macboard.keyboard.latin.settings.Defaults.PREF_MORE_POPUP_KEYS)
            }.getOrNull() ?: POPUP_KEYS_NORMAL
            addLocaleKeyTextsToParams(context, params, popupSetting)

            val symbolsLayoutName = subtype?.layoutName(LayoutType.SYMBOLS)
                ?: ims?.let { LayoutType.getLayoutMap(it.getExtraValueOf(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.KEYBOARD_LAYOUT_SET) ?: "")[LayoutType.SYMBOLS] }
                ?: LayoutType.SYMBOLS.name.lowercase(Locale.US)
            val symbolsContent = runCatching {
                LayoutUtils.getContent(LayoutType.SYMBOLS, symbolsLayoutName, context)
            }.getOrNull()
            val symbolsRows: List<List<String>> = if (symbolsContent != null) {
                runCatching {
                    val trimmed = symbolsContent.trimStart()
                    if (trimmed.startsWith("[") || trimmed.startsWith("//")) {
                        LayoutParser.parseJsonString(symbolsContent, strict = false).map { row ->
                            row.mapNotNull { it.compute(params)?.label }
                        }
                    } else {
                        LayoutParser.parseSimpleString(symbolsContent).map { row -> row.map { it.label } }
                    }
                }.getOrDefault(emptyList())
            } else emptyList()

            val localizedNumbers = params.mLocaleKeyboardInfos.localizedNumberKeys
            val useLocalized = runCatching { Settings.getValues()?.mLocalizedNumberRow == true }.getOrDefault(false)
            val numberRowLabels = if (useLocalized && localizedNumbers?.size == 10) {
                localizedNumbers.toList()
            } else {
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
            }

            return PopupSourceResolver(params, symbolsRows, numberRowLabels)
        }
    }
}
