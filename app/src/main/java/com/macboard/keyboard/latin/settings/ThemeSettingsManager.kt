// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.settings

import android.content.Context
import android.content.SharedPreferences
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.keyboard.KeyboardTheme
import com.macboard.keyboard.keyboard.internal.KeyboardIconsSet
import com.macboard.keyboard.latin.common.ThemeColorResolver
import com.macboard.keyboard.latin.utils.DeviceProtectedUtils
import com.macboard.keyboard.latin.utils.prefs
import java.io.File

/** Keeps the non-color Theme settings isolated while the keyboard still consumes its legacy keys. */
object ThemeSettingsManager {
    private const val STORAGE_PREFIX = "theme_scope_v1_"
    private const val INITIALIZED_SUFFIX = "__initialized"
    private const val LEGACY_IMAGES_MIGRATED_KEY = "theme_scope_v1_legacy_images_migrated"

    private val keyImageSuffixes = listOf(
        "", "_pressed", "_delete", "_delete_pressed", "_enter", "_enter_pressed",
        "_spacebar", "_spacebar_pressed", "_function", "_function_pressed",
        "_popup_preview", "_long_press_popup", "_popup_key", "_popup_key_selected"
    )

    internal val themePreferenceKeys = listOf(
        Settings.PREF_THEME_STYLE,
        Settings.PREF_THEME_KEY_BORDERS,
        Settings.PREF_NAVBAR_COLOR,
        Settings.PREF_CUSTOM_ICON_NAMES,
        Settings.PREF_KEYBOARD_CORNER_RADIUS,
        Settings.PREF_KEYS_RADIUS,
        Settings.PREF_NORMAL_KEY_RADIUS,
        Settings.PREF_FUNCTION_KEY_RADIUS,
        Settings.PREF_ACTION_KEY_RADIUS,
        Settings.PREF_DELETE_KEY_RADIUS,
        Settings.PREF_POPUP_BACKGROUND_RADIUS,
        Settings.PREF_POPUP_KEY_RADIUS,
        Settings.PREF_POPUP_SELECTED_KEY_RADIUS,
    )

    @JvmStatic
    fun ensureActiveTheme(context: Context) {
        val preferences = context.prefs()
        val theme = activeTheme(preferences)
        val marker = markerKey(theme)
        if (!preferences.getBoolean(marker, false)) {
            if (!preferences.getBoolean(LEGACY_IMAGES_MIGRATED_KEY, false)) {
                migrateLegacyImages(context, theme)
                preferences.edit().putBoolean(LEGACY_IMAGES_MIGRATED_KEY, true).apply()
            }
            snapshot(preferences, theme)
            preferences.edit().putBoolean(marker, true).apply()
        }
    }

    @JvmStatic
    fun switchTheme(context: Context, theme: String) {
        val preferences = context.prefs()
        ensureActiveTheme(context)
        val oldTheme = activeTheme(preferences)
        if (oldTheme == theme) return
        switchThemePrefs(preferences, theme)
        Settings.clearCachedBackgroundImages()
        KeyboardIconsSet.instance.loadIcons(context)
    }

    internal fun switchThemePrefs(preferences: SharedPreferences, theme: String) {
        val oldTheme = activeTheme(preferences)
        if (oldTheme == theme) return
        snapshot(preferences, oldTheme)
        restore(preferences, theme)
        preferences.edit()
            .putString(Settings.PREF_THEME_COLORS, theme)
            .putBoolean(markerKey(theme), true)
            .apply()
    }

    @JvmStatic
    fun resetTheme(context: Context, theme: String) {
        val preferences = context.prefs()
        resetThemePrefs(preferences, theme)
        deleteThemeImages(context, theme)
        Settings.clearCachedBackgroundImages()
        KeyboardTheme.clearUserColors(preferences, theme)
        KeyboardIconsSet.instance.loadIcons(context)
    }

    internal fun resetThemePrefs(preferences: SharedPreferences, theme: String) {
        val themePrefix = prefix(theme)
        val isActive = activeTheme(preferences) == theme
        val editor = preferences.edit()
        preferences.all.keys.forEach { key ->
            if (key.startsWith(themePrefix)) {
                editor.remove(key)
            }
        }
        if (isActive) {
            themePreferenceKeys.forEach { key -> editor.remove(key) }
            editor.putBoolean(markerKey(theme), true)
        }
        editor.apply()
    }

    @JvmStatic
    fun deleteTheme(context: Context, theme: String, fallbackTheme: String = Defaults.PREF_THEME_COLORS) {
        if (KeyboardTheme.isBuiltInTheme(theme)) return
        val preferences = context.prefs()
        if (activeTheme(preferences) == theme) {
            switchTheme(context, fallbackTheme)
        }
        deleteThemePrefs(preferences, theme)
        deleteThemeImages(context, theme)
        KeyboardTheme.clearUserColors(preferences, theme)
        Settings.clearCachedBackgroundImages()
    }

    internal fun deleteThemePrefs(preferences: SharedPreferences, theme: String) {
        val themePrefix = prefix(theme)
        val editor = preferences.edit()
        preferences.all.keys.forEach { key ->
            if (key.startsWith(themePrefix)) {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    @JvmStatic
    fun renameTheme(context: Context, from: String, to: String) {
        if (from == to) return
        renameThemePrefs(context.prefs(), from, to)
        renameThemeImages(context, from, to)
        Settings.clearCachedBackgroundImages()
    }

    internal fun renameThemePrefs(preferences: SharedPreferences, from: String, to: String) {
        if (from == to) return
        val oldPrefix = prefix(from)
        val newPrefix = prefix(to)
        val entries = preferences.all.filterKeys { it.startsWith(oldPrefix) }
        if (entries.isEmpty()) return
        val editor = preferences.edit()
        entries.forEach { (oldKey, value) ->
            val newKey = newPrefix + oldKey.removePrefix(oldPrefix)
            putValue(editor, newKey, value)
            editor.remove(oldKey)
        }
        editor.apply()
    }

    @JvmStatic
    fun activeThemeSuffix(context: Context): String = themeSuffix(activeTheme(context.prefs()))

    internal fun themeSuffix(theme: String): String = "_theme_" + safeName(theme)

    private fun activeTheme(preferences: SharedPreferences): String =
        preferences.getString(Settings.PREF_THEME_COLORS, Defaults.PREF_THEME_COLORS) ?: Defaults.PREF_THEME_COLORS

    internal fun safeName(theme: String): String = ThemeColorResolver.safeThemeScopeName(theme)

    private fun prefix(theme: String) = STORAGE_PREFIX + safeName(theme) + "_"
    private fun markerKey(theme: String) = prefix(theme) + INITIALIZED_SUFFIX

    internal fun snapshot(preferences: SharedPreferences, theme: String) {
        val prefix = prefix(theme)
        val allValues = preferences.all
        val editor = preferences.edit()
        themePreferenceKeys.forEach { key ->
            val value = allValues[key]
            if (value == null) {
                editor.remove(prefix + key)
                editor.remove(prefix + key + "__present")
            } else {
                putValue(editor, prefix + key, value)
                editor.putBoolean(prefix + key + "__present", true)
            }
        }
        editor.apply()
    }

    internal fun restore(preferences: SharedPreferences, theme: String) {
        val prefix = prefix(theme)
        val values = HashMap(preferences.all)
        val editor = preferences.edit()
        themePreferenceKeys.forEach { key ->
            if (!values.containsKey(prefix + key + "__present")) {
                editor.remove(key)
            } else {
                val value = values[prefix + key]
                if (value == null) editor.remove(key) else putValue(editor, key, value)
            }
        }
        editor.apply()
    }

    private fun putValue(editor: SharedPreferences.Editor, key: String, value: Any?) {
        when (value) {
            is Boolean -> editor.putBoolean(key, value)
            is Float -> editor.putFloat(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is String -> editor.putString(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }

    private fun deleteThemeImages(context: Context, theme: String) {
        val suffix = themeSuffix(theme)
        keyImageSuffixes.forEach { keySuffix ->
            File(context.filesDir, "custom_key_background$suffix$keySuffix").delete()
        }
        val bgDir = DeviceProtectedUtils.getFilesDir(context)
        listOf("", "_landscape").forEach { layoutSuffix ->
            listOf("", "_night").forEach { nightSuffix ->
                File(bgDir, "custom_background_image$suffix$layoutSuffix$nightSuffix").delete()
            }
        }
    }

    private fun renameThemeImages(context: Context, from: String, to: String) {
        val oldSuffix = themeSuffix(from)
        val newSuffix = themeSuffix(to)
        keyImageSuffixes.forEach { keySuffix ->
            val src = File(context.filesDir, "custom_key_background$oldSuffix$keySuffix")
            val dst = File(context.filesDir, "custom_key_background$newSuffix$keySuffix")
            if (src.exists()) {
                dst.delete()
                src.renameTo(dst)
            }
        }
        val bgDir = DeviceProtectedUtils.getFilesDir(context)
        listOf("", "_landscape").forEach { layoutSuffix ->
            listOf("", "_night").forEach { nightSuffix ->
                val src = File(bgDir, "custom_background_image$oldSuffix$layoutSuffix$nightSuffix")
                val dst = File(bgDir, "custom_background_image$newSuffix$layoutSuffix$nightSuffix")
                if (src.exists()) {
                    dst.delete()
                    src.renameTo(dst)
                }
            }
        }
    }

    private fun migrateLegacyImages(context: Context, theme: String) {
        val suffix = themeSuffix(theme)
        keyImageSuffixes.forEach { keySuffix ->
            val oldFile = File(context.filesDir, "custom_key_background$keySuffix")
            val newFile = File(context.filesDir, "custom_key_background$suffix$keySuffix")
            copyIfNeeded(oldFile, newFile)
        }
        val bgDir = DeviceProtectedUtils.getFilesDir(context)
        listOf("", "_landscape").forEach { layoutSuffix ->
            listOf("", "_night").forEach { nightSuffix ->
                val oldFile = File(bgDir, "custom_background_image$layoutSuffix$nightSuffix")
                val newFile = File(bgDir, "custom_background_image$suffix$layoutSuffix$nightSuffix")
                copyIfNeeded(oldFile, newFile)
            }
        }
    }

    private fun copyIfNeeded(source: File, destination: File) {
        if (source.exists() && !destination.exists()) {
            runCatching { source.copyTo(destination, overwrite = false) }
        }
    }
}
