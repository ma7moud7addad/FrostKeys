// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.macboard.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.utils.LayoutUtilsCustom

/**
 * In-Studio Code Editor overlay (`</>`) hosted directly inside [VisualLayoutStudioDialog].
 *
 * - Never closes or resets the Studio session on Cancel/Back.
 * - Supports toggling between the active page's JSON and `Functional` JSON when viewing a page
 *   that has a Bottom Functional Row (`Main`, `Symbols`, `More`, `D-Pad`).
 * - On `Apply`, validates the JSON via [LayoutUtilsCustom.checkLayout] + [LayoutParser], then
 *   hands the validated JSON back to the Studio so it re-parses directly into live visual state
 *   (pushed onto Undo/Redo and marked dirty).
 */
@Composable
internal fun StudioCodeEditorOverlay(
    pageTitle: String,
    initialPageJson: String,
    initialFunctionalSliceJson: String?,
    initialFunctionalFullJson: String?,
    startOnFunctional: Boolean,
    onDismiss: () -> Unit,
    onApplyJson: (isFunctional: Boolean, isFullFunctional: Boolean, validatedJson: String) -> Unit,
) {
    val ctx = LocalContext.current
    val supportsFunctionalToggle = initialFunctionalSliceJson != null && initialFunctionalFullJson != null
    var editingFunctional by remember(startOnFunctional, supportsFunctionalToggle) {
        mutableStateOf(startOnFunctional && supportsFunctionalToggle)
    }
    var showFullFunctional by remember { mutableStateOf(false) }
    var pageDraft by remember(initialPageJson) { mutableStateOf(initialPageJson) }
    var functionalSliceDraft by remember(initialFunctionalSliceJson) { mutableStateOf(initialFunctionalSliceJson.orEmpty()) }
    var functionalFullDraft by remember(initialFunctionalFullJson) { mutableStateOf(initialFunctionalFullJson.orEmpty()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val activeDraft = when {
        !editingFunctional -> pageDraft
        showFullFunctional -> functionalFullDraft
        else -> functionalSliceDraft
    }

    fun validateAndApply() {
        val candidate = activeDraft.trim()
        val valid = try {
            LayoutUtilsCustom.checkLayout(candidate, ctx) &&
                (!candidate.startsWith("[") || LayoutParser.parseJsonString(candidate, strict = false).isNotEmpty())
        } catch (_: Exception) {
            false
        }
        if (!valid) {
            errorMessage = ctx.getString(R.string.visual_studio_code_invalid)
            return
        }
        errorMessage = null
        onApplyJson(editingFunctional, showFullFunctional, candidate)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(android.R.string.cancel),
                        )
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(
                            text = "$pageTitle — </>",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.visual_studio_code_editor),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = { validateAndApply() },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Text(stringResource(R.string.visual_studio_apply), fontSize = 13.sp)
                    }
                }

                if (supportsFunctionalToggle) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = !editingFunctional,
                            onClick = {
                                editingFunctional = false
                                errorMessage = null
                            },
                            label = { Text(stringResource(R.string.visual_studio_code_page_tab), fontSize = 12.sp) },
                            modifier = Modifier.height(30.dp),
                        )
                        FilterChip(
                            selected = editingFunctional,
                            onClick = {
                                editingFunctional = true
                                errorMessage = null
                            },
                            label = { Text(stringResource(R.string.visual_studio_code_functional_tab), fontSize = 12.sp) },
                            modifier = Modifier.height(30.dp),
                        )
                    }
                    if (editingFunctional) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = !showFullFunctional,
                                onClick = {
                                    showFullFunctional = false
                                    errorMessage = null
                                },
                                label = {
                                    Text(
                                        text = stringResource(R.string.visual_studio_code_page_only, pageTitle),
                                        fontSize = 11.sp,
                                    )
                                },
                                modifier = Modifier.height(26.dp),
                            )
                            FilterChip(
                                selected = showFullFunctional,
                                onClick = {
                                    showFullFunctional = true
                                    errorMessage = null
                                },
                                label = {
                                    Text(
                                        text = stringResource(R.string.visual_studio_code_full_json),
                                        fontSize = 11.sp,
                                    )
                                },
                                modifier = Modifier.height(26.dp),
                            )
                        }
                    }
                }

                HorizontalDivider()

                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }

                OutlinedTextField(
                    value = activeDraft,
                    onValueChange = { next ->
                        when {
                            !editingFunctional -> pageDraft = next
                            showFullFunctional -> functionalFullDraft = next
                            else -> functionalSliceDraft = next
                        }
                        if (errorMessage != null) errorMessage = null
                    },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(10.dp),
                )
            }
        }
    }
}
