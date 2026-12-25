// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.screens

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.macboard.keyboard.keyboard.KeyboardActionListener
import com.macboard.keyboard.keyboard.KeyboardLayoutSet
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.keyboard.emoji.SupportedEmojis
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_ALL
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_MAIN
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_MORE
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_NORMAL
import com.macboard.keyboard.keyboard.internal.keyboard_parser.morePopupKeysResId
import com.macboard.keyboard.latin.AudioAndHapticFeedbackManager
import com.macboard.keyboard.latin.BuildConfig
import com.macboard.keyboard.latin.ClipboardHistoryManager
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.SystemBroadcastReceiver
import com.macboard.keyboard.latin.common.splitOnWhitespace
import com.macboard.keyboard.latin.database.ClipboardDao
import com.macboard.keyboard.latin.permissions.PermissionsUtil
import com.macboard.keyboard.latin.settings.DebugSettings
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.Log
import com.macboard.keyboard.latin.utils.NextScreenIcon
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.checkTimestampFormat
import com.macboard.keyboard.latin.utils.getActivity
import com.macboard.keyboard.latin.utils.locale
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.settings.preferences.ListPreference
import com.macboard.keyboard.settings.Setting
import com.macboard.keyboard.settings.SettingsDestination
import com.macboard.keyboard.settings.SettingsWithoutKey
import com.macboard.keyboard.settings.preferences.ReorderSwitchPreference
import com.macboard.keyboard.settings.SearchSettingsScreen
import com.macboard.keyboard.settings.SettingsActivity
import com.macboard.keyboard.settings.dialogs.ConfirmationDialog
import com.macboard.keyboard.settings.dialogs.TextInputDialog
import com.macboard.keyboard.settings.preferences.BackupRestorePreference
import com.macboard.keyboard.settings.preferences.LoadGestureLibPreference
import com.macboard.keyboard.settings.preferences.Preference
import com.macboard.keyboard.settings.preferences.SliderPreference
import com.macboard.keyboard.settings.preferences.SettingsSwitch
import com.macboard.keyboard.settings.preferences.SwitchPreference
import com.macboard.keyboard.settings.preferences.TextInputPreference
import com.macboard.keyboard.latin.utils.Theme
import com.macboard.keyboard.settings.initPreview
import com.macboard.keyboard.settings.preferences.SwitchPreferenceWithEmojiDictWarning
import com.macboard.keyboard.latin.utils.previewDark

@Composable
fun PreferencesScreen(
    onClickBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val b = (ctx.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")
    val clipboardHistoryEnabled = prefs.getBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, Defaults.PREF_ENABLE_CLIPBOARD_HISTORY)
    val lifecycleOwner = LocalLifecycleOwner.current
    var folderAccessGranted by remember {
        mutableStateOf(hasScreenshotFolderAccess(ctx))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val hasAccess = hasScreenshotFolderAccess(ctx)
                folderAccessGranted = hasAccess
                if (!hasAccess && prefs.getBoolean(Settings.PREF_SHOW_SCREENSHOTS_IN_CLIPBOARD, false)) {
                    prefs.edit { putBoolean(Settings.PREF_SHOW_SCREENSHOTS_IN_CLIPBOARD, false) }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    val showScreenshotsEnabled = prefs.getBoolean(Settings.PREF_SHOW_SCREENSHOTS_IN_CLIPBOARD, Defaults.PREF_SHOW_SCREENSHOTS_IN_CLIPBOARD) && folderAccessGranted
    val enabledSubtypes = remember { SubtypeSettings.getEnabledSubtypes(true) }
    val items = listOf(
        R.string.settings_category_input,
        Settings.PREF_SHOW_HINTS,
        if (prefs.getBoolean(Settings.PREF_SHOW_HINTS, Defaults.PREF_SHOW_HINTS))
            Settings.PREF_POPUP_KEYS_HINT_ORDER else null,
        Settings.PREF_POPUP_KEYS_ORDER,
        Settings.PREF_SHOW_POPUP_HINTS,
        Settings.PREF_SHOW_TLD_POPUP_KEYS,
        Settings.PREF_POPUP_ON,
        if (AudioAndHapticFeedbackManager.getInstance().hasVibrator())
            Settings.PREF_VIBRATE_ON else null,
        if (prefs.getBoolean(Settings.PREF_VIBRATE_ON, Defaults.PREF_VIBRATE_ON))
            Settings.PREF_VIBRATION_DURATION_SETTINGS else null,
        if (prefs.getBoolean(Settings.PREF_VIBRATE_ON, Defaults.PREF_VIBRATE_ON))
            Settings.PREF_VIBRATE_IN_DND_MODE else null,
        Settings.PREF_SOUND_ON,
        if (prefs.getBoolean(Settings.PREF_SOUND_ON, Defaults.PREF_SOUND_ON))
            Settings.PREF_KEYPRESS_SOUND_VOLUME else null,
        Settings.PREF_SOUND_ON_VOICE_INPUT,
        Settings.PREF_VOICE_INPUT_ENGINE,
        if (prefs.getString(Settings.PREF_VOICE_INPUT_ENGINE, Defaults.PREF_VOICE_INPUT_ENGINE) == Settings.VOICE_ENGINE_GEMINI)
            Settings.PREF_VOICE_AI_MODELS else null,
        if (prefs.getString(Settings.PREF_VOICE_INPUT_ENGINE, Defaults.PREF_VOICE_INPUT_ENGINE) == Settings.VOICE_ENGINE_GEMINI)
            Settings.PREF_VOICE_AI_THINKING_LEVEL else null,
        if (prefs.getString(Settings.PREF_VOICE_INPUT_ENGINE, Defaults.PREF_VOICE_INPUT_ENGINE) == Settings.VOICE_ENGINE_GEMINI)
            Settings.PREF_VOICE_AI_PROMPT else null,
        if (prefs.getString(Settings.PREF_VOICE_INPUT_ENGINE, Defaults.PREF_VOICE_INPUT_ENGINE) == Settings.VOICE_ENGINE_GEMINI)
            Settings.PREF_VOICE_AI_TEMPERATURE else null,
        if (prefs.getString(Settings.PREF_VOICE_INPUT_ENGINE, Defaults.PREF_VOICE_INPUT_ENGINE) == Settings.VOICE_ENGINE_GEMINI)
            Settings.PREF_VOICE_AI_MAX_OUTPUT_TOKENS else null,
        if (prefs.getString(Settings.PREF_VOICE_INPUT_ENGINE, Defaults.PREF_VOICE_INPUT_ENGINE) == Settings.VOICE_ENGINE_GEMINI)
            Settings.PREF_VOICE_AI_TIMEOUT_SECONDS else null,
        Settings.PREF_SAVE_SUBTYPE_PER_APP,
        Settings.PREF_SHOW_EMOJI_DESCRIPTIONS,
        R.string.settings_category_additional_keys,
        Settings.PREF_SHOW_NUMBER_ROW,
        if (enabledSubtypes.any { it.locale().language in localesWithLocalizedNumberRow })
            Settings.PREF_LOCALIZED_NUMBER_ROW else null,
        if (prefs.getBoolean(Settings.PREF_SHOW_HINTS, Defaults.PREF_SHOW_HINTS)
            && prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, Defaults.PREF_SHOW_NUMBER_ROW))
            Settings.PREF_SHOW_NUMBER_ROW_HINTS else null,
        if (!prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, Defaults.PREF_SHOW_NUMBER_ROW))
            Settings.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS else null,
        Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY,
        Settings.PREF_LANGUAGE_SWITCH_KEY,
        Settings.PREF_SHOW_EMOJI_KEY,
        Settings.PREF_REMOVE_REDUNDANT_POPUPS,
        R.string.settings_category_clipboard_history,
        Settings.PREF_ENABLE_CLIPBOARD_HISTORY,
        Settings.PREF_SHOW_SCREENSHOTS_IN_CLIPBOARD,
        if (showScreenshotsEnabled) Settings.PREF_CHANGE_SCREENSHOTS_FOLDER else null,
        if (clipboardHistoryEnabled) Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME else null,
        if (clipboardHistoryEnabled) Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST else null,
        R.string.settings_screen_advanced,
        Settings.PREF_ALWAYS_INCOGNITO_MODE,
        Settings.PREF_KEY_LONGPRESS_TIMEOUT,
        Settings.PREF_SPACE_HORIZONTAL_SWIPE,
        Settings.PREF_SPACE_VERTICAL_SWIPE,
        if (Settings.readHorizontalSpaceSwipe(prefs) == KeyboardActionListener.SwipeAction.SWITCH_LANGUAGE
            || Settings.readVerticalSpaceSwipe(prefs) == KeyboardActionListener.SwipeAction.SWITCH_LANGUAGE)
            Settings.PREF_LANGUAGE_SWIPE_DISTANCE else null,
        if (Settings.readVerticalSpaceSwipe(prefs) == KeyboardActionListener.SwipeAction.TOUCHPAD_MODE)
            Settings.PREF_TOUCHPAD_SENSITIVITY else null,
        if (Settings.readVerticalSpaceSwipe(prefs) == KeyboardActionListener.SwipeAction.TOUCHPAD_MODE)
            Settings.PREF_TOUCHPAD_EDGE_SCROLL else null,
        Settings.PREF_DELETE_SWIPE,
        Settings.PREF_DELETE_SWIPE_UP_CLEAR,
        Settings.PREF_ENTER_SWIPE_UNDO,
        Settings.PREF_ENTER_SWIPE_UP_REDO,
        Settings.PREF_SPACEBAR_LONG_PRESS_ACTION,
        Settings.PREFS_LONG_PRESS_SYMBOLS_FOR_NUMPAD,
        Settings.PREF_ENABLE_EMOJI_ALT_PHYSICAL_KEY,
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) Settings.PREF_SHOW_SETUP_WIZARD_ICON else null,
        Settings.PREF_ABC_AFTER_SYMBOL_SPACE,
        Settings.PREF_ABC_AFTER_NUMPAD_SPACE,
        Settings.PREF_ABC_AFTER_EMOJI,
        Settings.PREF_ABC_AFTER_CLIP,
        Settings.PREF_CUSTOM_CURRENCY_KEY,
        Settings.PREF_MORE_POPUP_KEYS,
        Settings.PREF_TIMESTAMP_FORMAT,
        SettingsWithoutKey.BACKUP_RESTORE,
        if (BuildConfig.DEBUG || prefs.getBoolean(DebugSettings.PREF_SHOW_DEBUG_SETTINGS, Defaults.PREF_SHOW_DEBUG_SETTINGS))
            SettingsWithoutKey.DEBUG_SETTINGS else null,
        R.string.settings_category_experimental,
        Settings.PREF_EMOJI_MAX_SDK,
        Settings.PREF_URL_DETECTION,
        if (BuildConfig.BUILD_TYPE != "nouserlib") SettingsWithoutKey.LOAD_GESTURE_LIB else null
    )
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.settings_screen_preferences),
        settings = items
    )
}

fun createPreferencesSettings(context: Context) = listOf(
    Setting(context, Settings.PREF_SAVE_SUBTYPE_PER_APP, R.string.save_subtype_per_app) {
        SwitchPreference(it, Defaults.PREF_SAVE_SUBTYPE_PER_APP)
    },
    Setting(context, Settings.PREF_SHOW_HINTS, R.string.show_hints, R.string.show_hints_summary) {
        SwitchPreference(it, Defaults.PREF_SHOW_HINTS) { KeyboardSwitcher.getInstance().reloadKeyboard() }
    },
    Setting(context, Settings.PREF_POPUP_KEYS_HINT_ORDER, R.string.hint_source) {
        ReorderSwitchPreference(it, Defaults.PREF_POPUP_KEYS_HINT_ORDER)
    },
    Setting(context, Settings.PREF_POPUP_KEYS_ORDER, R.string.popup_order) {
        ReorderSwitchPreference(it, Defaults.PREF_POPUP_KEYS_ORDER)
    },
    Setting(
        context, Settings.PREF_SHOW_TLD_POPUP_KEYS, R.string.show_tld_popup_keys,
        R.string.show_tld_popup_keys_summary
    ) {
        SwitchPreference(it, Defaults.PREF_SHOW_TLD_POPUP_KEYS) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_SHOW_POPUP_HINTS, R.string.show_popup_hints, R.string.show_popup_hints_summary) {
        SwitchPreference(it, Defaults.PREF_SHOW_POPUP_HINTS) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_POPUP_ON, R.string.popup_on_keypress) {
        SwitchPreference(it, Defaults.PREF_POPUP_ON) { KeyboardSwitcher.getInstance().reloadKeyboard() }
    },
    Setting(context, Settings.PREF_VIBRATE_ON, R.string.vibrate_on_keypress) {
        SwitchPreference(it, Defaults.PREF_VIBRATE_ON)
    },
    Setting(context, Settings.PREF_VIBRATE_IN_DND_MODE, R.string.vibrate_in_dnd_mode) {
        SwitchPreference(it, Defaults.PREF_VIBRATE_IN_DND_MODE)
    },
    Setting(context, Settings.PREF_SOUND_ON, R.string.sound_on_keypress) {
        SwitchPreference(it, Defaults.PREF_SOUND_ON)
    },
    Setting(context, Settings.PREF_SOUND_ON_VOICE_INPUT, R.string.sound_on_voice_input,
        R.string.sound_on_voice_input_summary) {
        SwitchPreference(it, Defaults.PREF_SOUND_ON_VOICE_INPUT)
    },
    Setting(context, Settings.PREF_VOICE_INPUT_ENGINE, R.string.voice_input_engine_title) { setting ->
        val ctx = LocalContext.current
        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { /* Permission result handled dynamically when recording starts if still denied */ }
        ListPreference(
            setting = setting,
            items = listOf(
                stringResource(R.string.voice_input_engine_google) to Settings.VOICE_ENGINE_GOOGLE,
                stringResource(R.string.voice_input_engine_gemini) to Settings.VOICE_ENGINE_GEMINI,
            ),
            default = Defaults.PREF_VOICE_INPUT_ENGINE,
            onChanged = { selectedEngine ->
                if (selectedEngine == Settings.VOICE_ENGINE_GEMINI &&
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        ctx,
                        android.Manifest.permission.RECORD_AUDIO
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                }
            }
        )
    },
    Setting(context, Settings.PREF_VOICE_AI_MODELS, R.string.voice_ai_models_title) { setting ->
        val prefs = LocalContext.current.prefs()
        val currentModels = com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.parseModelList(
            prefs.getString(setting.key, null)
        )
        var showModelsDialog by remember { mutableStateOf(false) }
        Preference(
            name = setting.title,
            description = com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.formatModelsSummary(
                models = currentModels,
                noneLabel = stringResource(R.string.voice_ai_models_none),
            ),
            onClick = { showModelsDialog = true }
        )
        if (showModelsDialog) {
            com.macboard.keyboard.settings.dialogs.AiVoiceModelsDialog(
                onDismissRequest = { showModelsDialog = false },
                onConfirmed = { updated ->
                    prefs.edit {
                        putString(
                            setting.key,
                            com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.encodeModelList(updated)
                        )
                    }
                },
                initialModels = currentModels,
                title = setting.title,
            )
        }
    },
    Setting(context, Settings.PREF_VOICE_AI_THINKING_LEVEL, R.string.voice_ai_thinking_level_title) { setting ->
        val levelItems = listOf(
            stringResource(R.string.voice_ai_thinking_minimal) to com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_MINIMAL,
            stringResource(R.string.voice_ai_thinking_low) to com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_LOW,
            stringResource(R.string.voice_ai_thinking_medium) to com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_MEDIUM,
            stringResource(R.string.voice_ai_thinking_high) to com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_HIGH,
        )
        ListPreference(
            setting = setting,
            items = levelItems,
            default = Defaults.PREF_VOICE_AI_THINKING_LEVEL,
        )
    },
    Setting(context, Settings.PREF_VOICE_AI_PROMPT, R.string.voice_ai_prompt_title) { setting ->
        val prefs = LocalContext.current.prefs()
        val currentPrompt = prefs.getString(setting.key, Defaults.PREF_VOICE_AI_PROMPT)
            .orEmpty().ifEmpty { Defaults.PREF_VOICE_AI_PROMPT }
        var showDialog by remember { mutableStateOf(false) }
        Preference(
            name = setting.title,
            description = currentPrompt.lineSequence().firstOrNull()?.take(80) ?: Defaults.PREF_VOICE_AI_PROMPT,
            onClick = { showDialog = true }
        )
        if (showDialog) {
            com.macboard.keyboard.settings.dialogs.TextInputDialog(
                onDismissRequest = { showDialog = false },
                onConfirmed = { text ->
                    val cleaned = text.trim().ifEmpty { Defaults.PREF_VOICE_AI_PROMPT }
                    prefs.edit { putString(setting.key, cleaned) }
                },
                title = { Text(setting.title) },
                initialText = currentPrompt,
                singleLine = false,
                checkTextValid = { it.trim().isNotEmpty() },
                neutralButtonText = stringResource(R.string.reset_to_default),
                onNeutral = { prefs.edit { putString(setting.key, Defaults.PREF_VOICE_AI_PROMPT) } },
            )
        }
    },
    Setting(context, Settings.PREF_VOICE_AI_TEMPERATURE, R.string.voice_ai_temperature_title) { setting ->
        val prefs = LocalContext.current.prefs()
        val rawTemp = prefs.getString(setting.key, Defaults.PREF_VOICE_AI_TEMPERATURE).orEmpty().trim()
        var showDialog by remember { mutableStateOf(false) }
        Preference(
            name = setting.title,
            description = rawTemp.ifEmpty { stringResource(R.string.voice_ai_temperature_auto) },
            onClick = { showDialog = true }
        )
        if (showDialog) {
            com.macboard.keyboard.settings.dialogs.TextInputDialog(
                onDismissRequest = { showDialog = false },
                onConfirmed = { text ->
                    val cleaned = text.trim()
                    if (cleaned.isEmpty()) {
                        prefs.edit { putString(setting.key, "") }
                    } else {
                        com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.parseOptionalTemperature(cleaned)?.let {
                            prefs.edit { putString(setting.key, cleaned) }
                        }
                    }
                },
                title = { Text(setting.title) },
                description = { Text(stringResource(R.string.voice_ai_temperature_info)) },
                initialText = rawTemp,
                singleLine = true,
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                checkTextValid = { s ->
                    val t = s.trim()
                    t.isEmpty() || com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.parseOptionalTemperature(t) != null
                },
                neutralButtonText = stringResource(R.string.reset_to_default),
                onNeutral = { prefs.edit { putString(setting.key, Defaults.PREF_VOICE_AI_TEMPERATURE) } },
            )
        }
    },
    Setting(context, Settings.PREF_VOICE_AI_MAX_OUTPUT_TOKENS, R.string.voice_ai_max_tokens_title) { setting ->
        val prefs = LocalContext.current.prefs()
        val currentTokens = prefs.getInt(setting.key, Defaults.PREF_VOICE_AI_MAX_OUTPUT_TOKENS)
        var showDialog by remember { mutableStateOf(false) }
        Preference(
            name = setting.title,
            description = currentTokens.toString(),
            onClick = { showDialog = true }
        )
        if (showDialog) {
            com.macboard.keyboard.settings.dialogs.TextInputDialog(
                onDismissRequest = { showDialog = false },
                onConfirmed = { text ->
                    text.trim().toIntOrNull()?.takeIf { it in 1..65536 }?.let { tokens ->
                        prefs.edit { putInt(setting.key, tokens) }
                    }
                },
                title = { Text(setting.title) },
                description = { Text(stringResource(R.string.voice_ai_max_tokens_info)) },
                initialText = currentTokens.toString(),
                singleLine = true,
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                checkTextValid = { s -> s.trim().toIntOrNull()?.let { it in 1..65536 } == true },
                neutralButtonText = stringResource(R.string.reset_to_default),
                onNeutral = { prefs.edit { putInt(setting.key, Defaults.PREF_VOICE_AI_MAX_OUTPUT_TOKENS) } },
            )
        }
    },
    Setting(context, Settings.PREF_VOICE_AI_TIMEOUT_SECONDS, R.string.voice_ai_timeout_title) { setting ->
        ListPreference(
            setting = setting,
            items = com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.TIMEOUT_OPTIONS_SECONDS.map { "${it}s" to it },
            default = Defaults.PREF_VOICE_AI_TIMEOUT_SECONDS,
        )
    },
    Setting(context, Settings.PREF_SHOW_EMOJI_DESCRIPTIONS, R.string.show_emoji_descriptions) {
        SwitchPreferenceWithEmojiDictWarning(it, Defaults.PREF_SHOW_EMOJI_DESCRIPTIONS)
    },
    Setting(context, Settings.PREF_SHOW_NUMBER_ROW, R.string.number_row, R.string.number_row_summary) {
        SwitchPreference(it, Defaults.PREF_SHOW_NUMBER_ROW) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS, R.string.number_row_in_symbols) {
        SwitchPreference(it, Defaults.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_LOCALIZED_NUMBER_ROW, R.string.localized_number_row, R.string.localized_number_row_summary) {
        SwitchPreference(it, Defaults.PREF_LOCALIZED_NUMBER_ROW) {
            KeyboardLayoutSet.onSystemLocaleChanged()
            KeyboardSwitcher.getInstance().reloadKeyboard()
        }
    },
    Setting(context, Settings.PREF_SHOW_NUMBER_ROW_HINTS, R.string.number_row_hints) {
        SwitchPreference(it, Defaults.PREF_SHOW_NUMBER_ROW_HINTS) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY, R.string.show_language_switch_key) {
        SwitchPreference(it, Defaults.PREF_SHOW_LANGUAGE_SWITCH_KEY) { KeyboardSwitcher.getInstance().reloadKeyboard() }
    },
    Setting(context, Settings.PREF_LANGUAGE_SWITCH_KEY, R.string.language_switch_key_behavior) {
        ListPreference(
            it,
            listOf(
                stringResource(R.string.switch_language) to "internal",
                stringResource(R.string.language_switch_key_switch_input_method) to "input_method",
                stringResource(R.string.language_switch_key_switch_both) to "both"
            ),
            Defaults.PREF_LANGUAGE_SWITCH_KEY
        ) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_SHOW_EMOJI_KEY, R.string.show_emoji_key) {
        SwitchPreference(it, Defaults.PREF_SHOW_EMOJI_KEY) { KeyboardSwitcher.getInstance().reloadKeyboard() }
    },
    Setting(context, Settings.PREF_REMOVE_REDUNDANT_POPUPS,
        R.string.remove_redundant_popups, R.string.remove_redundant_popups_summary)
    {
        SwitchPreference(it, Defaults.PREF_REMOVE_REDUNDANT_POPUPS) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_ENABLE_CLIPBOARD_HISTORY,
        R.string.enable_clipboard_history, R.string.enable_clipboard_history_summary)
    {
        val ctx = LocalContext.current
        SwitchPreference(it, Defaults.PREF_ENABLE_CLIPBOARD_HISTORY) { ClipboardDao.getInstance(ctx)?.clearNonPinned() }
    },
    Setting(context, Settings.PREF_SHOW_SCREENSHOTS_IN_CLIPBOARD,
        R.string.show_screenshots_in_clipboard, R.string.show_screenshots_in_clipboard_summary)
    {
        ScreenshotClipboardPreference(it)
    },
    Setting(context, Settings.PREF_CHANGE_SCREENSHOTS_FOLDER,
        R.string.change_screenshots_folder_title, R.string.change_screenshots_folder_summary)
    {
        ChangeScreenshotFolderPreference(it)
    },
    Setting(context, Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME, R.string.clipboard_history_retention_time) { setting ->
        val ctx = LocalContext.current
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_CLIPBOARD_HISTORY_RETENTION_TIME,
            description = {
                if (it > 120) stringResource(R.string.settings_no_limit)
                else stringResource(R.string.abbreviation_unit_minutes, it.toString())
            },
            range = 1f..121f,
        ) { ClipboardDao.getInstance(ctx)?.clearOldClips(true) }
    },
    Setting(context, Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST, R.string.clipboard_history_pinned_first) {
        SwitchPreference(it, Defaults.PREF_CLIPBOARD_HISTORY_PINNED_FIRST)
    },
    Setting(context, Settings.PREF_VIBRATION_DURATION_SETTINGS, R.string.prefs_keypress_vibration_duration_settings) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_VIBRATION_DURATION_SETTINGS,
            description = {
                if (it < 0) stringResource(R.string.settings_system_default)
                else stringResource(R.string.abbreviation_unit_milliseconds, it.toString())
            },
            range = -1f..100f,
            onValueChanged = { it?.let { AudioAndHapticFeedbackManager.getInstance().vibrate(it.toLong()) } }
        )
    },
    Setting(context, Settings.PREF_KEYPRESS_SOUND_VOLUME, R.string.prefs_keypress_sound_volume_settings) { setting ->
        val audioManager = LocalContext.current.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_KEYPRESS_SOUND_VOLUME,
            description = {
                if (it < 0) stringResource(R.string.settings_system_default)
                else (it * 100).toInt().toString()
            },
            range = -0.01f..1f,
            onValueChanged = { it?.let { audioManager.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, it) } }
        )
    },
    Setting(context, Settings.PREF_ALWAYS_INCOGNITO_MODE,
        R.string.incognito, R.string.prefs_force_incognito_mode_summary)
    {
        SwitchPreference(it, Defaults.PREF_ALWAYS_INCOGNITO_MODE) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_KEY_LONGPRESS_TIMEOUT, R.string.prefs_key_longpress_timeout_settings) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_KEY_LONGPRESS_TIMEOUT,
            range = 100f..700f,
            description = { stringResource(R.string.abbreviation_unit_milliseconds, it.toString()) }
        )
    },
    Setting(context, Settings.PREF_SPACE_HORIZONTAL_SWIPE, R.string.show_horizontal_space_swipe) {
        val items = listOf(
            stringResource(R.string.space_swipe_move_cursor_entry) to KeyboardActionListener.SwipeAction.MOVE_CURSOR.name,
            stringResource(R.string.switch_language) to KeyboardActionListener.SwipeAction.SWITCH_LANGUAGE.name,
            stringResource(R.string.space_swipe_toggle_numpad_entry) to KeyboardActionListener.SwipeAction.TOGGLE_NUMPAD.name,
            stringResource(R.string.space_swipe_toggle_dpad_entry) to KeyboardActionListener.SwipeAction.TOGGLE_DPAD.name,
            stringResource(R.string.action_none) to KeyboardActionListener.SwipeAction.NONE.name,
        )
        ListPreference(it, items, Defaults.PREF_SPACE_HORIZONTAL_SWIPE)
    },
    Setting(context, Settings.PREF_SPACE_VERTICAL_SWIPE, R.string.show_vertical_space_swipe) {
        val items = listOf(
            stringResource(R.string.space_swipe_move_cursor_entry) to KeyboardActionListener.SwipeAction.MOVE_CURSOR.name,
            stringResource(R.string.switch_language) to KeyboardActionListener.SwipeAction.SWITCH_LANGUAGE.name,
            stringResource(R.string.space_swipe_toggle_numpad_entry) to KeyboardActionListener.SwipeAction.TOGGLE_NUMPAD.name,
            stringResource(R.string.space_swipe_toggle_dpad_entry) to KeyboardActionListener.SwipeAction.TOGGLE_DPAD.name,
            stringResource(R.string.space_swipe_hide_keyboard_entry) to KeyboardActionListener.SwipeAction.HIDE_KEYBOARD.name,
            stringResource(R.string.space_swipe_touchpad_mode_entry) to KeyboardActionListener.SwipeAction.TOUCHPAD_MODE.name,
            stringResource(R.string.action_none) to KeyboardActionListener.SwipeAction.NONE.name,
        )
        ListPreference(it, items, Defaults.PREF_SPACE_VERTICAL_SWIPE)
    },
    Setting(context, Settings.PREF_LANGUAGE_SWIPE_DISTANCE, R.string.prefs_language_swipe_distance) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_LANGUAGE_SWIPE_DISTANCE,
            range = 2f..18f,
            description = { it.toString() }
        )
    },
    Setting(context, Settings.PREF_TOUCHPAD_SENSITIVITY, R.string.touchpad_sensitivity) {
        SliderPreference(
            name = it.title,
            key = it.key,
            default = Defaults.PREF_TOUCHPAD_SENSITIVITY,
            range = 0f..100f,
            description = { value -> value.toString() }
        )
    },
    Setting(context, Settings.PREF_TOUCHPAD_EDGE_SCROLL, R.string.touchpad_edge_scroll, R.string.touchpad_edge_scroll_description) {
        SwitchPreference(it, Defaults.PREF_TOUCHPAD_EDGE_SCROLL)
    },
    Setting(context, Settings.PREF_DELETE_SWIPE, R.string.delete_swipe) {
        val items = listOf(
            stringResource(R.string.auto_correction_threshold_mode_off) to 0,
            stringResource(R.string.delete_swipe_letters) to 1,
            stringResource(R.string.delete_swipe_words) to 2
        )
        val deleteSwipePrefs = LocalContext.current.prefs()
        ListPreference(
            it,
            items,
            Defaults.PREF_DELETE_SWIPE,
            description = stringResource(R.string.delete_swipe_summary),
            onDefault = { deleteSwipePrefs.edit { remove(Settings.PREF_DELETE_SWIPE) } }
        )
    },
    Setting(context, Settings.PREF_DELETE_SWIPE_UP_CLEAR,
        R.string.delete_swipe_up_clear, R.string.delete_swipe_up_clear_summary)
    {
        SwitchPreference(it, Defaults.PREF_DELETE_SWIPE_UP_CLEAR)
    },
    Setting(context, Settings.PREF_ENTER_SWIPE_UNDO,
        R.string.enter_swipe_undo, R.string.enter_swipe_undo_summary)
    {
        SwitchPreference(it, Defaults.PREF_ENTER_SWIPE_UNDO)
    },
    Setting(context, Settings.PREF_ENTER_SWIPE_UP_REDO,
        R.string.enter_swipe_up_redo, R.string.enter_swipe_up_redo_summary)
    {
        SwitchPreference(it, Defaults.PREF_ENTER_SWIPE_UP_REDO)
    },
    Setting(context, Settings.PREF_SPACEBAR_LONG_PRESS_ACTION, R.string.space_key_long_press) {
        val items = listOf(
            stringResource(R.string.space_swipe_move_cursor_entry) to KeyboardActionListener.SpacebarLongPressAction.MOVE_CURSOR.name,
            stringResource(R.string.space_swipe_touchpad_mode_entry) to KeyboardActionListener.SpacebarLongPressAction.TOUCHPAD_MODE.name,
            stringResource(R.string.space_long_press_change_input_method) to KeyboardActionListener.SpacebarLongPressAction.CHANGE_INPUT_METHOD.name,
            stringResource(R.string.action_none) to KeyboardActionListener.SpacebarLongPressAction.NONE.name,
        )
        ListPreference(it, items, Defaults.PREF_SPACEBAR_LONG_PRESS_ACTION)
    },
    Setting(context, Settings.PREFS_LONG_PRESS_SYMBOLS_FOR_NUMPAD, R.string.prefs_long_press_symbol_for_numpad) {
        SwitchPreference(it, Defaults.PREFS_LONG_PRESS_SYMBOLS_FOR_NUMPAD)
    },
    Setting(context, Settings.PREF_ENABLE_EMOJI_ALT_PHYSICAL_KEY, R.string.prefs_enable_emoji_alt_physical_key,
        R.string.prefs_enable_emoji_alt_physical_key_summary)
    {
        SwitchPreference(it, Defaults.PREF_ENABLE_EMOJI_ALT_PHYSICAL_KEY)
    },
    Setting(context, Settings.PREF_SHOW_SETUP_WIZARD_ICON, R.string.show_setup_wizard_icon, R.string.show_setup_wizard_icon_summary) {
        val ctx = LocalContext.current
        SwitchPreference(it, Defaults.PREF_SHOW_SETUP_WIZARD_ICON) { SystemBroadcastReceiver.toggleAppIcon(ctx) }
    },
    Setting(context, Settings.PREF_ABC_AFTER_SYMBOL_SPACE,
        R.string.switch_keyboard_after, R.string.after_symbol_and_space)
    {
        SwitchPreference(it, Defaults.PREF_ABC_AFTER_SYMBOL_SPACE)
    },
    Setting(context, Settings.PREF_ABC_AFTER_NUMPAD_SPACE,
        R.string.switch_keyboard_after, R.string.after_numpad_and_space)
    {
        SwitchPreference(it, Defaults.PREF_ABC_AFTER_NUMPAD_SPACE)
    },
    Setting(context, Settings.PREF_ABC_AFTER_EMOJI, R.string.switch_keyboard_after, R.string.after_emoji) {
        SwitchPreference(it, Defaults.PREF_ABC_AFTER_EMOJI)
    },
    Setting(context, Settings.PREF_ABC_AFTER_CLIP, R.string.switch_keyboard_after, R.string.after_clip) {
        SwitchPreference(it, Defaults.PREF_ABC_AFTER_EMOJI)
    },
    Setting(context, Settings.PREF_CUSTOM_CURRENCY_KEY, R.string.customize_currencies) { setting ->
        var showDialog by rememberSaveable { mutableStateOf(false) }
        Preference(
            name = setting.title,
            onClick = { showDialog = true }
        )
        if (showDialog) {
            val prefs = LocalContext.current.prefs()
            TextInputDialog(
                onDismissRequest = { showDialog = false },
                textInputLabel = { Text(stringResource(R.string.customize_currencies_detail)) },
                initialText = prefs.getString(setting.key, Defaults.PREF_CUSTOM_CURRENCY_KEY)!!,
                onConfirmed = { prefs.edit { putString(setting.key, it) }; KeyboardLayoutSet.onSystemLocaleChanged() },
                title = { Text(stringResource(R.string.customize_currencies)) },
                neutralButtonText = if (prefs.contains(setting.key)) stringResource(R.string.button_default) else null,
                onNeutral = { prefs.edit { remove(setting.key) }; KeyboardLayoutSet.onSystemLocaleChanged() },
                checkTextValid = { text -> text.splitOnWhitespace().none { it.length > 8 } }
            )
        }
    },
    Setting(context, Settings.PREF_MORE_POPUP_KEYS, R.string.show_popup_keys_title) {
        val items = listOf(POPUP_KEYS_NORMAL, POPUP_KEYS_MAIN, POPUP_KEYS_MORE, POPUP_KEYS_ALL).map { setting ->
            stringResource(morePopupKeysResId(setting)) to setting
        }
        ListPreference(it, items, Defaults.PREF_MORE_POPUP_KEYS) { KeyboardLayoutSet.onSystemLocaleChanged() }
    },
    Setting(context, SettingsWithoutKey.BACKUP_RESTORE, R.string.backup_restore_title) {
        BackupRestorePreference(it)
    },
    Setting(context, Settings.PREF_TIMESTAMP_FORMAT, R.string.timestamp_format_title) { setting ->
        TextInputPreference(setting, Defaults.PREF_TIMESTAMP_FORMAT, stringResource(R.string.timestamp_description)) { checkTimestampFormat(it) }
    },
    Setting(context, SettingsWithoutKey.DEBUG_SETTINGS, R.string.debug_settings_title) {
        Preference(
            name = it.title,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.Debug) }
        ) { NextScreenIcon() }
    },
    Setting(context, Settings.PREF_EMOJI_MAX_SDK, R.string.prefs_key_emoji_max_sdk) { setting ->
        val ctx = LocalContext.current
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = 0,
            range = 21f..37f,
            stepSize = 1,
            description = {
                val baseDescription = "Android " + when(it) {
                    21 -> "5.0"
                    22 -> "5.1"
                    23 -> "6"
                    24 -> "7.0"
                    25 -> "7.1"
                    26 -> "8.0"
                    27 -> "8.1"
                    28 -> "9"
                    29 -> "10"
                    30 -> "11"
                    31 -> "12"
                    32 -> "12L"
                    33 -> "13"
                    34 -> "14"
                    35 -> "15"
                    36 -> "16"
                    37 -> "17"
                    else -> "version unknown"
                }
                val dynamicMax = SupportedEmojis.getDynamicMaxSdk(ctx)
                if (it > dynamicMax) {
                    val supportedName = when(dynamicMax) {
                        21 -> "5.0"
                        22 -> "5.1"
                        23 -> "6"
                        24 -> "7.0"
                        25 -> "7.1"
                        26 -> "8.0"
                        27 -> "8.1"
                        28 -> "9"
                        29 -> "10"
                        30 -> "11"
                        31 -> "12"
                        32 -> "12L"
                        33 -> "13"
                        34 -> "14"
                        35 -> "15"
                        36 -> "16"
                        37 -> "17"
                        else -> "current version"
                    }
                    baseDescription + "\n⚠️ Warning: Emojis above Android $supportedName are not supported by your system or font and could show as tofu."
                } else {
                    baseDescription
                }
            },
            onConfirmed = {
                SupportedEmojis.load(ctx)
                KeyboardSwitcher.getInstance().reloadKeyboard()
            }
        )
    },
    Setting(context, Settings.PREF_URL_DETECTION, R.string.url_detection_title, R.string.url_detection_summary) {
        SwitchPreference(it, Defaults.PREF_URL_DETECTION)
    },
    Setting(context, SettingsWithoutKey.LOAD_GESTURE_LIB, R.string.load_gesture_library, R.string.load_gesture_library_summary) {
        LoadGestureLibPreference(it)
    },
)

@Composable
private fun ScreenshotClipboardPreference(setting: Setting) {
    val ctx = LocalContext.current
    val activity = ctx.getActivity() ?: return
    val prefs = ctx.prefs()
    val lifecycleOwner = LocalLifecycleOwner.current
    var folderGranted by remember {
        mutableStateOf(hasScreenshotFolderAccess(ctx))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                folderGranted = hasScreenshotFolderAccess(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    var showFolderExplanationDialog by remember {
        mutableStateOf(false)
    }
    val b = (activity as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                val oldUriStr = prefs.getString(ClipboardHistoryManager.PREF_SCREENSHOTS_FOLDER_URI, null)
                if (oldUriStr != null && oldUriStr != uri.toString()) {
                    try {
                        ctx.contentResolver.releasePersistableUriPermission(
                            Uri.parse(oldUriStr),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) { }
                }
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                prefs.edit {
                    putString(ClipboardHistoryManager.PREF_SCREENSHOTS_FOLDER_URI, uri.toString())
                    putBoolean(setting.key, true)
                }
                folderGranted = true
            } catch (e: Exception) {
                Log.e("PreferencesScreen", "Failed to take persistable permission", e)
            }
        }
    }
    val enabled = prefs.getBoolean(setting.key, Defaults.PREF_SHOW_SCREENSHOTS_IN_CLIPBOARD) && folderGranted

    fun switchTo(newValue: Boolean) {
        if (newValue && !folderGranted) {
            showFolderExplanationDialog = true
            return
        }
        prefs.edit { putBoolean(setting.key, newValue) }
    }

    Preference(
        name = setting.title,
        description = setting.description,
        onClick = {
            if (!folderGranted) {
                showFolderExplanationDialog = true
            } else {
                switchTo(!enabled)
            }
        }
    ) {
        SettingsSwitch(
            checked = enabled,
            onCheckedChange = { switchTo(it) }
        )
    }

    if (showFolderExplanationDialog) {
        ConfirmationDialog(
            onDismissRequest = { showFolderExplanationDialog = false },
            onConfirmed = {
                showFolderExplanationDialog = false
                launcher.launch(null)
            },
            title = { Text(stringResource(R.string.select_screenshots_folder_title)) },
            content = { Text(stringResource(R.string.select_screenshots_folder_message)) },
            confirmButtonText = stringResource(android.R.string.ok),
            cancelButtonText = stringResource(android.R.string.cancel)
        )
    }
}

@Composable
private fun ChangeScreenshotFolderPreference(setting: Setting) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    var showFolderExplanationDialog by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                val oldUriStr = prefs.getString(ClipboardHistoryManager.PREF_SCREENSHOTS_FOLDER_URI, null)
                if (oldUriStr != null && oldUriStr != uri.toString()) {
                    try {
                        ctx.contentResolver.releasePersistableUriPermission(
                            Uri.parse(oldUriStr),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) { }
                }
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                prefs.edit {
                    putString(ClipboardHistoryManager.PREF_SCREENSHOTS_FOLDER_URI, uri.toString())
                    putBoolean(Settings.PREF_SHOW_SCREENSHOTS_IN_CLIPBOARD, true)
                }
            } catch (e: Exception) {
                Log.e("PreferencesScreen", "Failed to take persistable permission", e)
            }
        }
    }

    Preference(
        name = setting.title,
        description = setting.description,
        onClick = { showFolderExplanationDialog = true }
    )

    if (showFolderExplanationDialog) {
        ConfirmationDialog(
            onDismissRequest = { showFolderExplanationDialog = false },
            onConfirmed = {
                showFolderExplanationDialog = false
                launcher.launch(null)
            },
            title = { Text(stringResource(R.string.select_screenshots_folder_title)) },
            content = { Text(stringResource(R.string.select_screenshots_folder_message)) },
            confirmButtonText = stringResource(android.R.string.ok),
            cancelButtonText = stringResource(android.R.string.cancel)
        )
    }
}

private fun hasScreenshotFolderAccess(ctx: Context): Boolean {
    val uriStr = ctx.prefs().getString(ClipboardHistoryManager.PREF_SCREENSHOTS_FOLDER_URI, null) ?: return false
    val uri = Uri.parse(uriStr)
    return try {
        ctx.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    } catch (_: Exception) {
        false
    }
}

// todo (later): not good to have it hardcoded, but reading a bunch of files may be noticeably slow
private val localesWithLocalizedNumberRow = listOf("ar", "bn", "fa", "gu", "hi", "kn", "mr", "ne", "ur")

@Preview
@Composable
private fun Preview() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            PreferencesScreen { }
        }
    }
}
