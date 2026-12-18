// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.macboard.keyboard.keyboard.KeyboardTheme
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.ThemeSettingsManager
import com.macboard.keyboard.settings.SearchSettingsScreen
import com.macboard.keyboard.settings.SettingsActivity
import com.macboard.keyboard.settings.SettingsDestination
import com.macboard.keyboard.settings.SettingsWithoutKey
import com.macboard.keyboard.settings.dialogs.ConfirmationDialog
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
    val displayName = KeyboardTheme.getThemeDisplayName(context, theme)
    val isBuiltIn = KeyboardTheme.isBuiltInTheme(theme)
    var showResetDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(theme) {
        if (theme.isNotBlank()) {
            ThemeSettingsManager.switchTheme(context, theme)
        }
    }

    val themeSettings = listOf(
        SettingsWithoutKey.KEYS_STYLE,
        Settings.PREF_CUSTOM_ICON_NAMES,
        Settings.PREF_THEME_KEY_BORDERS,
        Settings.PREF_NAVBAR_COLOR,
        SettingsWithoutKey.BACKGROUND_IMAGE,
        SettingsWithoutKey.BACKGROUND_IMAGE_LANDSCAPE,
        Settings.PREF_KEYBOARD_CORNER_RADIUS,
    )

    val menu = if (isBuiltIn) {
        listOf(stringResource(R.string.reset_to_default) to { showResetDialog = true })
    } else null

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = displayName,
        settings = emptyList(),
        menu = menu,
        content = {
            Preference(
                name = stringResource(R.string.theme_colors),
                description = displayName,
                onClick = {
                    SettingsDestination.navigateTo(SettingsDestination.Colors + theme)
                }
            )
            themeSettings.forEach { key ->
                SettingsActivity.settingsContainer[key]?.Preference()
            }
        }
    )

    if (showResetDialog) {
        ConfirmationDialog(
            onDismissRequest = { showResetDialog = false },
            content = { Text(stringResource(R.string.reset_theme_confirmation, displayName)) },
            onConfirmed = {
                showResetDialog = false
                ThemeSettingsManager.resetTheme(context, theme)
            }
        )
    }
}
