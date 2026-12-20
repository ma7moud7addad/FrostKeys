// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.dialogs

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.voice.GeminiVoiceProtocol
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Reorderable priority-hierarchy dialog for Gemini AI Voice models.
 * Mirrors [ReorderDialog] (long-press drag handle) with per-row delete, `+` Add model,
 * and Default / Cancel / OK actions.
 */
@Composable
fun AiVoiceModelsDialog(
    onDismissRequest: () -> Unit,
    onConfirmed: (List<String>) -> Unit,
    initialModels: List<String>,
    title: String,
) {
    var reorderableModels by remember(initialModels) { mutableStateOf(initialModels) }
    var showAddModelDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val dragDropState = rememberReorderableLazyListState(listState) { from, to ->
        if (from.index != to.index && from.index in reorderableModels.indices && to.index in reorderableModels.indices) {
            reorderableModels = reorderableModels.toMutableList().apply {
                add(to.index, removeAt(from.index))
            }
        }
    }

    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { onConfirmed(reorderableModels) },
        onNeutral = {
            reorderableModels = GeminiVoiceProtocol.DEFAULT_MODELS
            onConfirmed(GeminiVoiceProtocol.DEFAULT_MODELS)
        },
        neutralButtonText = stringResource(R.string.button_default),
        title = { Text(title) },
        content = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (reorderableModels.isEmpty()) {
                    Text(
                        text = stringResource(R.string.voice_ai_no_models_configured),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(reorderableModels, key = { it }) { modelId ->
                            ReorderableItem(
                                state = dragDropState,
                                key = modelId,
                            ) { dragging ->
                                val elevation by animateDpAsState(
                                    targetValue = if (dragging) 4.dp else 0.dp,
                                    label = "ai_voice_model_drag_elevation",
                                )
                                Surface(shadowElevation = elevation) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .longPressDraggableHandle()
                                            .heightIn(min = 40.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_drag_indicator),
                                            contentDescription = "Reorder",
                                            modifier = Modifier.padding(end = 8.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = modelId,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = {
                                                reorderableModels = reorderableModels.filterNot { it == modelId }
                                            },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_bin),
                                                contentDescription = stringResource(R.string.delete),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { showAddModelDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_plus),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.voice_ai_models_add))
                }
            }
        },
    )

    if (showAddModelDialog) {
        TextInputDialog(
            onDismissRequest = { showAddModelDialog = false },
            onConfirmed = { raw ->
                val cleaned = raw.trim().removePrefix("models/")
                if (cleaned.isNotEmpty() && cleaned !in reorderableModels) {
                    reorderableModels = reorderableModels + cleaned
                }
            },
            title = { Text(stringResource(R.string.voice_ai_models_add)) },
            description = { Text(stringResource(R.string.voice_ai_model_custom_hint)) },
            initialText = "",
            singleLine = true,
            checkTextValid = { raw ->
                val cleaned = raw.trim().removePrefix("models/")
                cleaned.isNotEmpty() && cleaned !in reorderableModels
            },
        )
    }
}
