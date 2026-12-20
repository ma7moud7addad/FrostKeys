// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.voice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.ln

/**
 * Pure-Kotlin protocol, priority-ordered model fallback engine, model-aware config serializer,
 * response/error parser, and dual-mode gesture state machine for Gemini AI Voice dictation.
 */
object GeminiVoiceProtocol {
    const val DEFAULT_MODEL = "gemini-helium"
    const val EMPTY_MODELS_SENTINEL = "__empty__"
    const val DEFAULT_PROMPT =
        "Strict verbatim transcription!\nif multilingual, transcribe every word in its native language."
    const val AUDIO_MIME_TYPE = "audio/mp4"

    const val THINKING_LEVEL_MINIMAL = "MINIMAL"
    const val THINKING_LEVEL_LOW = "LOW"
    const val THINKING_LEVEL_MEDIUM = "MEDIUM"
    const val THINKING_LEVEL_HIGH = "HIGH"
    const val DEFAULT_THINKING_BUDGET = 0
    const val DEFAULT_MAX_OUTPUT_TOKENS = 2048
    const val DEFAULT_TIMEOUT_SECONDS = 15

    const val HOLD_THRESHOLD_MS = 400L
    const val MIN_RECORDING_DURATION_MS = 300L
    const val MAX_RECORDING_DURATION_MS = 3L * 60L * 1000L

    val DEFAULT_MODELS: List<String> = listOf(
        "gemini-helium",
        "gemini-3-flash-preview",
        "gemini-3.1-flash-lite",
        "gemini-3.5-flash-lite",
        "gemini-3.6-flash",
    )

    val THINKING_LEVELS: List<String> = listOf(
        THINKING_LEVEL_MINIMAL,
        THINKING_LEVEL_LOW,
        THINKING_LEVEL_MEDIUM,
        THINKING_LEVEL_HIGH,
    )

    val TIMEOUT_OPTIONS_SECONDS: List<Int> = listOf(10, 15, 20, 30, 60)

    data class GeminiVoiceConfig(
        val model: String = DEFAULT_MODEL,
        val thinkingLevel: String = THINKING_LEVEL_MINIMAL,
        val thinkingBudget: Int = DEFAULT_THINKING_BUDGET,
        val prompt: String = DEFAULT_PROMPT,
        val temperature: Double? = null,
        val maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
        val timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    )

    data class WaterfallResult(
        val text: String?,
        val attemptedModels: List<String>,
        val succeededModel: String?,
        val emptyModelList: Boolean = false,
        val cancelled: Boolean = false,
    )

    /**
     * Parses a persisted priority model list.
     * - `null` (never configured) returns [DEFAULT_MODELS].
     * - [EMPTY_MODELS_SENTINEL] or blank string returns an empty list (user removed all models).
     * - Otherwise parses newline/comma-separated IDs, trimmed and deduplicated preserving order.
     */
    fun parseModelList(raw: String?): List<String> {
        if (raw == null) return DEFAULT_MODELS
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == EMPTY_MODELS_SENTINEL) return emptyList()
        return trimmed
            .split('\n', ',')
            .map { it.trim().removePrefix("models/") }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun encodeModelList(models: List<String>): String {
        val cleaned = models
            .map { it.trim().removePrefix("models/") }
            .filter { it.isNotEmpty() }
            .distinct()
        return if (cleaned.isEmpty()) EMPTY_MODELS_SENTINEL else cleaned.joinToString("\n")
    }

    fun formatModelsSummary(models: List<String>, noneLabel: String): String = when {
        models.isEmpty() -> noneLabel
        models.size == 1 -> models[0]
        else -> "${models[0]} (+${models.size - 1})"
    }

    /**
     * Executes sequential waterfall transcription across [models] in priority order.
     * Stops immediately on the first non-empty response or cancellation.
     */
    fun executeWaterfall(
        models: List<String>,
        isCancelled: () -> Boolean,
        attemptModel: (modelId: String) -> String?,
    ): WaterfallResult {
        if (models.isEmpty()) {
            return WaterfallResult(
                text = null,
                attemptedModels = emptyList(),
                succeededModel = null,
                emptyModelList = true,
            )
        }
        val attempted = mutableListOf<String>()
        for (model in models) {
            if (isCancelled()) {
                return WaterfallResult(
                    text = null,
                    attemptedModels = attempted,
                    succeededModel = null,
                    cancelled = true,
                )
            }
            attempted += model
            val text = try {
                attemptModel(model)?.trim()?.takeIf { it.isNotEmpty() }
            } catch (_: Exception) {
                null
            }
            if (isCancelled()) {
                return WaterfallResult(
                    text = null,
                    attemptedModels = attempted,
                    succeededModel = null,
                    cancelled = true,
                )
            }
            if (!text.isNullOrEmpty()) {
                return WaterfallResult(
                    text = text,
                    attemptedModels = attempted,
                    succeededModel = model,
                )
            }
        }
        return WaterfallResult(
            text = null,
            attemptedModels = attempted,
            succeededModel = null,
        )
    }

    fun endpointUrl(modelName: String): String {
        val cleanModel = modelName.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        return "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"
    }

    /** Gemini 2.5 models use numeric thinkingBudget; Gemini 3.x / Helium / 4 use thinkingLevel. */
    fun usesNumericThinkingBudget(modelId: String): Boolean =
        modelId.trim().removePrefix("models/").lowercase().startsWith("gemini-2.5")

    /** Models like gemini-4-* do not support MINIMAL thinking level and require at least LOW. */
    fun supportsMinimalThinkingLevel(modelId: String): Boolean {
        val id = modelId.trim().removePrefix("models/").lowercase()
        return !id.startsWith("gemini-4")
    }

    fun resolveThinkingLevel(modelId: String, requestedLevel: String): String {
        val normalized = when (requestedLevel.trim().uppercase()) {
            THINKING_LEVEL_MINIMAL -> THINKING_LEVEL_MINIMAL
            THINKING_LEVEL_LOW -> THINKING_LEVEL_LOW
            THINKING_LEVEL_MEDIUM -> THINKING_LEVEL_MEDIUM
            THINKING_LEVEL_HIGH -> THINKING_LEVEL_HIGH
            else -> THINKING_LEVEL_MINIMAL
        }
        return if (normalized == THINKING_LEVEL_MINIMAL && !supportsMinimalThinkingLevel(modelId)) {
            THINKING_LEVEL_LOW
        } else {
            normalized
        }
    }

    /** Maps a symbolic thinking level to a numeric thinkingBudget for custom gemini-2.5-* models. */
    fun mapThinkingLevelToBudget(requestedLevel: String): Int = when (requestedLevel.trim().uppercase()) {
        THINKING_LEVEL_MINIMAL -> 0
        THINKING_LEVEL_LOW -> 1024
        THINKING_LEVEL_MEDIUM -> 4096
        THINKING_LEVEL_HIGH -> 8192
        else -> 0
    }

    /** Newer models (gemini-3.5-flash-lite, gemini-3.6-flash, gemini-4*) reject or deprecate custom temperature. */
    fun supportsCustomTemperature(modelId: String): Boolean {
        val id = modelId.trim().removePrefix("models/").lowercase()
        return id != "gemini-3.5-flash-lite" &&
            id != "gemini-3.6-flash" &&
            !id.startsWith("gemini-4")
    }

    fun parseOptionalTemperature(raw: String?): Double? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val value = trimmed.toDoubleOrNull() ?: return null
        if (!value.isFinite() || value < 0.0 || value > 2.0) return null
        return value
    }

    /**
     * Builds the Gemini generateContent JSON request payload honoring the target model,
     * model-aware thinkingConfig, prompt, maxOutputTokens, and optional temperature.
     */
    fun buildGenerateContentRequestJson(
        audioBase64: String,
        config: GeminiVoiceConfig = GeminiVoiceConfig(),
        mimeType: String = AUDIO_MIME_TYPE,
    ): String {
        val effectivePrompt = config.prompt.trim().ifEmpty { DEFAULT_PROMPT }
        val effectiveModel = config.model.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        val payload = buildJsonObject {
            put("system_instruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject {
                        put("text", effectivePrompt)
                    })
                })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("inline_data", buildJsonObject {
                                put("mime_type", mimeType)
                                put("data", audioBase64)
                            })
                        })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("thinkingConfig", buildJsonObject {
                    if (usesNumericThinkingBudget(effectiveModel)) {
                        put("thinkingBudget", mapThinkingLevelToBudget(config.thinkingLevel))
                    } else {
                        put("thinkingLevel", resolveThinkingLevel(effectiveModel, config.thinkingLevel))
                    }
                })
                put("maxOutputTokens", config.maxOutputTokens.coerceAtLeast(1))
                val temp = config.temperature
                if (temp != null && temp.isFinite() && supportsCustomTemperature(effectiveModel)) {
                    put("temperature", temp.coerceIn(0.0, 2.0))
                }
            })
        }
        return payload.toString()
    }

    /**
     * Extracts the final cleaned text from a Gemini generateContent JSON response,
     * ignoring any internal thought parts.
     */
    fun extractTranscribedText(responseBody: String): String? {
        if (responseBody.isBlank()) return null
        return try {
            val root = Json.parseToJsonElement(responseBody).jsonObject
            val candidates = root["candidates"]?.jsonArray ?: return null
            if (candidates.isEmpty()) return null
            val parts = candidates[0].jsonObject["content"]?.jsonObject?.get("parts")?.jsonArray ?: return null
            val sb = StringBuilder()
            for (element in parts) {
                val part = element.jsonObject
                if (part["thought"]?.jsonPrimitive?.booleanOrNull == true) continue
                val text = part["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (text.isNotEmpty()) sb.append(text)
            }
            sb.toString().trim().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /** Extracts a concise HTTP + Gemini API error string for logging/diagnostics. */
    fun extractApiErrorMessage(httpCode: Int, responseBody: String): String {
        val apiMessage = try {
            Json.parseToJsonElement(responseBody)
                .jsonObject["error"]?.jsonObject
                ?.get("message")?.jsonPrimitive?.contentOrNull
                ?.trim()
        } catch (_: Exception) {
            null
        }
        return if (!apiMessage.isNullOrEmpty()) {
            val shortMsg = if (apiMessage.length > 140) apiMessage.take(137) + "..." else apiMessage
            "HTTP $httpCode: $shortMsg"
        } else {
            "HTTP $httpCode"
        }
    }

    fun formatElapsedTimer(elapsedMs: Long): String {
        val totalSeconds = (elapsedMs.coerceAtLeast(0L) / 1000L).toInt()
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return "$minutes:${seconds.toString().padStart(2, '0')}"
    }

    fun normalizeAmplitude(maxAmplitude: Int): Float {
        if (maxAmplitude <= 0) return 0f
        // Perceptual log scaling from MediaRecorder's 0..32767 range to 0f..1f
        val clamped = maxAmplitude.coerceIn(1, 32767).toDouble()
        val normalized = (ln(clamped / 300.0) / ln(32767.0 / 300.0)).toFloat()
        return normalized.coerceIn(0f, 1f)
    }
}

/**
 * Pure-Kotlin dual-mode gesture state machine supporting both:
 * - Short tap (< 400ms) -> hands-free toggle mode (RECORDING_LOCKED)
 * - Press & hold (>= 400ms) -> push-to-talk mode (stops & transcribes on release)
 */
class VoiceGestureStateMachine(
    private val holdThresholdMs: Long = GeminiVoiceProtocol.HOLD_THRESHOLD_MS,
    private val minRecordingDurationMs: Long = GeminiVoiceProtocol.MIN_RECORDING_DURATION_MS,
) {
    enum class State {
        IDLE,
        RECORDING_PRESSING,
        RECORDING_LOCKED,
        TRANSCRIBING,
    }

    enum class Action {
        NONE,
        START_RECORDING,
        LOCK_RECORDING,
        STOP_AND_TRANSCRIBE,
        DISCARD_TOO_SHORT,
        CANCEL,
    }

    var state: State = State.IDLE
        private set

    var recordingStartMs: Long = 0L
        private set

    fun onMicDown(nowMs: Long): Action {
        return when (state) {
            State.IDLE -> {
                state = State.RECORDING_PRESSING
                recordingStartMs = nowMs
                Action.START_RECORDING
            }
            State.RECORDING_LOCKED -> stopRecordingInternal(nowMs)
            State.RECORDING_PRESSING, State.TRANSCRIBING -> Action.NONE
        }
    }

    fun onMicUp(nowMs: Long): Action {
        if (state != State.RECORDING_PRESSING) return Action.NONE
        val heldMs = (nowMs - recordingStartMs).coerceAtLeast(0L)
        return if (heldMs < holdThresholdMs) {
            state = State.RECORDING_LOCKED
            Action.LOCK_RECORDING
        } else {
            state = State.TRANSCRIBING
            Action.STOP_AND_TRANSCRIBE
        }
    }

    fun onToggleClick(nowMs: Long): Action {
        return when (state) {
            State.IDLE -> {
                state = State.RECORDING_LOCKED
                recordingStartMs = nowMs
                Action.START_RECORDING
            }
            State.RECORDING_LOCKED, State.RECORDING_PRESSING -> stopRecordingInternal(nowMs)
            State.TRANSCRIBING -> Action.NONE
        }
    }

    fun onSendClicked(nowMs: Long): Action {
        return when (state) {
            State.RECORDING_LOCKED, State.RECORDING_PRESSING -> stopRecordingInternal(nowMs)
            State.IDLE, State.TRANSCRIBING -> Action.NONE
        }
    }

    fun onCancelClicked(): Action {
        if (state == State.IDLE) return Action.NONE
        state = State.IDLE
        recordingStartMs = 0L
        return Action.CANCEL
    }

    fun onMaxDurationReached(): Action {
        if (state != State.RECORDING_LOCKED && state != State.RECORDING_PRESSING) return Action.NONE
        state = State.TRANSCRIBING
        return Action.STOP_AND_TRANSCRIBE
    }

    fun onRecordingStartFailed() {
        state = State.IDLE
        recordingStartMs = 0L
    }

    fun onTranscriptionFinished() {
        state = State.IDLE
        recordingStartMs = 0L
    }

    fun reset() {
        state = State.IDLE
        recordingStartMs = 0L
    }

    private fun stopRecordingInternal(nowMs: Long): Action {
        val elapsedMs = (nowMs - recordingStartMs).coerceAtLeast(0L)
        return if (elapsedMs < minRecordingDurationMs) {
            state = State.IDLE
            recordingStartMs = 0L
            Action.DISCARD_TOO_SHORT
        } else {
            state = State.TRANSCRIBING
            Action.STOP_AND_TRANSCRIBE
        }
    }
}
