// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import com.macboard.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.AbstractKeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.AutoTextKeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.CaseSelector
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyType
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.MultiTextKeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.PopupSet
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.ShiftStateSelector
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.SimplePopups
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.TextKeyData
import com.macboard.keyboard.latin.common.isEmoji
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin round-trip loader and compiler between HeliBoard/MacBoard `.txt`/`.json` main
 * layouts and [VisualLayoutState], including Phase 2 multi-source popups & `explicitPopup` support.
 */
object VisualLayoutSerializer {
    const val DEFAULT_KEY_WIDTH_FRACTION = 0.1f
    const val MIN_RELATIVE_WIDTH = 0.2f
    const val MAX_RELATIVE_WIDTH = 3.0f

    /**
     * Loads any built-in or custom `.txt` / `.json` main layout content into a [VisualLayoutState].
     * When [popupResolver] is supplied, non-explicit keys have their `Language`, `Number Row`, and
     * `Symbols` popup sources pre-populated for visual editing and corner-hint previews.
     */
    fun loadFromLayout(
        rawContent: String,
        @Suppress("UNUSED_PARAMETER") locale: Locale? = null,
        popupResolver: PopupSourceResolver? = null,
        bottomKeys: List<VisualBottomKey> = emptyList(),
        baseLayoutName: String = "",
        bottomKeysByMode: Map<FunctionalRowMode, List<VisualBottomKey>> = emptyMap(),
        sideKeysByMode: Map<FunctionalRowMode, List<VisualBottomKey>> = emptyMap(),
        hasRow0PlaceholderByMode: Map<FunctionalRowMode, Boolean> = emptyMap(),
        showEmojiKey: Boolean = false,
        showLanguageSwitchKey: Boolean = false,
    ): VisualLayoutState {
        val trimmed = rawContent.trimStart()
        val parsedRows: List<List<VisualKey>> = if (trimmed.startsWith("[") || trimmed.startsWith("//")) {
            val abstractRows = try {
                LayoutParser.parseJsonString(rawContent, strict = false)
            } catch (_: Exception) {
                LayoutParser.parseSimpleString(rawContent)
            }
            abstractRows.mapIndexed { rIdx, row ->
                row.mapIndexedNotNull { cIdx, node ->
                    abstractToVisualKey(node, rIdx, cIdx, popupResolver)
                }
            }.filter { it.isNotEmpty() }
        } else {
            val simpleRows = LayoutParser.parseSimpleString(rawContent)
            simpleRows.mapIndexed { rIdx, row ->
                row.mapIndexed { cIdx, keyData ->
                    keyDataToVisualKey(keyData, rawNode = null, rowIndex = rIdx, colIndex = cIdx, popupResolver = popupResolver)
                }
            }.filter { it.isNotEmpty() }
        }

        val rows = if (parsedRows.isEmpty()) {
            listOf(VisualKeyRow(keys = listOf(VisualKey(label = "a", keyType = VisualKeyType.CHARACTER))))
        } else {
            parsedRows.map { VisualKeyRow(keys = it) }
        }
        val firstKeyId = rows.firstOrNull()?.keys?.firstOrNull()?.id
        return VisualLayoutState(
            rows = rows,
            selectedKeyId = firstKeyId,
            bottomKeys = bottomKeys,
            sideKeysByMode = sideKeysByMode,
            bottomKeysByMode = bottomKeysByMode,
            hasRow0PlaceholderByMode = hasRow0PlaceholderByMode,
            baseLayoutName = baseLayoutName,
            showEmojiKey = showEmojiKey,
            showLanguageSwitchKey = showLanguageSwitchKey,
        )
    }

    /**
     * Compiles [state] into clean, 100% valid MacBoard/HeliBoard JSON compatible with
     * [LayoutParser.parseJsonString] and `LayoutUtilsCustom.checkLayout`.
     */
    fun compileToHeliBoardJson(state: VisualLayoutState): String {
        val rootArray = buildJsonArray {
            for (row in state.rows) {
                if (row.keys.isEmpty()) continue
                add(buildJsonArray {
                    for (key in row.keys) {
                        add(compileVisualKeyToJson(key))
                    }
                })
            }
        }
        return formatJsonArrayPretty(rootArray)
    }

    fun snapRelativeWidth(raw: Float): Float {
        if (raw < 0f) return -1f
        val clamped = raw.coerceIn(MIN_RELATIVE_WIDTH, MAX_RELATIVE_WIDTH)
        return (clamped * 100f).roundToInt() / 100f
    }

    fun relativeWidthToJsonFraction(relativeWidth: Float): Float? {
        if (relativeWidth < 0f) return -1f
        val clamped = snapRelativeWidth(relativeWidth)
        if (abs(clamped - 1.0f) < 0.0001f) return null
        return ((clamped * DEFAULT_KEY_WIDTH_FRACTION) * 1000f).roundToInt() / 1000f
    }

    fun jsonFractionToRelativeWidth(jsonWidth: Float): Float {
        if (jsonWidth < 0f) return -1f
        if (jsonWidth == 0f) return 1.0f
        val rel = jsonWidth / DEFAULT_KEY_WIDTH_FRACTION
        return snapRelativeWidth(rel)
    }

    private fun abstractToVisualKey(
        node: AbstractKeyData,
        rowIndex: Int,
        colIndex: Int,
        popupResolver: PopupSourceResolver?,
    ): VisualKey? = when (node) {
        is KeyData -> keyDataToVisualKey(node, rawNode = if (node is MultiTextKeyData) node else null, rowIndex, colIndex, popupResolver)
        is ShiftStateSelector -> {
            val base = extractPrimaryKeyData(node.default) ?: extractPrimaryKeyData(node.unshifted) ?: extractPrimaryKeyData(node.manualOrLocked)
            val shifted = extractPrimaryKeyData(node.manualOrLocked) ?: extractPrimaryKeyData(node.shiftedManual) ?: extractPrimaryKeyData(node.shifted)
            if (base != null) {
                keyDataToVisualKey(base, rawNode = node, rowIndex, colIndex, popupResolver).copy(
                    shiftLabel = shifted?.label?.takeIf { it.isNotEmpty() },
                    shiftKeyType = shifted?.label?.let { classifyType(it) } ?: VisualKeyType.CHARACTER,
                )
            } else null
        }
        is CaseSelector -> {
            val base = extractPrimaryKeyData(node.lower) ?: extractPrimaryKeyData(node.upper)
            if (base != null) keyDataToVisualKey(base, rawNode = node, rowIndex, colIndex, popupResolver) else null
        }
        is com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.VariationSelector -> {
            val base = extractPrimaryKeyData(node.default) ?: extractPrimaryKeyData(node.uri) ?: extractPrimaryKeyData(node.email)
            if (base != null) keyDataToVisualKey(base, rawNode = node, rowIndex, colIndex, popupResolver) else null
        }
        is com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyboardStateSelector -> {
            val base = extractPrimaryKeyData(node)
            if (base != null) keyDataToVisualKey(base, rawNode = node, rowIndex, colIndex, popupResolver) else null
        }
        else -> null
    }

    private fun classifyType(label: String): VisualKeyType = when {
        label == StudioToolPresets.PLACEHOLDER_LABEL -> VisualKeyType.PLACEHOLDER
        StudioToolPresets.byJsonLabel(label) != null -> VisualKeyType.ACTION
        isEmoji(label) -> VisualKeyType.EMOJI
        label.codePointCount(0, label.length) > 1 -> VisualKeyType.PHRASE
        else -> VisualKeyType.CHARACTER
    }

    private fun extractPrimaryKeyData(node: AbstractKeyData?): KeyData? = when (node) {
        is KeyData -> node
        is ShiftStateSelector -> extractPrimaryKeyData(node.default) ?: extractPrimaryKeyData(node.manualOrLocked)
        is CaseSelector -> extractPrimaryKeyData(node.lower) ?: extractPrimaryKeyData(node.upper)
        is com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.VariationSelector ->
            extractPrimaryKeyData(node.default) ?: extractPrimaryKeyData(node.uri) ?: extractPrimaryKeyData(node.email)
        is com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyboardStateSelector ->
            extractPrimaryKeyData(node.emojiSearchAvailable)
                ?: extractPrimaryKeyData(node.default)
                ?: extractPrimaryKeyData(node.alphabet)
                ?: extractPrimaryKeyData(node.symbols)
                ?: extractPrimaryKeyData(node.moreSymbols)
                ?: extractPrimaryKeyData(node.dpad)
                ?: extractPrimaryKeyData(node.emojiKeyEnabled)
                ?: extractPrimaryKeyData(node.languageKeyEnabled)
        else -> null
    }

    private fun extractPopupItems(popup: PopupSet<out AbstractKeyData>): List<VisualPopupItem> {
        val items = mutableListOf<VisualPopupItem>()
        if (popup is SimplePopups) {
            popup.popupKeys.orEmpty().forEach { raw ->
                if (raw.isNotBlank() && !isHeliBoardDirective(raw)) {
                    val cleaned = cleanHeliBoardPopupToken(raw)
                    if (cleaned.isNotEmpty() && !isHeliBoardDirective(cleaned)) {
                        items.add(labelToPopupItem(cleaned))
                    }
                }
            }
        } else {
            popup.main?.let { extractPrimaryKeyData(it)?.label }
                ?.takeIf { it.isNotBlank() && !isHeliBoardDirective(it) }
                ?.let { items.add(labelToPopupItem(cleanHeliBoardPopupToken(it))) }
            popup.relevant.orEmpty().forEach { rel ->
                extractPrimaryKeyData(rel)?.label
                    ?.takeIf { it.isNotBlank() && !isHeliBoardDirective(it) }
                    ?.let { items.add(labelToPopupItem(cleanHeliBoardPopupToken(it))) }
            }
        }
        return items
    }

    private fun labelToPopupItem(label: String): VisualPopupItem {
        return VisualPopupItem(label = label, keyType = classifyType(label))
    }

    private fun keyDataToVisualKey(
        key: KeyData,
        rawNode: AbstractKeyData?,
        rowIndex: Int,
        colIndex: Int,
        popupResolver: PopupSourceResolver?,
    ): VisualKey {
        if (key.type == KeyType.PLACEHOLDER) {
            return VisualKey(
                label = StudioToolPresets.PLACEHOLDER_LABEL,
                width = jsonFractionToRelativeWidth(key.width),
                keyType = VisualKeyType.PLACEHOLDER,
                contentEdited = false,
            )
        }
        val rawLabel = key.label
        val splitIdx = if (!rawLabel.startsWith("!")) rawLabel.indexOf('|') else -1
        val displayLabel = if (splitIdx > 0) rawLabel.substring(0, splitIdx) else rawLabel
        val outputText = if (splitIdx > 0) rawLabel.substring(splitIdx + 1) else null

        val preset = StudioToolPresets.byJsonLabel(displayLabel)
        val keyType = when {
            preset != null -> VisualKeyType.ACTION
            isEmoji(displayLabel) -> VisualKeyType.EMOJI
            outputText != null || displayLabel.codePointCount(0, displayLabel.length) > 1 -> VisualKeyType.PHRASE
            else -> VisualKeyType.CHARACTER
        }
        val keyCode = preset?.keyCode ?: key.code.takeIf { it != KeyCode.UNSPECIFIED }
        val defaultStyle = VisualKeyStyleType.defaultForLabel(displayLabel)
        val loadedStyle = VisualKeyStyleType.fromKeyType(key.type)
        val styleType = loadedStyle ?: defaultStyle
        val styleTypeEdited = loadedStyle != null && loadedStyle != defaultStyle
        val rawPopup = key.popup
        val inlinePopupItems = extractPopupItems(rawPopup)
        val hasRawPopup = rawPopup.main != null || !rawPopup.relevant.isNullOrEmpty() ||
            (rawPopup is SimplePopups && !rawPopup.popupKeys.isNullOrEmpty())

        val visualPopups = if (key.explicitPopup) {
            VisualKeyPopups(
                layoutPopups = inlinePopupItems,
                languagePopups = emptyList(),
                numberPopup = null,
                symbolPopup = null,
                mainHintItemId = inlinePopupItems.firstOrNull()?.id,
                isExplicit = true,
            )
        } else if (popupResolver != null) {
            popupResolver.resolveDefaultsForKey(displayLabel, rowIndex, colIndex, inlinePopupItems)
        } else {
            VisualKeyPopups(layoutPopups = inlinePopupItems, isExplicit = false)
        }

        return VisualKey(
            label = displayLabel,
            outputText = outputText,
            keyCode = keyCode,
            width = jsonFractionToRelativeWidth(key.width),
            keyType = keyType,
            preservedRawNode = rawNode,
            preservedPopup = if (hasRawPopup) key.popup else null,
            popups = visualPopups,
            contentEdited = false,
            styleType = styleType,
            styleTypeEdited = styleTypeEdited,
            preservedKeyType = key.type,
        )
    }

    private fun compileVisualKeyToJson(key: VisualKey): JsonElement {
        val widthFraction = relativeWidthToJsonFraction(key.width)
        val styleOverride = if (key.styleTypeEdited) key.styleType else null

        // Preserve selector nodes (e.g. ShiftStateSelector in urdu.json, VariationSelector in number.json, KeyboardStateSelector in emoji_bottom_row.json) untouched if user didn't overwrite
        if (!key.contentEdited && !key.shiftEdited && !key.popups.isExplicit && key.preservedRawNode != null) {
            when (val raw = key.preservedRawNode) {
                is ShiftStateSelector -> return serializeShiftStateSelector(raw, widthFraction, styleOverride)
                is CaseSelector -> return serializeCaseSelector(raw, widthFraction, styleOverride)
                is MultiTextKeyData -> return serializeMultiTextKey(raw, widthFraction, styleOverride)
                is com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.VariationSelector ->
                    return serializeVariationSelector(raw, widthFraction, styleOverride)
                is com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyboardStateSelector ->
                    return serializeKeyboardStateSelector(raw, widthFraction, styleOverride)
                else -> {}
            }
        }

        val baseJson = compileSingleKeyObject(key, widthFraction)

        // If key has a shifted character layer (e.g. edited ShiftStateSelector in urdu.json), emit shift_state_selector
        if (key.shiftLabel != null && key.keyType != VisualKeyType.PLACEHOLDER) {
            return buildJsonObject {
                put("$", JsonPrimitive("shift_state_selector"))
                put("manualOrLocked", buildJsonObject {
                    put("label", JsonPrimitive(key.shiftLabel))
                    val shiftDefault = VisualKeyStyleType.defaultForLabel(key.shiftLabel)
                    if (key.styleType != shiftDefault) {
                        put("type", JsonPrimitive(key.styleType.jsonType))
                    } else if (key.shiftKeyType == VisualKeyType.ACTION && shiftDefault != VisualKeyStyleType.FUNCTION) {
                        put("type", JsonPrimitive("function"))
                    }
                    if (widthFraction != null) {
                        put("width", JsonPrimitive(widthFraction))
                    }
                })
                put("default", baseJson)
            }
        }

        return baseJson
    }

    private fun serializeVariationSelector(
        sel: com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.VariationSelector,
        widthFraction: Float?,
        styleOverride: VisualKeyStyleType? = null,
    ): JsonObject = buildJsonObject {
        put("$", JsonPrimitive("variation_selector"))
        sel.default?.let { put("default", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.email?.let { put("email", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.uri?.let { put("uri", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.normal?.let { put("normal", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.password?.let { put("password", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.date?.let { put("date", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.time?.let { put("time", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.datetime?.let { put("datetime", serializeAbstractNode(it, widthFraction, styleOverride)) }
    }

    private fun serializeKeyboardStateSelector(
        sel: com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyboardStateSelector,
        widthFraction: Float?,
        styleOverride: VisualKeyStyleType? = null,
    ): JsonObject = buildJsonObject {
        put("$", JsonPrimitive("keyboard_state_selector"))
        sel.alphabet?.let { put("alphabet", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.symbols?.let { put("symbols", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.moreSymbols?.let { put("moreSymbols", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.dpad?.let { put("dpad", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.emojiSearchAvailable?.let { put("emojiSearchAvailable", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.emojiKeyEnabled?.let { put("emojiKeyEnabled", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.languageKeyEnabled?.let { put("languageKeyEnabled", serializeAbstractNode(it, widthFraction, styleOverride)) }
        sel.default?.let { put("default", serializeAbstractNode(it, widthFraction, styleOverride)) }
    }

    private fun compileSingleKeyObject(key: VisualKey, widthFraction: Float?): JsonObject {
        if (key.keyType == VisualKeyType.PLACEHOLDER) {
            val spacerWidth = widthFraction ?: DEFAULT_KEY_WIDTH_FRACTION
            return buildJsonObject {
                put("type", JsonPrimitive("placeholder"))
                put("width", JsonPrimitive(spacerWidth))
            }
        }
        val jsonLabel = when {
            key.keyType == VisualKeyType.ACTION -> key.label
            !key.outputText.isNullOrEmpty() && key.outputText != key.label -> "${key.label}|${key.outputText}"
            else -> key.label
        }

        val defaultStyle = VisualKeyStyleType.defaultForLabel(jsonLabel)
        return buildJsonObject {
            put("label", JsonPrimitive(jsonLabel))
            if (key.styleType != defaultStyle) {
                put("type", JsonPrimitive(key.styleType.jsonType))
            } else if (!key.styleTypeEdited && key.preservedKeyType == KeyType.NUMERIC) {
                put("type", JsonPrimitive("numeric"))
            }
            if (widthFraction != null) {
                put("width", JsonPrimitive(widthFraction))
            }
            if (key.popups.isExplicit) {
                put("explicitPopup", JsonPrimitive(true))
                val items = key.popups.allItemsInOrder()
                if (items.isNotEmpty()) {
                    put("popup", buildJsonObject {
                        put("main", serializePopupItem(items.first()))
                        if (items.size > 1) {
                            put("relevant", buildJsonArray {
                                items.drop(1).forEach { add(serializePopupItem(it)) }
                            })
                        }
                    })
                }
            } else {
                key.preservedPopup?.let { popup ->
                    serializePopupSet(popup)?.let { put("popup", it) }
                }
            }
        }
    }

    private fun serializePopupItem(item: VisualPopupItem): JsonObject = buildJsonObject {
        put("label", JsonPrimitive(item.label))
        if (item.keyType == VisualKeyType.ACTION) {
            put("type", JsonPrimitive("function"))
        }
    }

    private fun serializeShiftStateSelector(
        sel: ShiftStateSelector,
        widthFraction: Float?,
        styleOverride: VisualKeyStyleType? = null,
    ): JsonObject =
        buildJsonObject {
            put("$", JsonPrimitive("shift_state_selector"))
            sel.unshifted?.let { put("unshifted", serializeAbstractNode(it, widthFraction, styleOverride)) }
            sel.shifted?.let { put("shifted", serializeAbstractNode(it, widthFraction, styleOverride)) }
            sel.shiftedManual?.let { put("shiftedManual", serializeAbstractNode(it, widthFraction, styleOverride)) }
            sel.shiftedAutomatic?.let { put("shiftedAutomatic", serializeAbstractNode(it, widthFraction, styleOverride)) }
            sel.capsLock?.let { put("capsLock", serializeAbstractNode(it, widthFraction, styleOverride)) }
            sel.manualOrLocked?.let { put("manualOrLocked", serializeAbstractNode(it, widthFraction, styleOverride)) }
            sel.default?.let { put("default", serializeAbstractNode(it, widthFraction, styleOverride)) }
        }

    private fun serializeCaseSelector(
        sel: CaseSelector,
        widthFraction: Float?,
        styleOverride: VisualKeyStyleType? = null,
    ): JsonObject =
        buildJsonObject {
            put("$", JsonPrimitive("case_selector"))
            put("lower", serializeAbstractNode(sel.lower, widthFraction, styleOverride))
            put("upper", serializeAbstractNode(sel.upper, widthFraction, styleOverride))
        }

    private fun serializeMultiTextKey(
        key: MultiTextKeyData,
        widthFraction: Float?,
        styleOverride: VisualKeyStyleType? = null,
    ): JsonObject =
        buildJsonObject {
            put("$", JsonPrimitive("multi_text_key"))
            put("label", JsonPrimitive(key.label))
            put("codePoints", buildJsonArray { key.codePoints.forEach { add(JsonPrimitive(it)) } })
            if (styleOverride != null) {
                if (styleOverride != VisualKeyStyleType.defaultForLabel(key.label)) {
                    put("type", JsonPrimitive(styleOverride.jsonType))
                }
            } else if (key.type != null) {
                put("type", JsonPrimitive(key.type.name.lowercase(Locale.US)))
            }
            val w = widthFraction ?: key.width.takeIf { it != 0f }
            if (w != null) put("width", JsonPrimitive(w))
            serializePopupSet(key.popup)?.let { put("popup", it) }
        }

    private fun serializeAbstractNode(
        node: AbstractKeyData,
        widthOverride: Float?,
        styleOverride: VisualKeyStyleType? = null,
    ): JsonElement = when (node) {
        is ShiftStateSelector -> serializeShiftStateSelector(node, widthOverride, styleOverride)
        is CaseSelector -> serializeCaseSelector(node, widthOverride, styleOverride)
        is MultiTextKeyData -> serializeMultiTextKey(node, widthOverride, styleOverride)
        is TextKeyData -> serializeTextKeyData(node, widthOverride, styleOverride)
        is AutoTextKeyData -> buildJsonObject {
            put("$", JsonPrimitive("auto_text_key"))
            put("label", JsonPrimitive(node.label))
            if (styleOverride != null && styleOverride != VisualKeyStyleType.defaultForLabel(node.label)) {
                put("type", JsonPrimitive(styleOverride.jsonType))
            }
            val w = widthOverride ?: node.width.takeIf { it != 0f }
            if (w != null) put("width", JsonPrimitive(w))
            serializePopupSet(node.popup)?.let { put("popup", it) }
        }
        else -> buildJsonObject { put("label", JsonPrimitive("?")) }
    }

    private fun serializeTextKeyData(
        node: TextKeyData,
        widthOverride: Float?,
        styleOverride: VisualKeyStyleType? = null,
    ): JsonObject =
        buildJsonObject {
            if (node.label.isNotEmpty()) put("label", JsonPrimitive(node.label))
            if (node.code != KeyCode.UNSPECIFIED) put("code", JsonPrimitive(node.code))
            if (styleOverride != null) {
                if (styleOverride != VisualKeyStyleType.defaultForLabel(node.label)) {
                    put("type", JsonPrimitive(styleOverride.jsonType))
                }
            } else if (node.type != null && (node.type != KeyType.CHARACTER || VisualKeyStyleType.defaultForLabel(node.label) != VisualKeyStyleType.NORMAL)) {
                put("type", JsonPrimitive(node.type.name.lowercase(Locale.US)))
            }
            if (node.groupId != KeyData.GROUP_DEFAULT) put("groupId", JsonPrimitive(node.groupId))
            if (node.labelFlags != 0) put("labelFlags", JsonPrimitive(node.labelFlags))
            val w = widthOverride ?: node.width.takeIf { it != 0f }
            if (w != null) put("width", JsonPrimitive(w))
            if (node.explicitPopup) put("explicitPopup", JsonPrimitive(true))
            serializePopupSet(node.popup)?.let { put("popup", it) }
        }

    private fun serializePopupSet(popup: PopupSet<out AbstractKeyData>): JsonObject? {
        if (popup is SimplePopups) {
            val list = popup.popupKeys.orEmpty().filter { it.isNotBlank() }
            if (list.isEmpty()) return null
            return buildJsonObject {
                put("main", buildJsonObject { put("label", JsonPrimitive(list.first())) })
                if (list.size > 1) {
                    put("relevant", buildJsonArray {
                        list.drop(1).forEach { label ->
                            add(buildJsonObject { put("label", JsonPrimitive(label)) })
                        }
                    })
                }
            }
        }
        val hasMain = popup.main != null
        val relevant = popup.relevant.orEmpty()
        if (!hasMain && relevant.isEmpty()) return null
        return buildJsonObject {
            popup.main?.let { put("main", serializeAbstractNode(it, null)) }
            if (relevant.isNotEmpty()) {
                put("relevant", buildJsonArray {
                    relevant.forEach { add(serializeAbstractNode(it, null)) }
                })
            }
        }
    }

    private fun formatJsonArrayPretty(root: JsonArray): String {
        val sb = StringBuilder()
        sb.append("[\n")
        root.forEachIndexed { rIdx, rowEl ->
            val rowArr = rowEl as JsonArray
            sb.append("  [\n")
            rowArr.forEachIndexed { kIdx, keyEl ->
                sb.append("    ").append(keyEl.toString())
                if (kIdx < rowArr.lastIndex) sb.append(",")
                sb.append("\n")
            }
            sb.append("  ]")
            if (rIdx < root.lastIndex) sb.append(",")
            sb.append("\n")
        }
        sb.append("]\n")
        return sb.toString()
    }
}
