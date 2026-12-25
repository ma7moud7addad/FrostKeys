// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import com.macboard.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.AbstractKeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyType
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyboardStateSelector
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.PopupSet
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.SimplePopups
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.TextKeyData
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.VariationSelector
import com.macboard.keyboard.latin.common.isEmoji
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import java.util.Locale

/**
 * Pure-Kotlin loader & native HeliBoard JSON compiler for `LayoutType.FUNCTIONAL` bottom-row keys
 * with per-context (`Normal` / `URL` / `Email`) `variation_selector` + `explicitPopup` support.
 */
data class ParsedFunctionalLayout(
    val sideKeysByMode: Map<FunctionalRowMode, List<VisualBottomKey>>,
    val bottomKeysByMode: Map<FunctionalRowMode, List<VisualBottomKey>>,
    val hasRow0PlaceholderByMode: Map<FunctionalRowMode, Boolean>,
)

object FunctionalLayoutSerializer {

    /**
     * Parses a functional layout JSON into per-mode Row 0 side keys (with exact [Row0Side]
     * placement), per-mode Row 1 bottom keys, and per-mode `hasRow0Placeholder` flags.
     *
     * Mirrors `KeyboardParser.getFunctionalKeysBySide`:
     * - If `{"type":"placeholder"}` is present in Row 0 for a mode: keys before it are
     *   [Row0Side.LEFT], keys after it are [Row0Side.RIGHT], and `hasRow0Placeholder = true`.
     * - If `{"type":"placeholder"}` is absent: ALL Row 0 keys are [Row0Side.LEFT] and
     *   `hasRow0Placeholder = false` (never re-injecting `{"type":"placeholder"}`!).
     */
    fun loadFunctionalLayout(
        functionalContent: String,
        popupResolver: PopupSourceResolver? = null,
        showEmojiKey: Boolean = false,
        showLanguageSwitchKey: Boolean = false,
    ): ParsedFunctionalLayout {
        val parsedRows = runCatching {
            LayoutParser.parseJsonString(functionalContent, strict = false)
        }.getOrDefault(emptyList())

        val row0ByMode = LinkedHashMap<FunctionalRowMode, List<VisualBottomKey>>()
        val hasPlaceholderByMode = LinkedHashMap<FunctionalRowMode, Boolean>()
        if (parsedRows.size >= 2) {
            val row0Abstract = parsedRows[parsedRows.lastIndex - 1]
            for (mode in FunctionalRowMode.entries) {
                val (keys, hasPlaceholder) = extractRow0ForMode(row0Abstract, mode, popupResolver)
                row0ByMode[mode] = keys
                hasPlaceholderByMode[mode] = hasPlaceholder
            }
        } else {
            for (mode in FunctionalRowMode.entries) {
                row0ByMode[mode] = listOf(createDefaultShiftSideKey(), createDefaultDeleteSideKey())
                hasPlaceholderByMode[mode] = true
            }
        }

        val bottomAbstractRow = parsedRows.lastOrNull().orEmpty()
        val row1ByMode = FunctionalRowMode.entries.associateWith { mode ->
            extractRow1ForMode(bottomAbstractRow, mode, popupResolver, showEmojiKey, showLanguageSwitchKey)
        }
        return ParsedFunctionalLayout(
            sideKeysByMode = row0ByMode,
            bottomKeysByMode = row1ByMode,
            hasRow0PlaceholderByMode = hasPlaceholderByMode,
        )
    }

    /**
     * Backwards-compatible loader returning per-mode Row 0 and Row 1 maps.
     */
    fun loadFunctionalByMode(
        functionalContent: String,
        popupResolver: PopupSourceResolver? = null,
        showEmojiKey: Boolean = false,
        showLanguageSwitchKey: Boolean = false,
    ): Pair<Map<FunctionalRowMode, List<VisualBottomKey>>, Map<FunctionalRowMode, List<VisualBottomKey>>> {
        val parsed = loadFunctionalLayout(functionalContent, popupResolver, showEmojiKey, showLanguageSwitchKey)
        return parsed.sideKeysByMode to parsed.bottomKeysByMode
    }

    private fun extractRow0ForMode(
        row0Abstract: List<AbstractKeyData>,
        mode: FunctionalRowMode,
        popupResolver: PopupSourceResolver?,
    ): Pair<List<VisualBottomKey>, Boolean> {
        val resolvedNodes = mutableListOf<AbstractKeyData>()
        for (node in row0Abstract) {
            val resolved: AbstractKeyData? = when (node) {
                is KeyboardStateSelector -> when (mode) {
                    FunctionalRowMode.ALPHABET -> node.alphabet ?: node.default
                    FunctionalRowMode.SYMBOLS -> node.symbols ?: node.default
                    FunctionalRowMode.MORE_SYMBOLS -> node.moreSymbols ?: node.default
                    FunctionalRowMode.DPAD -> node.dpad ?: node.default
                }
                else -> node
            }
            if (resolved != null) resolvedNodes.add(resolved)
        }
        val placeholderIdx = resolvedNodes.indexOfFirst { (it as? KeyData)?.type == KeyType.PLACEHOLDER }
        val hasPlaceholder = placeholderIdx >= 0
        val list = mutableListOf<VisualBottomKey>()
        resolvedNodes.forEachIndexed { idx, resolved ->
            if ((resolved as? KeyData)?.type == KeyType.PLACEHOLDER) return@forEachIndexed
            val side = if (hasPlaceholder && idx > placeholderIdx) Row0Side.RIGHT else Row0Side.LEFT
            val sideKey = nodeToSideFunctionalKey(resolved, side, popupResolver) ?: return@forEachIndexed
            list.add(sideKey)
        }
        return list to hasPlaceholder
    }

    /**
     * Backwards-compatible loader returning `ALPHABET` Row 0 + per-mode Row 1.
     */
    fun loadBottomRowsByMode(
        functionalContent: String,
        popupResolver: PopupSourceResolver? = null,
    ): Pair<List<VisualBottomKey>, Map<FunctionalRowMode, List<VisualBottomKey>>> {
        val (row0ByMode, row1ByMode) = loadFunctionalByMode(functionalContent, popupResolver)
        return (row0ByMode[FunctionalRowMode.ALPHABET] ?: emptyList()) to row1ByMode
    }

    private fun extractRow1ForMode(
        bottomAbstractRow: List<AbstractKeyData>,
        mode: FunctionalRowMode,
        popupResolver: PopupSourceResolver?,
        showEmojiKey: Boolean,
        showLanguageSwitchKey: Boolean,
    ): List<VisualBottomKey> {
        val hasZwnj = popupResolver?.hasZwnjKey == true
        val list = mutableListOf<VisualBottomKey>()
        for (node in bottomAbstractRow) {
            if (node is KeyboardStateSelector && (node.emojiKeyEnabled != null || node.languageKeyEnabled != null)) {
                if (mode != FunctionalRowMode.ALPHABET) continue
                val (toggleKind, rawInner, isVisible) = if (node.emojiKeyEnabled != null) {
                    Triple(ConditionalToggleKind.EMOJI, node.emojiKeyEnabled, showEmojiKey)
                } else {
                    Triple(ConditionalToggleKind.LANGUAGE, node.languageKeyEnabled, showLanguageSwitchKey)
                }
                val unwrapped = when (rawInner) {
                    is KeyboardStateSelector -> rawInner.alphabet ?: rawInner.default
                    else -> rawInner
                } ?: continue
                val parsedKey = nodeToVisualBottomKey(unwrapped, popupResolver) ?: continue
                list.add(
                    parsedKey.copy(
                        conditionalToggle = toggleKind,
                        hiddenByPreference = !isVisible,
                    )
                )
                continue
            }
            val resolved: AbstractKeyData? = when (node) {
                is KeyboardStateSelector -> when (mode) {
                    FunctionalRowMode.ALPHABET -> node.alphabet ?: node.default
                    FunctionalRowMode.SYMBOLS -> node.symbols ?: node.default
                    FunctionalRowMode.MORE_SYMBOLS -> node.moreSymbols ?: node.default
                    FunctionalRowMode.DPAD -> node.dpad ?: node.default
                }
                else -> node
            }
            if (resolved == null) continue
            val bottomKey = nodeToVisualBottomKey(resolved, popupResolver) ?: continue
            list.add(bottomKey)
            if (bottomKey.role == BottomKeyRole.SPACE && hasZwnj && mode == FunctionalRowMode.ALPHABET &&
                bottomAbstractRow.none { (it as? KeyData)?.label == KeyLabel.ZWNJ }
            ) {
                list.add(createDefaultZwnjKey())
            }
        }
        return if (list.isEmpty()) createFallbackBottomRow(popupResolver) else list
    }

    /**
     * Backwards-compatible loader returning Row 0 + `ALPHABET` Row 1.
     */
    fun loadBottomRow(
        functionalContent: String,
        popupResolver: PopupSourceResolver? = null,
    ): List<VisualBottomKey> {
        val (row0, byMode) = loadBottomRowsByMode(functionalContent, popupResolver)
        return row0 + (byMode[FunctionalRowMode.ALPHABET] ?: emptyList())
    }

    /**
     * Detects if a Row 1 key represents an Emoji or Language Switch key by its active label.
     */
    fun detectConditionalToggleKind(bk: VisualBottomKey): ConditionalToggleKind? {
        if (bk.conditionalToggle != null) return bk.conditionalToggle
        val lbl = bk.configFor(BottomRowContext.NORMAL).label
        return when (lbl) {
            "emoji" -> ConditionalToggleKind.EMOJI
            KeyLabel.LANGUAGE_SWITCH -> ConditionalToggleKind.LANGUAGE
            else -> null
        }
    }

    /**
     * Compiles per-mode Row 0 side keys and per-mode Row 1 bottom keys (`ALPHABET`, `SYMBOLS`,
     * `MORE_SYMBOLS`, `DPAD`) into 100% valid HeliBoard `LayoutType.FUNCTIONAL` JSON using native
     * `keyboard_state_selector` branches. Respects [hasRow0PlaceholderByMode] and emits conditional
     * `emojiKeyEnabled` / `languageKeyEnabled` wrappers at their exact Studio positions in `ALPHABET`.
     */
    fun compileFunctionalJsonByMode(
        originalFunctionalContent: String,
        row0Keys: List<VisualBottomKey>,
        bottomKeysByMode: Map<FunctionalRowMode, List<VisualBottomKey>>,
        sideKeysByMode: Map<FunctionalRowMode, List<VisualBottomKey>>? = null,
        hasRow0PlaceholderByMode: Map<FunctionalRowMode, Boolean>? = null,
    ): String {
        val originalRows = runCatching {
            LayoutParser.parseJsonString(originalFunctionalContent, strict = false)
        }.getOrDefault(emptyList())

        val effectiveSideByMode: Map<FunctionalRowMode, List<VisualBottomKey>> =
            sideKeysByMode ?: FunctionalRowMode.entries.associateWith { row0Keys.filter { it.functionalRow == 0 } }
        val effectivePlaceholderByMode: Map<FunctionalRowMode, Boolean> =
            hasRow0PlaceholderByMode ?: FunctionalRowMode.entries.associateWith { true }

        val origBottom = originalRows.lastOrNull().orEmpty()
        val origDpadNodes = origBottom.mapNotNull { node ->
            when (node) {
                is KeyboardStateSelector -> {
                    if (node.emojiKeyEnabled != null || node.languageKeyEnabled != null) null
                    else node.dpad ?: node.default
                }
                else -> node
            }
        }
        val hasExplicitZwnjInOrig = origBottom.any { (it as? KeyData)?.label == KeyLabel.ZWNJ }

        val alphaRow1 = bottomKeysByMode[FunctionalRowMode.ALPHABET].orEmpty()
        val symRow1 = bottomKeysByMode[FunctionalRowMode.SYMBOLS].orEmpty()
        val moreRow1 = bottomKeysByMode[FunctionalRowMode.MORE_SYMBOLS].orEmpty()
        val dpadRow1 = bottomKeysByMode[FunctionalRowMode.DPAD].orEmpty()

        val modeJsonKeys = listOf(
            FunctionalRowMode.ALPHABET to "alphabet",
            FunctionalRowMode.SYMBOLS to "symbols",
            FunctionalRowMode.MORE_SYMBOLS to "moreSymbols",
            FunctionalRowMode.DPAD to "dpad",
        )

        val rootArray = buildJsonArray {
            // Preserve any extra leading rows above Row 0 if present (e.g. tablet functional layouts)
            if (originalRows.size > 2) {
                for (rIdx in 0 until originalRows.size - 2) {
                    add(buildJsonArray {
                        originalRows[rIdx].forEach { node -> add(serializeOriginalNode(node)) }
                    })
                }
            }

            // Row 0: per-mode left keys, optional placeholder, per-mode right keys
            add(buildJsonArray {
                for ((mode, stateKey) in modeJsonKeys) {
                    val modeKeys = effectiveSideByMode[mode].orEmpty()
                    val hasPh = effectivePlaceholderByMode[mode] ?: true
                    val leftKeys = if (hasPh) modeKeys.filter { it.row0Side == Row0Side.LEFT } else modeKeys
                    for (leftKey in leftKeys) {
                        add(wrapStateSelector(stateKey, compileBottomKeyToJson(leftKey)))
                    }
                }
                val modesWithPlaceholder = modeJsonKeys.filter { (mode, _) -> effectivePlaceholderByMode[mode] ?: true }
                if (modesWithPlaceholder.size == modeJsonKeys.size) {
                    add(buildJsonObject { put("type", JsonPrimitive("placeholder")) })
                } else if (modesWithPlaceholder.isNotEmpty()) {
                    add(buildJsonObject {
                        put("$", JsonPrimitive("keyboard_state_selector"))
                        for ((_, stateKey) in modesWithPlaceholder) {
                            put(stateKey, buildJsonObject { put("type", JsonPrimitive("placeholder")) })
                        }
                    })
                }
                for ((mode, stateKey) in modeJsonKeys) {
                    val hasPh = effectivePlaceholderByMode[mode] ?: true
                    if (!hasPh) continue
                    val rightKeys = effectiveSideByMode[mode].orEmpty().filter { it.row0Side == Row0Side.RIGHT }
                    for (rightKey in rightKeys) {
                        add(wrapStateSelector(stateKey, compileBottomKeyToJson(rightKey)))
                    }
                }
            })

            // Row 1: isolated per-mode branches via native keyboard_state_selector
            add(buildJsonArray {
                // 1. Alphabet (Main / Shift) branch — conditional emoji/language slots emitted at exact position!
                for (bk in alphaRow1) {
                    if (bk.role == BottomKeyRole.ZWNJ && !bk.isEdited() && !hasExplicitZwnjInOrig) continue
                    val toggleKind = detectConditionalToggleKind(bk)
                    val compiledKey = compileBottomKeyToJson(bk)
                    when (toggleKind) {
                        ConditionalToggleKind.EMOJI ->
                            add(wrapStateSelector("emojiKeyEnabled", wrapStateSelector("alphabet", compiledKey)))
                        ConditionalToggleKind.LANGUAGE ->
                            add(wrapStateSelector("languageKeyEnabled", wrapStateSelector("alphabet", compiledKey)))
                        null ->
                            add(wrapStateSelector("alphabet", compiledKey))
                    }
                }
                // 2. Symbols branch (preserves 1234 Numpad & D-Pad independently!)
                for (bk in symRow1) {
                    if (bk.role == BottomKeyRole.ZWNJ && !bk.isEdited() && !hasExplicitZwnjInOrig) continue
                    add(wrapStateSelector("symbols", compileBottomKeyToJson(bk)))
                }
                // 3. More Symbols branch
                for (bk in moreRow1) {
                    if (bk.role == BottomKeyRole.ZWNJ && !bk.isEdited() && !hasExplicitZwnjInOrig) continue
                    add(wrapStateSelector("moreSymbols", compileBottomKeyToJson(bk)))
                }
                // 4. D-Pad branch
                if (dpadRow1.isNotEmpty()) {
                    for (bk in dpadRow1) {
                        if (bk.role == BottomKeyRole.ZWNJ && !bk.isEdited() && !hasExplicitZwnjInOrig) continue
                        add(wrapStateSelector("dpad", compileBottomKeyToJson(bk)))
                    }
                } else {
                    for (dpadNode in origDpadNodes) {
                        add(wrapStateSelector("dpad", serializeOriginalNode(dpadNode)))
                    }
                }
            })
        }
        return formatJsonPretty(rootArray)
    }

    private fun wrapStateSelector(stateKey: String, inner: JsonElement): JsonObject = buildJsonObject {
        put("$", JsonPrimitive("keyboard_state_selector"))
        put(stateKey, inner)
    }

    /**
     * Backwards-compatible compiler for single-list callers: preserves existing `symbols`/`moreSymbols`/`dpad`
     * from [originalFunctionalContent] while applying [bottomKeys] to Row 0 and `ALPHABET` Row 1.
     */
    fun compileFunctionalJson(
        originalFunctionalContent: String,
        bottomKeys: List<VisualBottomKey>,
    ): String {
        val parsed = loadFunctionalLayout(originalFunctionalContent, null)
        val row0 = bottomKeys.filter { it.functionalRow == 0 }
        val row1Alpha = bottomKeys.filter { it.functionalRow == 1 }
        return compileFunctionalJsonByMode(
            originalFunctionalContent = originalFunctionalContent,
            row0Keys = row0,
            bottomKeysByMode = mapOf(
                FunctionalRowMode.ALPHABET to row1Alpha,
                FunctionalRowMode.SYMBOLS to parsed.bottomKeysByMode[FunctionalRowMode.SYMBOLS].orEmpty(),
                FunctionalRowMode.MORE_SYMBOLS to parsed.bottomKeysByMode[FunctionalRowMode.MORE_SYMBOLS].orEmpty(),
                FunctionalRowMode.DPAD to parsed.bottomKeysByMode[FunctionalRowMode.DPAD].orEmpty(),
            ),
            sideKeysByMode = parsed.sideKeysByMode + (FunctionalRowMode.ALPHABET to row0),
            hasRow0PlaceholderByMode = parsed.hasRow0PlaceholderByMode,
        )
    }

    private fun detectSideRole(node: AbstractKeyData): BottomKeyRole? {
        val kd = node as? KeyData ?: return null
        return when (kd.label) {
            KeyLabel.SHIFT -> BottomKeyRole.SHIFT_SIDE
            KeyLabel.DELETE -> BottomKeyRole.DELETE_SIDE
            else -> null
        }
    }

    private fun nodeToSideFunctionalKey(
        node: AbstractKeyData,
        side: Row0Side,
        popupResolver: PopupSourceResolver?,
    ): VisualBottomKey? {
        val kd = node as? KeyData
        val role = detectSideRole(node)
        if (kd == null || role == null) {
            return nodeToVisualBottomKey(node, popupResolver)?.copy(
                functionalRow = 0,
                row0Side = side,
            )
        }
        val defLabel = if (role == BottomKeyRole.SHIFT_SIDE) KeyLabel.SHIFT else KeyLabel.DELETE
        val defW = 1.5f
        val w = kd.width.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: defW
        val explicitPopups = kd.takeIf { it.explicitPopup }?.let { extractPopupItems(it.popup) }
        return VisualBottomKey(
            role = role,
            functionalRow = 0,
            row0Side = side,
            width = w,
            defaultWidth = defW,
            widthEdited = w != defW,
            supportsContexts = false,
            contexts = mapOf(
                BottomRowContext.NORMAL to BottomRowContextConfig(
                    label = kd.label.ifEmpty { defLabel },
                    keyType = VisualKeyType.ACTION,
                    labelEdited = kd.label.isNotEmpty() && kd.label != defLabel,
                    popups = explicitPopups ?: emptyList(),
                    popupsEdited = explicitPopups != null,
                    defaultLabel = defLabel,
                    defaultKeyType = VisualKeyType.ACTION,
                    defaultPopups = emptyList(),
                )
            ),
            originalJsonNode = node,
        )
    }

    private fun createDefaultShiftSideKey(): VisualBottomKey = VisualBottomKey(
        role = BottomKeyRole.SHIFT_SIDE,
        functionalRow = 0,
        width = 1.5f,
        defaultWidth = 1.5f,
        supportsContexts = false,
        contexts = mapOf(
            BottomRowContext.NORMAL to BottomRowContextConfig(
                label = KeyLabel.SHIFT,
                keyType = VisualKeyType.ACTION,
                defaultLabel = KeyLabel.SHIFT,
                defaultKeyType = VisualKeyType.ACTION,
            )
        ),
    )

    private fun createDefaultDeleteSideKey(): VisualBottomKey = VisualBottomKey(
        role = BottomKeyRole.DELETE_SIDE,
        functionalRow = 0,
        width = 1.5f,
        defaultWidth = 1.5f,
        supportsContexts = false,
        contexts = mapOf(
            BottomRowContext.NORMAL to BottomRowContextConfig(
                label = KeyLabel.DELETE,
                keyType = VisualKeyType.ACTION,
                defaultLabel = KeyLabel.DELETE,
                defaultKeyType = VisualKeyType.ACTION,
            )
        ),
    )

    private fun detectRole(node: AbstractKeyData): BottomKeyRole {
        val primary = when (node) {
            is KeyData -> node
            is VariationSelector -> (node.default as? KeyData) ?: (node.uri as? KeyData) ?: (node.email as? KeyData)
            else -> null
        } ?: return BottomKeyRole.OTHER

        return when {
            primary.label == KeyLabel.SYMBOL_ALPHA || primary.label == KeyLabel.SYMBOL -> BottomKeyRole.SYMBOL_ALPHA
            primary.label == KeyLabel.COMMA || primary.groupId == KeyData.GROUP_COMMA -> BottomKeyRole.COMMA
            primary.label == KeyLabel.NUMPAD -> BottomKeyRole.NUMPAD
            primary.label == KeyLabel.SPACE -> BottomKeyRole.SPACE
            primary.label == KeyLabel.ZWNJ -> BottomKeyRole.ZWNJ
            primary.label == KeyLabel.DPAD -> BottomKeyRole.DPAD
            primary.label == KeyLabel.PERIOD || primary.groupId == KeyData.GROUP_PERIOD -> BottomKeyRole.PERIOD
            primary.label == KeyLabel.ACTION || primary.groupId == KeyData.GROUP_ENTER -> BottomKeyRole.ACTION
            else -> BottomKeyRole.OTHER
        }
    }

    private fun nodeToVisualBottomKey(
        node: AbstractKeyData,
        resolver: PopupSourceResolver?,
    ): VisualBottomKey? {
        val role = detectRole(node)
        val defaultSymbolLabel = resolver?.labelSymbol ?: "?123"
        val defaultCommaLabel = resolver?.labelComma ?: ","
        val defaultPeriodLabel = resolver?.labelPeriod ?: "."

        return when (role) {
            BottomKeyRole.SYMBOL_ALPHA -> {
                val kd = extractBranch(node, BottomRowContext.NORMAL)
                val defW = 1.5f
                val w = kd?.width?.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: defW
                val label = if (kd == null || kd.label == KeyLabel.SYMBOL_ALPHA) defaultSymbolLabel else kd.label
                val edited = kd != null && kd.label != KeyLabel.SYMBOL_ALPHA
                val explicitPopups = kd?.takeIf { it.explicitPopup }?.let { extractPopupItems(it.popup) }
                VisualBottomKey(
                    role = role,
                    width = w,
                    defaultWidth = defW,
                    widthEdited = w != defW,
                    supportsContexts = false,
                    contexts = mapOf(
                        BottomRowContext.NORMAL to BottomRowContextConfig(
                            label = label,
                            keyType = classifyKeyType(label),
                            labelEdited = edited,
                            popups = explicitPopups ?: emptyList(),
                            popupsEdited = explicitPopups != null,
                            defaultLabel = defaultSymbolLabel,
                            defaultKeyType = VisualKeyType.ACTION,
                            defaultPopups = emptyList(),
                        )
                    ),
                    originalJsonNode = node,
                )
            }
            BottomKeyRole.COMMA -> {
                val defNormalPopups = resolver?.resolveCommaPopups(BottomRowContext.NORMAL) ?: defaultCommaPopups(false)
                val defUrlPopups = resolver?.resolveCommaPopups(BottomRowContext.URL) ?: defaultCommaPopups(true)
                val defEmailPopups = resolver?.resolveCommaPopups(BottomRowContext.EMAIL) ?: defaultCommaPopups(true)

                val normalBranch = extractBranch(node, BottomRowContext.NORMAL)
                val urlBranch = extractBranch(node, BottomRowContext.URL)
                val emailBranch = extractBranch(node, BottomRowContext.EMAIL)

                val w = normalBranch?.width?.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: 1.0f
                VisualBottomKey(
                    role = role,
                    width = w,
                    defaultWidth = 1.0f,
                    widthEdited = w != 1.0f,
                    supportsContexts = true,
                    contexts = mapOf(
                        BottomRowContext.NORMAL to buildContextConfig(
                            branch = normalBranch,
                            smartJsonLabel = KeyLabel.COMMA,
                            defaultDisplayLabel = defaultCommaLabel,
                            defaultPopups = defNormalPopups,
                        ),
                        BottomRowContext.URL to buildContextConfig(
                            branch = urlBranch,
                            smartJsonLabel = "/",
                            defaultDisplayLabel = "/",
                            defaultPopups = defUrlPopups,
                        ),
                        BottomRowContext.EMAIL to buildContextConfig(
                            branch = emailBranch,
                            smartJsonLabel = "@",
                            defaultDisplayLabel = "@",
                            defaultPopups = defEmailPopups,
                        ),
                    ),
                    groupId = KeyData.GROUP_COMMA,
                    originalJsonNode = node,
                )
            }
            BottomKeyRole.SPACE -> {
                val kd = extractBranch(node, BottomRowContext.NORMAL)
                val w = kd?.width?.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: -1.0f
                val label = kd?.label?.takeIf { it.isNotEmpty() } ?: KeyLabel.SPACE
                val explicitPopups = kd?.takeIf { it.explicitPopup }?.let { extractPopupItems(it.popup) }
                VisualBottomKey(
                    role = role,
                    width = w,
                    defaultWidth = -1.0f,
                    widthEdited = w != -1.0f,
                    supportsContexts = false,
                    contexts = mapOf(
                        BottomRowContext.NORMAL to BottomRowContextConfig(
                            label = label,
                            keyType = if (label == KeyLabel.SPACE) VisualKeyType.ACTION else classifyKeyType(label),
                            labelEdited = label != KeyLabel.SPACE,
                            popups = explicitPopups ?: emptyList(),
                            popupsEdited = explicitPopups != null,
                            defaultLabel = KeyLabel.SPACE,
                            defaultKeyType = VisualKeyType.ACTION,
                            defaultPopups = emptyList(),
                        )
                    ),
                    originalJsonNode = node,
                )
            }
            BottomKeyRole.ZWNJ -> {
                val kd = extractBranch(node, BottomRowContext.NORMAL)
                val w = kd?.width?.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: 1.0f
                val label = kd?.label?.takeIf { it.isNotEmpty() } ?: KeyLabel.ZWNJ
                val explicitPopups = kd?.takeIf { it.explicitPopup }?.let { extractPopupItems(it.popup) }
                VisualBottomKey(
                    role = role,
                    width = w,
                    defaultWidth = 1.0f,
                    widthEdited = w != 1.0f,
                    supportsContexts = false,
                    contexts = mapOf(
                        BottomRowContext.NORMAL to BottomRowContextConfig(
                            label = label,
                            keyType = if (label == KeyLabel.ZWNJ) VisualKeyType.ACTION else classifyKeyType(label),
                            labelEdited = label != KeyLabel.ZWNJ,
                            popups = explicitPopups ?: emptyList(),
                            popupsEdited = explicitPopups != null,
                            defaultLabel = KeyLabel.ZWNJ,
                            defaultKeyType = VisualKeyType.ACTION,
                            defaultPopups = emptyList(),
                        )
                    ),
                    originalJsonNode = node,
                )
            }
            BottomKeyRole.PERIOD -> {
                val defNormalPopups = resolver?.resolvePunctuationPopups().orEmpty()
                val defTldPopups = resolver?.resolveTldPopups().orEmpty()

                val normalBranch = extractBranch(node, BottomRowContext.NORMAL)
                val urlBranch = extractBranch(node, BottomRowContext.URL)
                val emailBranch = extractBranch(node, BottomRowContext.EMAIL)

                val w = normalBranch?.width?.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: 1.0f
                val flags = normalBranch?.labelFlags ?: 1073741824
                VisualBottomKey(
                    role = role,
                    width = w,
                    defaultWidth = 1.0f,
                    widthEdited = w != 1.0f,
                    supportsContexts = true,
                    contexts = mapOf(
                        BottomRowContext.NORMAL to buildContextConfig(
                            branch = normalBranch,
                            smartJsonLabel = KeyLabel.PERIOD,
                            defaultDisplayLabel = defaultPeriodLabel,
                            defaultPopups = defNormalPopups,
                        ),
                        BottomRowContext.URL to buildContextConfig(
                            branch = urlBranch,
                            smartJsonLabel = ".",
                            defaultDisplayLabel = ".",
                            defaultPopups = defTldPopups,
                            alsoSmartJsonLabel = KeyLabel.PERIOD,
                        ),
                        BottomRowContext.EMAIL to buildContextConfig(
                            branch = emailBranch,
                            smartJsonLabel = ".",
                            defaultDisplayLabel = ".",
                            defaultPopups = defTldPopups,
                            alsoSmartJsonLabel = KeyLabel.PERIOD,
                        ),
                    ),
                    groupId = KeyData.GROUP_PERIOD,
                    labelFlags = flags,
                    originalJsonNode = node,
                )
            }
            BottomKeyRole.ACTION -> {
                val kd = extractBranch(node, BottomRowContext.NORMAL)
                val defW = 1.5f
                val w = kd?.width?.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: defW
                val label = kd?.label?.takeIf { it.isNotEmpty() } ?: KeyLabel.ACTION
                val defPopups = resolver?.resolveActionPopups() ?: listOf(
                    VisualPopupItem(label = "clipboard", keyType = VisualKeyType.ACTION),
                    VisualPopupItem(label = "emoji", keyType = VisualKeyType.ACTION),
                )
                val explicitPopups = kd?.takeIf { it.explicitPopup }?.let { extractPopupItems(it.popup) }
                VisualBottomKey(
                    role = role,
                    width = w,
                    defaultWidth = defW,
                    widthEdited = w != defW,
                    supportsContexts = false,
                    contexts = mapOf(
                        BottomRowContext.NORMAL to BottomRowContextConfig(
                            label = label,
                            keyType = if (label == KeyLabel.ACTION) VisualKeyType.ACTION else classifyKeyType(label),
                            labelEdited = label != KeyLabel.ACTION,
                            popups = explicitPopups ?: defPopups,
                            popupsEdited = explicitPopups != null,
                            defaultLabel = KeyLabel.ACTION,
                            defaultKeyType = VisualKeyType.ACTION,
                            defaultPopups = defPopups,
                        )
                    ),
                    groupId = KeyData.GROUP_ENTER,
                    originalJsonNode = node,
                )
            }
            BottomKeyRole.NUMPAD, BottomKeyRole.DPAD -> {
                val kd = extractBranch(node, BottomRowContext.NORMAL)
                val defLabel = if (role == BottomKeyRole.NUMPAD) KeyLabel.NUMPAD else KeyLabel.DPAD
                val w = kd?.width?.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: 1.0f
                val label = kd?.label?.takeIf { it.isNotEmpty() } ?: defLabel
                val explicitPopups = kd?.takeIf { it.explicitPopup }?.let { extractPopupItems(it.popup) }
                VisualBottomKey(
                    role = role,
                    width = w,
                    defaultWidth = 1.0f,
                    widthEdited = w != 1.0f,
                    supportsContexts = false,
                    contexts = mapOf(
                        BottomRowContext.NORMAL to BottomRowContextConfig(
                            label = label,
                            keyType = if (label == defLabel) VisualKeyType.ACTION else classifyKeyType(label),
                            labelEdited = label != defLabel,
                            popups = explicitPopups ?: emptyList(),
                            popupsEdited = explicitPopups != null,
                            defaultLabel = defLabel,
                            defaultKeyType = VisualKeyType.ACTION,
                            defaultPopups = emptyList(),
                        )
                    ),
                    originalJsonNode = node,
                )
            }
            BottomKeyRole.OTHER -> {
                val kd = extractBranch(node, BottomRowContext.NORMAL) ?: return null
                if (kd.type == KeyType.PLACEHOLDER) {
                    val w = kd.width.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: 1.0f
                    return VisualBottomKey(
                        role = BottomKeyRole.OTHER,
                        functionalRow = 1,
                        width = w,
                        defaultWidth = 1.0f,
                        widthEdited = w != 1.0f,
                        supportsContexts = false,
                        contexts = mapOf(
                            BottomRowContext.NORMAL to BottomRowContextConfig(
                                label = StudioToolPresets.PLACEHOLDER_LABEL,
                                keyType = VisualKeyType.PLACEHOLDER,
                                labelEdited = false,
                                popups = emptyList(),
                                popupsEdited = false,
                                defaultLabel = StudioToolPresets.PLACEHOLDER_LABEL,
                                defaultKeyType = VisualKeyType.PLACEHOLDER,
                                defaultPopups = emptyList(),
                            )
                        ),
                        originalJsonNode = node,
                    )
                }
                val label = kd.label.ifEmpty { "?" }
                val w = kd.width.takeIf { it != 0f }?.let { VisualLayoutSerializer.jsonFractionToRelativeWidth(it) } ?: 1.0f
                val kType = classifyKeyType(label)
                val popups = extractPopupItems(kd.popup)
                VisualBottomKey(
                    role = BottomKeyRole.OTHER,
                    functionalRow = 1,
                    width = w,
                    defaultWidth = 1.0f,
                    widthEdited = w != 1.0f,
                    supportsContexts = false,
                    contexts = mapOf(
                        BottomRowContext.NORMAL to BottomRowContextConfig(
                            label = label,
                            keyType = kType,
                            labelEdited = false,
                            popups = popups,
                            popupsEdited = kd.explicitPopup,
                            defaultLabel = label,
                            defaultKeyType = kType,
                            defaultPopups = popups,
                        )
                    ),
                    originalJsonNode = node,
                )
            }
            BottomKeyRole.SHIFT_SIDE, BottomKeyRole.DELETE_SIDE -> null
        }
    }

    private fun buildContextConfig(
        branch: KeyData?,
        smartJsonLabel: String,
        defaultDisplayLabel: String,
        defaultPopups: List<VisualPopupItem>,
        alsoSmartJsonLabel: String? = null,
    ): BottomRowContextConfig {
        val isSmartDefault = branch == null || branch.label == smartJsonLabel ||
            (alsoSmartJsonLabel != null && branch.label == alsoSmartJsonLabel)
        val displayLabel = if (isSmartDefault) defaultDisplayLabel else branch.label
        val labelEdited = !isSmartDefault
        val explicitPopups = branch?.takeIf { it.explicitPopup }?.let { extractPopupItems(it.popup) }
        return BottomRowContextConfig(
            label = displayLabel,
            keyType = classifyKeyType(displayLabel),
            labelEdited = labelEdited,
            popups = explicitPopups ?: defaultPopups,
            popupsEdited = explicitPopups != null,
            defaultLabel = defaultDisplayLabel,
            defaultKeyType = classifyKeyType(defaultDisplayLabel),
            defaultPopups = defaultPopups,
        )
    }

    private fun extractBranch(node: AbstractKeyData, context: BottomRowContext): KeyData? = when (node) {
        is KeyData -> node
        is VariationSelector -> when (context) {
            BottomRowContext.NORMAL -> node.default as? KeyData
            BottomRowContext.URL -> (node.uri as? KeyData) ?: (node.default as? KeyData)
            BottomRowContext.EMAIL -> (node.email as? KeyData) ?: (node.default as? KeyData)
        }
        else -> null
    }

    private fun compileBottomKeyToJson(key: VisualBottomKey): JsonElement {
        if (!key.isEdited() && key.originalJsonNode != null) {
            return serializeOriginalNode(key.originalJsonNode)
        }
        val widthFraction = if (key.width < 0f) {
            if (key.role == BottomKeyRole.SPACE) null else -1f
        } else {
            VisualLayoutSerializer.relativeWidthToJsonFraction(key.width)
                ?: if (key.role == BottomKeyRole.SPACE) 0.1f else null
        }

        val normalCfg = key.configFor(BottomRowContext.NORMAL)
        if (!key.supportsContexts && normalCfg.keyType == VisualKeyType.PLACEHOLDER) {
            val spacerWidth = widthFraction ?: VisualLayoutSerializer.DEFAULT_KEY_WIDTH_FRACTION
            return buildJsonObject {
                put("type", JsonPrimitive("placeholder"))
                put("width", JsonPrimitive(spacerWidth))
            }
        }

        if (key.supportsContexts) {
            return buildJsonObject {
                put("$", JsonPrimitive("variation_selector"))
                for (ctx in BottomRowContext.entries) {
                    val cfg = key.configFor(ctx)
                    put(ctx.jsonField, compileContextBranch(key, ctx, cfg, widthFraction))
                }
            }
        }

        val cfg = normalCfg
        val effectiveLabel = if (!cfg.labelEdited) {
            when (key.role) {
                BottomKeyRole.SHIFT_SIDE -> KeyLabel.SHIFT
                BottomKeyRole.DELETE_SIDE -> KeyLabel.DELETE
                BottomKeyRole.SYMBOL_ALPHA -> KeyLabel.SYMBOL_ALPHA
                BottomKeyRole.NUMPAD -> KeyLabel.NUMPAD
                BottomKeyRole.SPACE -> KeyLabel.SPACE
                BottomKeyRole.ZWNJ -> KeyLabel.ZWNJ
                BottomKeyRole.DPAD -> KeyLabel.DPAD
                BottomKeyRole.ACTION -> KeyLabel.ACTION
                else -> cfg.label
            }
        } else cfg.label

        return buildJsonObject {
            put("label", JsonPrimitive(effectiveLabel))
            if ((cfg.labelEdited || key.role == BottomKeyRole.OTHER) && key.role != BottomKeyRole.SPACE && cfg.keyType == VisualKeyType.ACTION) {
                put("type", JsonPrimitive("function"))
            } else if (cfg.labelEdited && key.role != BottomKeyRole.SPACE && key.role != BottomKeyRole.OTHER) {
                put("type", JsonPrimitive("function"))
            }
            if (key.groupId != KeyData.GROUP_DEFAULT && cfg.labelEdited) {
                put("groupId", JsonPrimitive(key.groupId))
            }
            if (widthFraction != null) {
                put("width", JsonPrimitive(widthFraction))
            }
            if (cfg.popupsEdited) {
                put("explicitPopup", JsonPrimitive(true))
                serializeExplicitPopups(cfg.popups)?.let { put("popup", it) }
            }
        }
    }

    private fun compileContextBranch(
        key: VisualBottomKey,
        ctx: BottomRowContext,
        cfg: BottomRowContextConfig,
        widthFraction: Float?,
    ): JsonObject {
        val smartLabel = when (key.role) {
            BottomKeyRole.COMMA -> when (ctx) {
                BottomRowContext.NORMAL -> KeyLabel.COMMA
                BottomRowContext.URL -> "/"
                BottomRowContext.EMAIL -> "@"
            }
            BottomKeyRole.PERIOD -> when (ctx) {
                BottomRowContext.NORMAL -> KeyLabel.PERIOD
                BottomRowContext.URL -> "."
                BottomRowContext.EMAIL -> "."
            }
            else -> cfg.defaultLabel
        }
        val effectiveLabel = if (cfg.labelEdited) cfg.label else smartLabel
        val isBuiltInSmartKey = !cfg.labelEdited && (effectiveLabel == KeyLabel.COMMA || effectiveLabel == KeyLabel.PERIOD)

        return buildJsonObject {
            put("label", JsonPrimitive(effectiveLabel))
            if (!isBuiltInSmartKey) {
                put("type", JsonPrimitive("function"))
                if (key.groupId != KeyData.GROUP_DEFAULT) {
                    put("groupId", JsonPrimitive(key.groupId))
                }
            }
            if (key.labelFlags != 0 && key.role == BottomKeyRole.PERIOD) {
                put("labelFlags", JsonPrimitive(key.labelFlags))
            }
            if (widthFraction != null) {
                put("width", JsonPrimitive(widthFraction))
            }
            if (cfg.popupsEdited) {
                put("explicitPopup", JsonPrimitive(true))
                serializeExplicitPopups(cfg.popups)?.let { put("popup", it) }
            }
        }
    }

    private fun serializeExplicitPopups(items: List<VisualPopupItem>): JsonObject? {
        if (items.isEmpty()) return null
        return buildJsonObject {
            put("main", serializePopupItem(items.first()))
            if (items.size > 1) {
                put("relevant", buildJsonArray {
                    items.drop(1).forEach { add(serializePopupItem(it)) }
                })
            }
        }
    }

    private fun serializePopupItem(item: VisualPopupItem): JsonObject = buildJsonObject {
        put("label", JsonPrimitive(item.label))
        if (item.keyType == VisualKeyType.ACTION) {
            put("type", JsonPrimitive("function"))
        }
    }

    private fun serializeOriginalNode(node: AbstractKeyData): JsonElement = when (node) {
        is VariationSelector -> buildJsonObject {
            put("$", JsonPrimitive("variation_selector"))
            node.default?.let { put("default", serializeOriginalNode(it)) }
            node.email?.let { put("email", serializeOriginalNode(it)) }
            node.uri?.let { put("uri", serializeOriginalNode(it)) }
            node.normal?.let { put("normal", serializeOriginalNode(it)) }
            node.password?.let { put("password", serializeOriginalNode(it)) }
            node.date?.let { put("date", serializeOriginalNode(it)) }
            node.time?.let { put("time", serializeOriginalNode(it)) }
            node.datetime?.let { put("datetime", serializeOriginalNode(it)) }
        }
        is KeyboardStateSelector -> buildJsonObject {
            put("$", JsonPrimitive("keyboard_state_selector"))
            node.emojiKeyEnabled?.let { put("emojiKeyEnabled", serializeOriginalNode(it)) }
            node.languageKeyEnabled?.let { put("languageKeyEnabled", serializeOriginalNode(it)) }
            node.symbols?.let { put("symbols", serializeOriginalNode(it)) }
            node.moreSymbols?.let { put("moreSymbols", serializeOriginalNode(it)) }
            node.dpad?.let { put("dpad", serializeOriginalNode(it)) }
            node.alphabet?.let { put("alphabet", serializeOriginalNode(it)) }
            node.default?.let { put("default", serializeOriginalNode(it)) }
            node.emojiSearchAvailable?.let { put("emojiSearchAvailable", serializeOriginalNode(it)) }
        }
        is TextKeyData -> buildJsonObject {
            if (node.label.isNotEmpty()) put("label", JsonPrimitive(node.label))
            if (node.type != null) put("type", JsonPrimitive(node.type.name.lowercase(Locale.US)))
            if (node.groupId != KeyData.GROUP_DEFAULT) put("groupId", JsonPrimitive(node.groupId))
            if (node.labelFlags != 0) put("labelFlags", JsonPrimitive(node.labelFlags))
            if (node.width != 0f) put("width", JsonPrimitive(node.width))
            if (node.explicitPopup) put("explicitPopup", JsonPrimitive(true))
            val items = extractPopupItems(node.popup)
            if (items.isNotEmpty()) {
                serializeExplicitPopups(items)?.let { put("popup", it) }
            }
        }
        else -> buildJsonObject { put("type", JsonPrimitive("placeholder")) }
    }

    private fun extractPopupItems(popup: PopupSet<out AbstractKeyData>): List<VisualPopupItem> {
        val items = mutableListOf<VisualPopupItem>()
        if (popup is SimplePopups) {
            popup.popupKeys.orEmpty().forEach { raw ->
                if (raw.isNotBlank() && !isHeliBoardDirective(raw)) {
                    val cleaned = cleanHeliBoardPopupToken(raw)
                    if (cleaned.isNotEmpty() && !isHeliBoardDirective(cleaned)) {
                        items.add(VisualPopupItem(label = cleaned, keyType = classifyKeyType(cleaned)))
                    }
                }
            }
        } else {
            (popup.main as? KeyData)?.label?.takeIf { it.isNotBlank() && !isHeliBoardDirective(it) }?.let {
                val cleaned = cleanHeliBoardPopupToken(it)
                if (cleaned.isNotEmpty()) items.add(VisualPopupItem(label = cleaned, keyType = classifyKeyType(cleaned)))
            }
            popup.relevant.orEmpty().forEach { rel ->
                (rel as? KeyData)?.label?.takeIf { it.isNotBlank() && !isHeliBoardDirective(it) }?.let {
                    val cleaned = cleanHeliBoardPopupToken(it)
                    if (cleaned.isNotEmpty()) items.add(VisualPopupItem(label = cleaned, keyType = classifyKeyType(cleaned)))
                }
            }
        }
        return items
    }

    private fun classifyKeyType(label: String): VisualKeyType = when {
        StudioToolPresets.byJsonLabel(label) != null -> VisualKeyType.ACTION
        isEmoji(label) -> VisualKeyType.EMOJI
        label.codePointCount(0, label.length) > 1 -> VisualKeyType.PHRASE
        else -> VisualKeyType.CHARACTER
    }

    private fun defaultCommaPopups(includeComma: Boolean): List<VisualPopupItem> {
        val list = mutableListOf(
            VisualPopupItem(label = "clipboard", keyType = VisualKeyType.ACTION),
            VisualPopupItem(label = "emoji", keyType = VisualKeyType.ACTION),
            VisualPopupItem(label = KeyLabel.LANGUAGE_SWITCH, keyType = VisualKeyType.ACTION),
            VisualPopupItem(label = "settings", keyType = VisualKeyType.ACTION),
        )
        if (includeComma) list.add(VisualPopupItem(label = ",", keyType = VisualKeyType.CHARACTER))
        return list
    }

    private fun createDefaultZwnjKey(): VisualBottomKey = VisualBottomKey(
        role = BottomKeyRole.ZWNJ,
        width = 1.0f,
        defaultWidth = 1.0f,
        supportsContexts = false,
        contexts = mapOf(
            BottomRowContext.NORMAL to BottomRowContextConfig(
                label = KeyLabel.ZWNJ,
                keyType = VisualKeyType.ACTION,
                defaultLabel = KeyLabel.ZWNJ,
                defaultKeyType = VisualKeyType.ACTION,
            )
        ),
    )

    private fun createFallbackBottomRow(resolver: PopupSourceResolver?): List<VisualBottomKey> = listOfNotNull(
        nodeToVisualBottomKey(TextKeyData(label = KeyLabel.SYMBOL_ALPHA, width = 0.15f), resolver),
        nodeToVisualBottomKey(
            VariationSelector(
                default = TextKeyData(label = KeyLabel.COMMA),
                email = TextKeyData(label = "@", groupId = KeyData.GROUP_COMMA, type = KeyType.FUNCTION),
                uri = TextKeyData(label = "/", groupId = KeyData.GROUP_COMMA, type = KeyType.FUNCTION),
            ),
            resolver,
        ),
        nodeToVisualBottomKey(TextKeyData(label = KeyLabel.SPACE), resolver),
        if (resolver?.hasZwnjKey == true) createDefaultZwnjKey() else null,
        nodeToVisualBottomKey(TextKeyData(label = KeyLabel.PERIOD, labelFlags = 1073741824), resolver),
        nodeToVisualBottomKey(TextKeyData(label = KeyLabel.ACTION, width = 0.15f), resolver),
    )

    private fun formatJsonPretty(root: JsonArray): String {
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
