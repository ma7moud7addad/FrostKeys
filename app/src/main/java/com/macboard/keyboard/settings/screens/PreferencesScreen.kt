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
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.macboard.keyboard.keyboard.KeyboardLayoutSet
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.latin.AudioAndHapticFeedbackManager
import com.macboard.keyboard.latin.ClipboardHistoryManager
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.database.ClipboardDao
import com.macboard.keyboard.latin.permissions.PermissionsUtil
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.Log
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.getActivity
import com.macboard.keyboard.latin.utils.locale
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.settings.preferences.ListPreference
import com.macboard.keyboard.settings.Setting
import com.macboard.keyboard.settings.preferences.ReorderSwitchPreference
import com.macboard.keyboard.settings.SearchSettingsScreen
import com.macboard.keyboard.settings.SettingsActivity
import com.macboard.keyboard.settings.dialogs.ConfirmationDialog
import com.macboard.keyboard.settings.preferences.Preference
import com.macboard.keyboard.settings.preferences.SliderPreference
import com.macboard.keyboard.settings.preferences.SettingsSwitch
import com.macboard.keyboard.settings.preferences.SwitchPreference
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
            Settings.PREF_VOICE_AI_MODEL else null,
        if (prefs.getString(Settings.PREF_VOICE_INPUT_ENGINE, Defaults.PREF_VOICE_INPUT_ENGINE) == Settings.VOICE_ENGINE_GEMINI) {
            val activeVoiceModel = prefs.getString(Settings.PREF_VOICE_AI_MODEL, Defaults.PREF_VOICE_AI_MODEL)
                .orEmpty().ifEmpty { Defaults.PREF_VOICE_AI_MODEL }
            if (com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.usesNumericThinkingBudget(activeVoiceModel))
                Settings.PREF_VOICE_AI_THINKING_BUDGET
            else
                Settings.PREF_VOICE_AI_THINKING_LEVEL
        } else null,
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
        if (clipboardHistoryEnabled) Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST else null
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
    Setting(context, Settings.PREF_VOICE_AI_MODEL, R.string.voice_ai_model_title) { setting ->
        val ctx = LocalContext.current
        val prefs = ctx.prefs()
        val currentModel = prefs.getString(setting.key, Defaults.PREF_VOICE_AI_MODEL)
            .orEmpty().ifEmpty { Defaults.PREF_VOICE_AI_MODEL }
        var showModelList by remember { mutableStateOf(false) }
        var showCustomInput by remember { mutableStateOf(false) }
        val presetItems = listOf(
            "gemini-3.1-flash-lite" to stringResource(R.string.voice_ai_model_desc_31_lite),
            "gemini-3.5-flash-lite" to stringResource(R.string.voice_ai_model_desc_35_lite),
            "gemini-2.5-flash-lite" to stringResource(R.string.voice_ai_model_desc_25_lite),
            "gemini-helium" to stringResource(R.string.voice_ai_model_desc_helium),
            "gemini-3-flash-preview" to stringResource(R.string.voice_ai_model_desc_3_flash),
            "gemini-3.6-flash" to stringResource(R.string.voice_ai_model_desc_36_flash),
            "gemini-4-neon" to stringResource(R.string.voice_ai_model_desc_4_neon),
            com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.CUSTOM_MODEL_SENTINEL to
                stringResource(R.string.voice_ai_model_custom),
        )
        Preference(
            name = setting.title,
            description = currentModel,
            onClick = { showModelList = true }
        )
        if (showModelList) {
            val isPreset = com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.PRESET_MODELS.contains(currentModel)
            val selectedEntry = if (isPreset) {
                presetItems.firstOrNull { it.first == currentModel }
            } else {
                presetItems.last()
            }
            com.macboard.keyboard.settings.dialogs.ListPickerDialog(
                onDismissRequest = { showModelList = false },
                items = presetItems,
                selectedItem = selectedEntry,
                onItemSelected = { picked ->
                    if (picked.first == com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.CUSTOM_MODEL_SENTINEL) {
                        showCustomInput = true
                    } else {
                        prefs.edit { putString(setting.key, picked.first) }
                    }
                },
                title = { Text(setting.title) },
                getItemName = {
                    if (it.first == com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.CUSTOM_MODEL_SENTINEL) {
                        it.second
                    } else {
                        it.first
                    }
                },
                getItemDescription = {
                    if (it.first == com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.CUSTOM_MODEL_SENTINEL) {
                        if (!isPreset) currentModel else null
                    } else {
                        it.second
                    }
                },
            )
        }
        if (showCustomInput) {
            val isPreset = com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.PRESET_MODELS.contains(currentModel)
            com.macboard.keyboard.settings.dialogs.TextInputDialog(
                onDismissRequest = { showCustomInput = false },
                onConfirmed = { text ->
                    val cleaned = text.trim()
                    if (cleaned.isNotEmpty()) {
                        prefs.edit { putString(setting.key, cleaned) }
                    }
                },
                title = { Text(stringResource(R.string.voice_ai_model_custom)) },
                description = { Text(stringResource(R.string.voice_ai_model_custom_hint)) },
                initialText = if (isPreset) "" else currentModel,
                singleLine = true,
                checkTextValid = { it.trim().isNotEmpty() },
                neutralButtonText = stringResource(R.string.reset_to_default),
                onNeutral = { prefs.edit { putString(setting.key, Defaults.PREF_VOICE_AI_MODEL) } },
            )
        }
    },
    Setting(context, Settings.PREF_VOICE_AI_THINKING_LEVEL, R.string.voice_ai_thinking_level_title) { setting ->
        val prefs = LocalContext.current.prefs()
        val activeModel = prefs.getString(Settings.PREF_VOICE_AI_MODEL, Defaults.PREF_VOICE_AI_MODEL)
            .orEmpty().ifEmpty { Defaults.PREF_VOICE_AI_MODEL }
        val supportsMinimal = com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.supportsMinimalThinkingLevel(activeModel)
        val levelItems = buildList {
            if (supportsMinimal) {
                add(stringResource(R.string.voice_ai_thinking_minimal) to com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_MINIMAL)
            }
            add(stringResource(R.string.voice_ai_thinking_low) to com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_LOW)
            add(stringResource(R.string.voice_ai_thinking_medium) to com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_MEDIUM)
            add(stringResource(R.string.voice_ai_thinking_high) to com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_HIGH)
        }
        val effectiveDefault = if (supportsMinimal) Defaults.PREF_VOICE_AI_THINKING_LEVEL else com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_LOW
        if (!supportsMinimal && prefs.getString(setting.key, Defaults.PREF_VOICE_AI_THINKING_LEVEL) == com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_MINIMAL) {
            prefs.edit { putString(setting.key, com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.THINKING_LEVEL_LOW) }
        }
        ListPreference(
            setting = setting,
            items = levelItems,
            default = effectiveDefault,
        )
    },
    Setting(context, Settings.PREF_VOICE_AI_THINKING_BUDGET, R.string.voice_ai_thinking_budget_title) { setting ->
        val prefs = LocalContext.current.prefs()
        val currentBudget = prefs.getInt(setting.key, Defaults.PREF_VOICE_AI_THINKING_BUDGET)
        var showDialog by remember { mutableStateOf(false) }
        Preference(
            name = setting.title,
            description = currentBudget.toString(),
            onClick = { showDialog = true }
        )
        if (showDialog) {
            com.macboard.keyboard.settings.dialogs.TextInputDialog(
                onDismissRequest = { showDialog = false },
                onConfirmed = { text ->
                    text.trim().toIntOrNull()?.takeIf { it >= -1 }?.let { budget ->
                        prefs.edit { putInt(setting.key, budget) }
                    }
                },
                title = { Text(setting.title) },
                description = { Text(stringResource(R.string.voice_ai_thinking_budget_info)) },
                initialText = currentBudget.toString(),
                singleLine = true,
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                checkTextValid = { s -> s.trim().toIntOrNull()?.let { it >= -1 } == true },
                neutralButtonText = stringResource(R.string.reset_to_default),
                onNeutral = { prefs.edit { putInt(setting.key, Defaults.PREF_VOICE_AI_THINKING_BUDGET) } },
            )
        }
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
private val localesWithLocalizedNumberRow = listOf("ar")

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
