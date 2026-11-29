// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import com.macboard.keyboard.latin.utils.JniUtils
import com.macboard.keyboard.settings.screens.createAboutSettings
import com.macboard.keyboard.settings.screens.createAdvancedSettings
import com.macboard.keyboard.settings.screens.createAppearanceSettings
import com.macboard.keyboard.settings.screens.createCloudSettings
import com.macboard.keyboard.settings.screens.createCorrectionSettings
import com.macboard.keyboard.settings.screens.createGestureTypingSettings
import com.macboard.keyboard.settings.screens.createLayoutSettings
import com.macboard.keyboard.settings.screens.createPreferencesSettings
import com.macboard.keyboard.settings.screens.createToolbarSettings

class SettingsContainer(context: Context) {
    private val list = createSettings(context)
    private val map: Map<String, Setting> = HashMap<String, Setting>(list.size).apply {
        list.forEach {
            if (put(it.key, it) != null)
                throw IllegalArgumentException("key $it added twice")
        }
    }

    operator fun get(key: Any): Setting? = map[key]

    // filtering could be more elaborate, but should be good enough for a start
    // always have all settings in search, because:
    //  don't show disabled settings -> users confused
    //  show as disabled (i.e. no interaction possible) -> users confused
    //  show, but change will not do anything because another setting needs to be enabled first -> probably best
    fun filter(searchTerm: String): List<Setting> {
        val term = searchTerm.lowercase()
        val results = mutableSetOf<Setting>()
        list.forEach { setting -> if (setting.title.lowercase().startsWith(term)) results.add(setting) }
        list.forEach { setting -> if (setting.title.lowercase().split(' ').any { it.startsWith(term) }) results.add(setting) }
        list.forEach { setting ->
            if (setting.description?.lowercase()?.split(' ')?.any { it.startsWith(term) } == true)
                results.add(setting)
        }
        return results.toList()
    }
}

@Immutable
class Setting(
    context: Context,
    val key: String,
    @StringRes titleId: Int,
    @StringRes descriptionId: Int? = null,
    private val content: @Composable (Setting) -> Unit
) {
    val title = context.getString(titleId)
    val description = descriptionId?.let { context.getString(it) }

    @Composable
    fun Preference() {
        content(this)
    }
}

// intentionally not putting individual debug settings in here so user knows the context
private fun createSettings(context: Context) = createAboutSettings(context) + createAppearanceSettings(context) +
        createCorrectionSettings(context) + createPreferencesSettings(context) + createToolbarSettings(context) +
        createLayoutSettings(context) + createAdvancedSettings(context) + createCloudSettings(context) +
        if (JniUtils.sHaveGestureLib) createGestureTypingSettings(context) else emptyList()

object SettingsWithoutKey {
    const val EDIT_PERSONAL_DICTIONARY = "edit_personal_dictionary"
    const val APP = "app"
    const val VERSION = "version"
    const val PRIVACY_POLICY = "privacy_policy"
    const val LICENSE = "license"
    const val HIDDEN_FEATURES = "hidden_features"
    const val GITHUB = "github"
    const val GITHUB_WIKI = "github_wiki"
    const val SAVE_LOG = "save_log"
    const val BACKUP_RESTORE = "backup_restore"
    const val DEBUG_SETTINGS = "screen_debug"
    const val LOAD_GESTURE_LIB = "load_gesture_library"
    const val BACKGROUND_IMAGE = "background_image"
    const val KEY_BACKGROUND_IMAGE = "key_background_image"
    const val KEYS_STYLE = "keys_style"
    const val DELETE_KEY_BACKGROUND_IMAGE = "delete_key_background_image"
    const val ENTER_KEY_BACKGROUND_IMAGE = "enter_key_background_image"
    const val SPACEBAR_KEY_BACKGROUND_IMAGE = "spacebar_key_background_image"
    const val NORMAL_KEY_PRESSED_BACKGROUND_IMAGE = "normal_key_pressed_background_image"
    const val DELETE_KEY_PRESSED_BACKGROUND_IMAGE = "delete_key_pressed_background_image"
    const val ENTER_KEY_PRESSED_BACKGROUND_IMAGE = "enter_key_pressed_background_image"
    const val SPACEBAR_KEY_PRESSED_BACKGROUND_IMAGE = "spacebar_key_pressed_background_image"
    const val FUNCTION_KEY_BACKGROUND_IMAGE = "function_key_background_image"
    const val FUNCTION_KEY_PRESSED_BACKGROUND_IMAGE = "function_key_pressed_background_image"
    const val POPUP_PREVIEW_BACKGROUND_IMAGE = "popup_preview_background_image"
    const val LONG_PRESS_POPUP_BACKGROUND_IMAGE = "long_press_popup_background_image"
    const val POPUP_KEY_BACKGROUND_IMAGE = "popup_key_background_image"
    const val POPUP_KEY_SELECTED_BACKGROUND_IMAGE = "popup_key_selected_background_image"
    const val BACKGROUND_IMAGE_LANDSCAPE = "background_image_landscape"
    const val CUSTOM_FONT = "custom_font"
    const val CUSTOM_EMOJI_FONT = "custom_emoji_font"
}
