// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import android.content.Context
import com.macboard.keyboard.keyboard.internal.keyboard_parser.CommaPopupOverrideStore
import com.macboard.keyboard.keyboard.internal.keyboard_parser.LocaleKeyTextsOverrideStore
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import java.util.Locale

/**
 * Routes language-specific and global smart-key Studio edits into the active root override stores
 * ([LocaleKeyTextsOverrideStore] and [CommaPopupOverrideStore]) so `functional_keys.json` remains
 * pure, compact, and language-agnostic while built-in APK assets remain untouched as Reset backups.
 */
object StudioRootOverrideHelper {
    /**
     * Persists all root-routed edits from [state] for [locale].
     * Returns `true` if at least one per-locale or global root override was written.
     */
    fun persistRootOverrides(
        context: Context,
        locale: Locale,
        state: VisualLayoutState,
        activeLocaleComma: String?,
    ): Boolean {
        var wroteAny = false

        val allFunctionalKeys = state.effectiveBottomKeysByMode().values.flatten() +
            state.effectiveSideKeysByMode().values.flatten()

        // 1. Per-locale PERIOD Normal popups (punctuation) + PERIOD Normal base character override
        val periodKey = allFunctionalKeys.firstOrNull { it.role == BottomKeyRole.PERIOD && it.supportsContexts }
        if (periodKey != null) {
            val normalCfg = periodKey.configFor(BottomRowContext.NORMAL)
            if (normalCfg.popupsEdited) {
                LocaleKeyTextsOverrideStore.setPopupOverride(
                    context = context,
                    locale = locale,
                    popupKey = "punctuation",
                    items = normalCfg.popups.map { it.label },
                )
                wroteAny = true
            }
            if (normalCfg.labelEdited && normalCfg.keyType != VisualKeyType.ACTION) {
                LocaleKeyTextsOverrideStore.setLabelOverride(
                    context = context,
                    locale = locale,
                    labelKey = KeyLabel.PERIOD,
                    value = normalCfg.label,
                )
                wroteAny = true
            }
        }

        // 2. Per-locale COMMA Normal base character override + Global COMMA popups (Normal / URL / Email)
        val commaKey = allFunctionalKeys.firstOrNull { it.role == BottomKeyRole.COMMA && it.supportsContexts }
        if (commaKey != null) {
            val normalCfg = commaKey.configFor(BottomRowContext.NORMAL)
            if (normalCfg.labelEdited && normalCfg.keyType != VisualKeyType.ACTION) {
                LocaleKeyTextsOverrideStore.setLabelOverride(
                    context = context,
                    locale = locale,
                    labelKey = KeyLabel.COMMA,
                    value = normalCfg.label,
                )
                wroteAny = true
            }
            val effectiveCommaForNorm = if (normalCfg.labelEdited && normalCfg.keyType != VisualKeyType.ACTION) {
                normalCfg.label
            } else {
                activeLocaleComma
            }
            for (ctx in BottomRowContext.entries) {
                val cfg = commaKey.configFor(ctx)
                if (cfg.popupsEdited) {
                    val ctxKey = when (ctx) {
                        BottomRowContext.NORMAL -> CommaPopupOverrideStore.CONTEXT_NORMAL
                        BottomRowContext.URL -> CommaPopupOverrideStore.CONTEXT_URL
                        BottomRowContext.EMAIL -> CommaPopupOverrideStore.CONTEXT_EMAIL
                    }
                    val normalizedTokens = cfg.popups.map { item ->
                        if (ctx == BottomRowContext.URL || ctx == BottomRowContext.EMAIL) {
                            CommaPopupOverrideStore.normalizeTokenForStorage(item.label, effectiveCommaForNorm)
                        } else {
                            item.label.trim()
                        }
                    }.filter { it.isNotEmpty() }
                    CommaPopupOverrideStore.setOverride(context, ctxKey, normalizedTokens)
                    wroteAny = true
                }
            }
        }

        // 3. Per-letter Language (priority) popups edited on Main content rows -> per-locale [popup_keys]
        for (row in state.rows) {
            for (key in row.keys) {
                if (key.popups.languagePriorityPopupsEdited && key.label.isNotEmpty() && key.keyType != VisualKeyType.PLACEHOLDER) {
                    LocaleKeyTextsOverrideStore.setPopupOverride(
                        context = context,
                        locale = locale,
                        popupKey = key.label,
                        items = key.popups.languagePriorityPopups.map { it.label },
                    )
                    wroteAny = true
                }
            }
        }

        return wroteAny
    }

    /** Returns `true` if [state] contains any pending root-routed edits. */
    fun hasPendingRootOverrides(state: VisualLayoutState): Boolean {
        val allFunctionalKeys = state.effectiveBottomKeysByMode().values.flatten() +
            state.effectiveSideKeysByMode().values.flatten()
        val periodKey = allFunctionalKeys.firstOrNull { it.role == BottomKeyRole.PERIOD && it.supportsContexts }
        if (periodKey != null) {
            val n = periodKey.configFor(BottomRowContext.NORMAL)
            if (n.popupsEdited || (n.labelEdited && n.keyType != VisualKeyType.ACTION)) return true
        }
        val commaKey = allFunctionalKeys.firstOrNull { it.role == BottomKeyRole.COMMA && it.supportsContexts }
        if (commaKey != null) {
            val n = commaKey.configFor(BottomRowContext.NORMAL)
            if (n.labelEdited && n.keyType != VisualKeyType.ACTION) return true
            if (BottomRowContext.entries.any { commaKey.configFor(it).popupsEdited }) return true
        }
        return state.rows.any { row -> row.keys.any { it.popups.languagePriorityPopupsEdited } }
    }

    /**
     * Clears both per-locale root overrides (`filesDir/locale_key_texts/<lang>.txt`) and global
     * smart-comma popup overrides (`global_comma_popups.json`), restoring untouched built-in APK
     * assets and HeliBoard code defaults instantaneously.
     */
    fun resetAllRootOverrides(context: Context, locale: Locale) {
        LocaleKeyTextsOverrideStore.clearLocaleOverrides(context, locale)
        CommaPopupOverrideStore.clearAll(context)
    }
}
