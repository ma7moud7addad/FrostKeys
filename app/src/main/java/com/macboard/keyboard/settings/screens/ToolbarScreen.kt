// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.screens

import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.MAX_PINNED_TOOLBAR_KEYS
import com.macboard.keyboard.latin.utils.ToolbarKey
import com.macboard.keyboard.latin.utils.Log
import com.macboard.keyboard.latin.utils.ToolbarMode
import com.macboard.keyboard.latin.utils.getActivity
import com.macboard.keyboard.latin.utils.getStringResourceOrName
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.settings.SearchSettingsScreen
import com.macboard.keyboard.settings.Setting
import com.macboard.keyboard.settings.SettingsActivity
import com.macboard.keyboard.latin.utils.Theme
import com.macboard.keyboard.settings.dialogs.ToolbarKeysCustomizer
import com.macboard.keyboard.settings.initPreview
import com.macboard.keyboard.settings.preferences.ListPreference
import com.macboard.keyboard.settings.preferences.Preference
import com.macboard.keyboard.settings.preferences.ReorderSwitchPreference
import com.macboard.keyboard.settings.preferences.SwitchPreference
import com.macboard.keyboard.latin.utils.previewDark

import com.macboard.keyboard.latin.utils.TOOLBAR_KEY_NONE
import com.macboard.keyboard.latin.utils.selectableCornerToolbarKeys
import com.macboard.keyboard.settings.preferences.SliderPreference

@Composable
fun ToolbarScreen(
    onClickBack: () -> Unit,
) {
    val prefs = LocalContext.current.prefs()
    val b = (LocalContext.current.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")
    val toolbarMode = Settings.readToolbarMode(prefs)
    val customToolbarCodesVisible = toolbarMode != ToolbarMode.HIDDEN
        || !prefs.getBoolean(Settings.PREF_TOOLBAR_HIDING_GLOBAL, Defaults.PREF_TOOLBAR_HIDING_GLOBAL)
    val bottomActionBarEnabled = prefs.getBoolean(Settings.PREF_BOTTOM_ACTION_BAR, Defaults.PREF_BOTTOM_ACTION_BAR)
    val items = listOf(
        Settings.PREF_TOOLBAR_MODE,
        if (toolbarMode == ToolbarMode.HIDDEN) Settings.PREF_TOOLBAR_HIDING_GLOBAL else null,
        if (toolbarMode != ToolbarMode.HIDDEN) Settings.PREF_TOOLBAR_SWIPE_DOWN_TO_HIDE else null,
        if (toolbarMode != ToolbarMode.HIDDEN) Settings.PREF_TOOLBAR_KEYS else null,
        when (toolbarMode) {
            ToolbarMode.EXPANDABLE, ToolbarMode.TOOLBAR_KEYS -> Settings.PREF_PINNED_TOOLBAR_KEYS
            else -> null
        },
        if (toolbarMode != ToolbarMode.HIDDEN) Settings.PREF_LEFT_TOOLBAR_KEY else null,
        if (toolbarMode != ToolbarMode.HIDDEN) Settings.PREF_PERSISTENT_TOOLBAR_KEY else null,
        if (customToolbarCodesVisible) Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES else null,
        if (toolbarMode != ToolbarMode.HIDDEN) Settings.PREF_VARIABLE_TOOLBAR_DIRECTION else null,
        Settings.PREF_PERSISTENT_EMOJI_ROW,
        Settings.PREF_BOTTOM_ACTION_BAR,
        if (bottomActionBarEnabled) Settings.PREF_BOTTOM_ACTION_BAR_HEIGHT else null,
        if (bottomActionBarEnabled) Settings.PREF_BOTTOM_LEFT_TOOLBAR_KEY else null,
        if (bottomActionBarEnabled) Settings.PREF_BOTTOM_RIGHT_TOOLBAR_KEY else null,
    )
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.settings_screen_toolbar),
        settings = items
    )
}

private fun cornerToolbarKeyOptions(ctx: Context): List<Pair<String, String>> =
    listOf(ctx.getString(R.string.toolbar_key_none) to TOOLBAR_KEY_NONE) +
        selectableCornerToolbarKeys().map { it.name.lowercase().getStringResourceOrName("", ctx) to it.name }

fun createToolbarSettings(context: Context) = listOf(
    Setting(context, Settings.PREF_TOOLBAR_MODE, R.string.toolbar_mode) { setting ->
        val ctx = LocalContext.current
        val items =
            ToolbarMode.entries.map { it.name.lowercase().getStringResourceOrName("toolbar_mode_", ctx) to it.name }
        ListPreference(
            setting,
            items,
            Defaults.PREF_TOOLBAR_MODE
        ) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_TOOLBAR_HIDING_GLOBAL, R.string.toolbar_hiding_global) {
        SwitchPreference(it, Defaults.PREF_TOOLBAR_HIDING_GLOBAL) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_TOOLBAR_SWIPE_DOWN_TO_HIDE, R.string.toolbar_swipe_down_to_hide, R.string.toolbar_swipe_down_to_hide_summary) {
        SwitchPreference(it, Defaults.PREF_TOOLBAR_SWIPE_DOWN_TO_HIDE)
    },
    Setting(context, Settings.PREF_TOOLBAR_KEYS, R.string.toolbar_keys) {
        ReorderSwitchPreference(it, Defaults.PREF_TOOLBAR_KEYS)
    },
    Setting(context, Settings.PREF_PINNED_TOOLBAR_KEYS, R.string.pinned_toolbar_keys) {
        ReorderSwitchPreference(it, Defaults.PREF_PINNED_TOOLBAR_KEYS, maxChecked = MAX_PINNED_TOOLBAR_KEYS)
    },
    Setting(context, Settings.PREF_LEFT_TOOLBAR_KEY, R.string.left_toolbar_key) { setting ->
        val ctx = LocalContext.current
        ListPreference(
            setting,
            cornerToolbarKeyOptions(ctx),
            Defaults.PREF_LEFT_TOOLBAR_KEY
        ) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_PERSISTENT_TOOLBAR_KEY, R.string.persistent_toolbar_key) { setting ->
        val ctx = LocalContext.current
        ListPreference(
            setting,
            cornerToolbarKeyOptions(ctx),
            Defaults.PREF_PERSISTENT_TOOLBAR_KEY
        ) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES, R.string.customize_toolbar_key_codes) {
        var showDialog by rememberSaveable { mutableStateOf(false) }
        Preference(
            name = it.title,
            onClick = { showDialog = true },
        )
        if (showDialog)
            ToolbarKeysCustomizer(
                key = it.key,
                onDismissRequest = { showDialog = false }
            )
    },
    Setting(context, Settings.PREF_VARIABLE_TOOLBAR_DIRECTION,
        R.string.var_toolbar_direction, R.string.var_toolbar_direction_summary)
    {
        SwitchPreference(it, Defaults.PREF_VARIABLE_TOOLBAR_DIRECTION)
    },
    Setting(context, Settings.PREF_PERSISTENT_EMOJI_ROW, R.string.prefs_persistent_emoji_row) {
        SwitchPreference(it, Defaults.PREF_PERSISTENT_EMOJI_ROW) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_BOTTOM_ACTION_BAR, R.string.prefs_bottom_action_bar, R.string.prefs_bottom_action_bar_summary) {
        SwitchPreference(it, Defaults.PREF_BOTTOM_ACTION_BAR) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_BOTTOM_ACTION_BAR_HEIGHT, R.string.prefs_bottom_action_bar_height) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_BOTTOM_ACTION_BAR_HEIGHT,
            range = com.macboard.keyboard.keyboard.BottomActionBarView.MIN_BAR_HEIGHT_DP.toFloat()..
                com.macboard.keyboard.keyboard.BottomActionBarView.MAX_BAR_HEIGHT_DP.toFloat(),
            stepSize = 2,
            description = { "$it dp" },
        ) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_BOTTOM_LEFT_TOOLBAR_KEY, R.string.bottom_left_toolbar_key) { setting ->
        val ctx = LocalContext.current
        ListPreference(
            setting,
            cornerToolbarKeyOptions(ctx),
            Defaults.PREF_BOTTOM_LEFT_TOOLBAR_KEY
        ) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_BOTTOM_RIGHT_TOOLBAR_KEY, R.string.bottom_right_toolbar_key) { setting ->
        val ctx = LocalContext.current
        ListPreference(
            setting,
            cornerToolbarKeyOptions(ctx),
            Defaults.PREF_BOTTOM_RIGHT_TOOLBAR_KEY
        ) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
)

@Preview
@Composable
private fun Preview() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            ToolbarScreen { }
        }
    }
}
