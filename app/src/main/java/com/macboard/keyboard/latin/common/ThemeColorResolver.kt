// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.common

import com.macboard.keyboard.latin.common.ColorType.*
import java.util.EnumMap
import java.util.SortedSet
import java.util.TreeSet

/**
 * Pure-Kotlin helpers for theme color override layering, built-in preset deduplication,
 * and collision-free per-theme storage scope names. Kept free of Android framework calls
 * so it can be verified directly on the JVM.
 */
object ThemeColorResolver {
    private val SAFE_ASCII_REGEX = Regex("^[A-Za-z0-9_-]+$")
    private val UNSAFE_CHAR_REGEX = Regex("[^A-Za-z0-9_-]")

    fun mergeMainAndAllColorOverrides(
        explicitMainColors: Map<String, Int>,
        allColorOverrides: Map<ColorType, Int>,
        adjustBackground: ((Int) -> Int)? = null,
    ): EnumMap<ColorType, Int> {
        val merged = EnumMap<ColorType, Int>(ColorType::class.java)

        explicitMainColors["accent"]?.let { accent ->
            merged[TOOL_BAR_KEY_ENABLED_BACKGROUND] = accent
            merged[EMOJI_CATEGORY_SELECTED] = accent
            merged[ACTION_KEY_BACKGROUND] = accent
            merged[ENTER_KEY_BACKGROUND] = accent
            merged[CLIPBOARD_PIN] = accent
            merged[ACTION_KEY_POPUP_KEYS_BACKGROUND] = accent
            if ("gesture" !in explicitMainColors) {
                merged[GESTURE_TRAIL] = accent
            }
        }
        explicitMainColors["gesture"]?.let { gesture ->
            merged[GESTURE_TRAIL] = gesture
        }
        explicitMainColors["background"]?.let { bg ->
            merged[MAIN_BACKGROUND] = bg
            merged[STRIP_BACKGROUND] = bg
            merged[NAVIGATION_BAR] = bg
            if (adjustBackground != null) {
                val adjusted = adjustBackground(bg)
                val doubleAdjusted = adjustBackground(adjusted)
                merged[AUTOFILL_BACKGROUND_CHIP] = adjusted
                merged[GESTURE_PREVIEW] = adjusted
                merged[POPUP_KEYS_BACKGROUND] = adjusted
                merged[KEY_PREVIEW_BACKGROUND] = adjusted
                merged[POPUP_KEY_SELECTED_BACKGROUND] = adjusted
                merged[TOOL_BAR_EXPAND_KEY_BACKGROUND] = doubleAdjusted
                merged[CLIPBOARD_SUGGESTION_BACKGROUND] = doubleAdjusted
            }
        }
        explicitMainColors["keys"]?.let { keys ->
            merged[KEY_BACKGROUND] = keys
            merged[POPUP_WINDOW_BACKGROUND] = keys
            merged[POPUP_KEY_BACKGROUND] = keys
        }
        explicitMainColors["functional_keys"]?.let { func ->
            merged[FUNCTIONAL_KEY_BACKGROUND] = func
            merged[SPECIAL_KEY_BACKGROUND] = func
            merged[EMOJI_SEARCH_BACKGROUND] = func
        }
        explicitMainColors["spacebar"]?.let { space ->
            merged[SPACE_BAR_BACKGROUND] = space
        }
        explicitMainColors["text"]?.let { text ->
            merged[KEY_TEXT] = text
            merged[FUNCTIONAL_KEY_TEXT] = text
            merged[KEY_ICON] = text
            merged[EMOJI_KEY_TEXT] = text
            merged[POPUP_KEY_TEXT] = text
            merged[POPUP_KEY_ICON] = text
            merged[KEY_PREVIEW_TEXT] = text
            merged[EMOJI_SEARCH_TEXT] = text
            merged[CLIPBOARD_SUGGESTION_ICON] = text
            merged[SHIFT_KEY_ICON] = text
            merged[REMOVE_SUGGESTION_ICON] = text
        }
        explicitMainColors["hint_text"]?.let { hint ->
            merged[KEY_HINT_TEXT] = hint
        }
        explicitMainColors["suggestion_text"]?.let { suggestion ->
            merged[SUGGESTION_AUTO_CORRECT] = suggestion
            merged[SUGGESTED_WORD] = suggestion
            merged[SUGGESTION_TYPED_WORD] = suggestion
            merged[SUGGESTION_VALID_WORD] = suggestion
            merged[EMOJI_CATEGORY] = suggestion
            merged[TOOL_BAR_KEY] = suggestion
            merged[TOOL_BAR_EXPAND_KEY] = suggestion
            merged[ONE_HANDED_MODE_BUTTON] = suggestion
        }
        explicitMainColors["spacebar_text"]?.let { spaceText ->
            merged[SPACE_BAR_TEXT] = spaceText
        }

        // Explicit per-token overrides from "Show all colors" always win over main/more overrides.
        merged.putAll(allColorOverrides)
        return merged
    }

    fun mainColorTypeForSetting(colorName: String): ColorType? = when (colorName) {
        "accent" -> ACTION_KEY_BACKGROUND
        "gesture" -> GESTURE_TRAIL
        "background" -> MAIN_BACKGROUND
        "keys" -> KEY_BACKGROUND
        "functional_keys" -> FUNCTIONAL_KEY_BACKGROUND
        "spacebar" -> SPACE_BAR_BACKGROUND
        "text" -> KEY_TEXT
        "hint_text" -> KEY_HINT_TEXT
        "suggestion_text" -> SUGGESTION_AUTO_CORRECT
        "spacebar_text" -> SPACE_BAR_TEXT
        else -> null
    }

    /**
     * Extracts truly user-created theme names from preference keys, always excluding built-in
     * preset IDs (even if the user has saved color overrides for a preset).
     */
    fun filterCustomThemeNames(
        prefKeys: Collection<String>,
        userColorsPrefix: String,
        userAllColorsPrefix: String,
        userMoreColorsPrefix: String,
        builtInThemes: Set<String>,
        selectedTheme: String? = null,
    ): SortedSet<String> {
        val result = TreeSet<String>()
        for (key in prefKeys) {
            val name = when {
                key.startsWith(userColorsPrefix) -> key.substringAfter(userColorsPrefix)
                key.startsWith(userAllColorsPrefix) -> key.substringAfter(userAllColorsPrefix)
                key.startsWith(userMoreColorsPrefix) -> key.substringAfter(userMoreColorsPrefix)
                else -> null
            } ?: continue
            if (name.isNotBlank() && name !in builtInThemes) {
                result.add(name)
            }
        }
        if (!selectedTheme.isNullOrBlank() && selectedTheme !in builtInThemes) {
            result.add(selectedTheme)
        }
        return result
    }

    /**
     * Produces a safe storage scope name for SharedPreferences keys and image filenames.
     * Pure ASCII [A-Za-z0-9_-] names are kept unchanged for backwards compatibility; names
     * containing other characters (spaces, punctuation, non-Latin scripts) get a deterministic
     * hex hash suffix so distinct themes like "My Theme" and "My_Theme" never collide.
     */
    fun safeThemeScopeName(theme: String): String {
        if (theme.isBlank()) return "default"
        if (SAFE_ASCII_REGEX.matches(theme)) return theme
        val sanitized = theme.replace(UNSAFE_CHAR_REGEX, "_").ifBlank { "theme" }
        var hash = 0x811c9dc5.toInt()
        for (ch in theme) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        val hex = (hash.toLong() and 0xffffffffL).toString(16).padStart(8, '0')
        return "${sanitized}_h$hex"
    }
}
