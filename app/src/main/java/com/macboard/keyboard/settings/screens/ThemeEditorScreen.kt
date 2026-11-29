// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.getStringResourceOrName
import com.macboard.keyboard.settings.SearchSettingsScreen
import com.macboard.keyboard.settings.SettingsActivity
import com.macboard.keyboard.settings.SettingsDestination
import com.macboard.keyboard.settings.SettingsWithoutKey
import com.macboard.keyboard.settings.preferences.Preference

/**
 * Editor for one complete theme. Theme selection itself is deliberately not included here;
 * this screen edits the theme selected by the pencil button in the Themes picker.
 */
@Composable
fun ThemeEditorScreen(
    theme: String,
    onClickBack: () -> Unit,
) {
    val context = LocalContext.current
    val title = theme.getStringResourceOrName("theme_name_", context)
    val themeSettings = listOf(
        SettingsWithoutKey.KEYS_STYLE,
        Settings.PREF_CUSTOM_ICON_NAMES,
        Settings.PREF_THEME_KEY_BORDERS,
        Settings.PREF_NAVBAR_COLOR,
        SettingsWithoutKey.BACKGROUND_IMAGE,
        SettingsWithoutKey.BACKGROUND_IMAGE_LANDSCAPE,
        Settings.PREF_KEYBOARD_CORNER_RADIUS,
    )

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = title,
        settings = emptyList(),
        content = {
            Preference(
                name = stringResource(R.string.theme_colors),
                description = theme.getStringResourceOrName("theme_name_", context),
                onClick = {
                    SettingsDestination.navigateTo(SettingsDestination.Colors + theme)
                }
            )
            themeSettings.forEach { key ->
                SettingsActivity.settingsContainer[key]?.Preference()
            }
        }
    )
}
