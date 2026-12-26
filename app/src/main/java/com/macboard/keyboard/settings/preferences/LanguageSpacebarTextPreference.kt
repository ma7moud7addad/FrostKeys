// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.preferences

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.settings.SpacebarTextHelper
import com.macboard.keyboard.latin.utils.getActivity
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.settings.SettingsActivity
import com.macboard.keyboard.settings.contentTextDirectionStyle
import com.macboard.keyboard.settings.dialogs.ThreeButtonAlertDialog

@Composable
fun LanguageSpacebarTextPreference() {
    val context = LocalContext.current
    val prefs = context.prefs()
    var revision by remember { mutableIntStateOf(0) }
    val enabledLanguages = remember(revision) { SpacebarTextHelper.getEnabledLanguages(context) }
    val summary = remember(revision, enabledLanguages) {
        SpacebarTextHelper.formatSummary(prefs, enabledLanguages)
    }
    var showDialog by rememberSaveable { mutableStateOf(false) }

    Preference(
        name = stringResource(R.string.prefs_space_bar_text),
        description = summary?.let { text ->
            // Keep Preference summary compact; single-line ellipsized when many languages are enabled
            if (text.length > 64) text.take(61) + "…" else text
        },
        onClick = { showDialog = true }
    )

    if (showDialog) {
        val currentMap = SpacebarTextHelper.loadPerLanguageMap(prefs)
        val fallback = SpacebarTextHelper.resolveLegacyFallback(prefs)
        val initialValues = enabledLanguages.associate { entry ->
            entry.languageCode to (currentMap[entry.languageCode] ?: fallback)
        }
        SpacebarTextDialog(
            enabledLanguages = enabledLanguages,
            initialValues = initialValues,
            onDismissRequest = { showDialog = false },
            onConfirmed = { updatedValues ->
                SpacebarTextHelper.savePerLanguageTexts(prefs, updatedValues)
                (context.getActivity() as? SettingsActivity)?.prefChanged()
                KeyboardSwitcher.getInstance().setThemeNeedsReload()
                revision++
                showDialog = false
            },
            onDefault = {
                SpacebarTextHelper.resetLanguagesToDefault(
                    prefs = prefs,
                    languageCodes = enabledLanguages.map { it.languageCode },
                )
                (context.getActivity() as? SettingsActivity)?.prefChanged()
                KeyboardSwitcher.getInstance().setThemeNeedsReload()
                revision++
                showDialog = false
            },
        )
    }
}

@Composable
private fun SpacebarTextDialog(
    enabledLanguages: List<SpacebarTextHelper.EnabledLanguageEntry>,
    initialValues: Map<String, String>,
    onDismissRequest: () -> Unit,
    onConfirmed: (Map<String, String>) -> Unit,
    onDefault: () -> Unit,
) {
    val fieldValues = remember(enabledLanguages, initialValues) {
        mutableStateMapOf<String, String>().apply {
            for (entry in enabledLanguages) {
                put(entry.languageCode, initialValues[entry.languageCode] ?: "")
            }
        }
    }

    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { onConfirmed(fieldValues.toMap()) },
        title = { Text(stringResource(R.string.prefs_space_bar_text)) },
        neutralButtonText = stringResource(R.string.button_default),
        onNeutral = onDefault,
        content = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (entry in enabledLanguages) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = entry.displayName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        OutlinedTextField(
                            value = fieldValues[entry.languageCode] ?: "",
                            onValueChange = { fieldValues[entry.languageCode] = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            textStyle = contentTextDirectionStyle,
                        )
                    }
                }
            }
        },
    )
}
