// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.common

import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import com.macboard.keyboard.latin.common.ColorType.*
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.ThemeSettingsManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ThemeColorIsolationTest {

    private val builtIns = setOf(
        "light", "dark", "darker", "black",
        "dynamic", "dynamic_light", "dynamic_dark",
        "blue_gray", "brown", "chocolate", "cloudy",
        "forest", "indigo", "ocean", "pink", "sand", "violette",
    )

    private class FakeColors(
        private val palette: Map<ColorType, Int>,
        private val fallback: Int = 0xFF112233.toInt(),
    ) : Colors {
        override val themeStyle: String = "Default"
        override val hasKeyBorders: Boolean = true
        override fun get(color: ColorType): Int = palette[color] ?: fallback
        override fun setColor(drawable: Drawable, color: ColorType) = Unit
        override fun setColor(view: ImageView, color: ColorType) = Unit
        override fun setBackground(view: View, color: ColorType) = Unit
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            @Suppress("UNCHECKED_CAST")
            return (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        }
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val updates = linkedMapOf<String, Any?>()
            private val removals = linkedSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) { updates[key] = value; removals.remove(key) } }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) { updates[key] = values?.toSet(); removals.remove(key) } }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) { updates[key] = value; removals.remove(key) } }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) { updates[key] = value; removals.remove(key) } }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) { updates[key] = value; removals.remove(key) } }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) { updates[key] = value; removals.remove(key) } }
            override fun remove(key: String?) = apply { if (key != null) { removals.add(key); updates.remove(key) } }
            override fun clear() = apply { clearAll = true; updates.clear(); removals.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                updates.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
    }

    @Test
    fun editingBuiltInPresetNeverDuplicatesItInCustomThemeList() {
        val prefKeys = setOf(
            "user_colors_dynamic_dark",
            "user_all_colors_dynamic_dark",
            "user_more_colors_dynamic_dark",
            "user_colors_dark",
            "user_more_colors_dynamic",
            "user_more_colors_MyCustomTheme",
            "user_colors_Another Theme",
        )
        val custom = ThemeColorResolver.filterCustomThemeNames(
            prefKeys = prefKeys,
            userColorsPrefix = "user_colors_",
            userAllColorsPrefix = "user_all_colors_",
            userMoreColorsPrefix = "user_more_colors_",
            builtInThemes = builtIns,
            selectedTheme = "dynamic_dark",
        )
        assertEquals(setOf("Another Theme", "MyCustomTheme"), custom)
        assertFalse("dynamic_dark" in custom)
        assertFalse("dark" in custom)
        assertFalse("dynamic" in custom)

        // When a newly-created empty custom theme is selected, it IS included.
        val withEmptySelected = ThemeColorResolver.filterCustomThemeNames(
            prefKeys = emptySet(),
            userColorsPrefix = "user_colors_",
            userAllColorsPrefix = "user_all_colors_",
            userMoreColorsPrefix = "user_more_colors_",
            builtInThemes = builtIns,
            selectedTheme = "FreshCustom",
        )
        assertEquals(setOf("FreshCustom"), withEmptySelected)
    }

    @Test
    fun overlayColorsAppliesAllColorsAndMainOverridesWhilePreservingBaseDefaults() {
        val dynamicBlue = 0xFF8AB4F8.toInt()
        val dynamicBg = 0xFF191C1E.toInt()
        val dynamicKey = 0xFF2D3135.toInt()
        val yellow = 0xFFFFF800.toInt()
        val redAccent = 0xFFFF3B30.toInt()
        val greenKey = 0xFF00C853.toInt()

        val base = FakeColors(
            mapOf(
                GESTURE_TRAIL to dynamicBlue,
                MAIN_BACKGROUND to dynamicBg,
                KEY_BACKGROUND to dynamicKey,
                ENTER_KEY_BACKGROUND to dynamicBlue,
                ACTION_KEY_BACKGROUND to dynamicBlue,
                KEY_TEXT to 0xFFFFFFFF.toInt(),
            )
        )

        // 1. Editing only GESTURE_TRAIL in "Show all colors" on dynamic_dark overrides only GESTURE_TRAIL.
        val allOnly = ThemeColorResolver.mergeMainAndAllColorOverrides(
            explicitMainColors = emptyMap(),
            allColorOverrides = mapOf(GESTURE_TRAIL to yellow),
        )
        val resolvedAllOnly = OverlayColors(base, allOnly)
        assertEquals(yellow, resolvedAllOnly.get(GESTURE_TRAIL))
        assertEquals(dynamicBg, resolvedAllOnly.get(MAIN_BACKGROUND))
        assertEquals(dynamicKey, resolvedAllOnly.get(KEY_BACKGROUND))
        assertEquals(dynamicBlue, resolvedAllOnly.get(ENTER_KEY_BACKGROUND))

        // 2. Main color accent override updates enter/action/gesture, while explicit Show-all-colors GESTURE_TRAIL wins over accent.
        val combined = ThemeColorResolver.mergeMainAndAllColorOverrides(
            explicitMainColors = mapOf("accent" to redAccent, "keys" to greenKey),
            allColorOverrides = mapOf(GESTURE_TRAIL to yellow),
        )
        val resolvedCombined = OverlayColors(base, combined)
        assertEquals(redAccent, resolvedCombined.get(ENTER_KEY_BACKGROUND))
        assertEquals(redAccent, resolvedCombined.get(ACTION_KEY_BACKGROUND))
        assertEquals(greenKey, resolvedCombined.get(KEY_BACKGROUND))
        assertEquals(yellow, resolvedCombined.get(GESTURE_TRAIL))
        assertEquals(dynamicBg, resolvedCombined.get(MAIN_BACKGROUND))
    }

    @Test
    fun safeThemeScopeNamePreservesAsciiAndAvoidsCollisions() {
        assertEquals("dynamic_dark", ThemeColorResolver.safeThemeScopeName("dynamic_dark"))
        assertEquals("light", ThemeColorResolver.safeThemeScopeName("light"))
        assertNotEquals(
            ThemeColorResolver.safeThemeScopeName("My Theme"),
            ThemeColorResolver.safeThemeScopeName("My_Theme"),
        )
        assertNotEquals(
            ThemeColorResolver.safeThemeScopeName("ثيم ١"),
            ThemeColorResolver.safeThemeScopeName("ثيم ٢"),
        )
    }

    @Test
    fun themeSettingsAreStrictlyIsolatedAcrossSwitchResetRenameAndDelete() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putString(Settings.PREF_THEME_COLORS, "dynamic_dark")
            .putBoolean(Settings.PREF_THEME_KEY_BORDERS, true)
            .putInt(Settings.PREF_KEYBOARD_CORNER_RADIUS, 20)
            .apply()

        // Switch to ocean -> ocean gets clean defaults, dynamic_dark keeps its values.
        ThemeSettingsManager.switchThemePrefs(prefs, "ocean")
        assertEquals("ocean", prefs.getString(Settings.PREF_THEME_COLORS, null))
        assertFalse(prefs.contains(Settings.PREF_THEME_KEY_BORDERS))
        assertFalse(prefs.contains(Settings.PREF_KEYBOARD_CORNER_RADIUS))

        // Customize ocean differently.
        prefs.edit()
            .putBoolean(Settings.PREF_THEME_KEY_BORDERS, false)
            .putInt(Settings.PREF_KEYBOARD_CORNER_RADIUS, 4)
            .apply()

        // Switch back to dynamic_dark -> original values restored.
        ThemeSettingsManager.switchThemePrefs(prefs, "dynamic_dark")
        assertTrue(prefs.getBoolean(Settings.PREF_THEME_KEY_BORDERS, false))
        assertEquals(20, prefs.getInt(Settings.PREF_KEYBOARD_CORNER_RADIUS, -1))

        // Remove key borders from dynamic_dark and switch away -> must NOT resurrect.
        prefs.edit().remove(Settings.PREF_THEME_KEY_BORDERS).apply()
        ThemeSettingsManager.switchThemePrefs(prefs, "ocean")
        assertFalse(prefs.getBoolean(Settings.PREF_THEME_KEY_BORDERS, true))
        assertEquals(4, prefs.getInt(Settings.PREF_KEYBOARD_CORNER_RADIUS, -1))

        ThemeSettingsManager.switchThemePrefs(prefs, "dynamic_dark")
        assertFalse(prefs.contains(Settings.PREF_THEME_KEY_BORDERS))
        assertEquals(20, prefs.getInt(Settings.PREF_KEYBOARD_CORNER_RADIUS, -1))

        // Reset dynamic_dark -> clears active & scoped prefs, leaves ocean intact.
        ThemeSettingsManager.resetThemePrefs(prefs, "dynamic_dark")
        assertFalse(prefs.contains(Settings.PREF_KEYBOARD_CORNER_RADIUS))
        ThemeSettingsManager.switchThemePrefs(prefs, "ocean")
        assertEquals(4, prefs.getInt(Settings.PREF_KEYBOARD_CORNER_RADIUS, -1))

        // Rename custom theme preserves its scoped prefs.
        ThemeSettingsManager.switchThemePrefs(prefs, "CustomA")
        prefs.edit().putInt(Settings.PREF_KEYBOARD_CORNER_RADIUS, 16).apply()
        ThemeSettingsManager.snapshot(prefs, "CustomA")
        ThemeSettingsManager.renameThemePrefs(prefs, "CustomA", "CustomB")
        prefs.edit().putString(Settings.PREF_THEME_COLORS, "CustomB").apply()
        ThemeSettingsManager.switchThemePrefs(prefs, "ocean")
        assertEquals(4, prefs.getInt(Settings.PREF_KEYBOARD_CORNER_RADIUS, -1))
        ThemeSettingsManager.switchThemePrefs(prefs, "CustomB")
        assertEquals(16, prefs.getInt(Settings.PREF_KEYBOARD_CORNER_RADIUS, -1))
    }
}
