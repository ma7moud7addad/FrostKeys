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
 * Pure-Kotlin protocol, prompt builder, JSON serializer/parser, and dual-mode gesture
 * state machine for Gemini AI Voice dictation.
 */
object GeminiVoiceProtocol {
    const val DEFAULT_CUSTOM_DICTIONARY = "MacroDroid, Termux, prompt, macros, theme"
    const val AUDIO_MIME_TYPE = "audio/mp4"
    const val THINKING_LEVEL_MINIMAL = "MINIMAL"
    const val HOLD_THRESHOLD_MS = 400L
    const val MIN_RECORDING_DURATION_MS = 300L
    const val MAX_RECORDING_DURATION_MS = 3L * 60L * 1000L

    data class ModelSpec(
        val name: String,
        val timeoutSeconds: Long,
    )

    /** Verified Gemini model fallback chain (both available on Free & Paid tiers). */
    val MODEL_FALLBACK_CHAIN: List<ModelSpec> = listOf(
        ModelSpec(name = "gemini-helium", timeoutSeconds = 15L),
        ModelSpec(name = "gemini-3.5-flash-lite", timeoutSeconds = 20L),
    )

    fun endpointUrl(modelName: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent"

    fun normalizeCustomDictionary(raw: String?): String {
        val cleaned = raw
            ?.split(',', '،')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.joinToString(", ")
            .orEmpty()
        return cleaned.ifEmpty { DEFAULT_CUSTOM_DICTIONARY }
    }

    fun buildSystemPrompt(customDictionary: String?): String {
        val dict = normalizeCustomDictionary(customDictionary)
        return """أنت محرر نصوص صوتية ذكي (مثل Wispr Flow). استمع للصوت واكتب النسخة النهائية المنظفة مباشرة.
القواعد الصارمة:
1. حافظ على اللهجة المصرية العامية كما نطقها المتحدث تماماً بدون تحويل للفصحى.
2. اكتب أي مصطلحات إنجليزية أو تقنية أو طبية بالحروف الإنجليزية الصحيحة (ولو قبلها أداة تعريف اكتبها هكذا: الـ default، الـ prompt).
3. احذف تماماً أي تلعثم أو حشو (آآآ، إممم)، واحذف أي تكرار غير مقصود للكلمات أو تصحيح ذاتي واكتب المعنى المقصود الصحيح فقط.
4. ضع علامات الترقيم المناسبة (، ؟ : .) والتنوين الصحيح (أصلًا، جدًا).
5. قسّم الكلام الطويل لفقرات منطقية، ولو المتحدث بيسرد عناصر أو أسئلة أو اختيارات ورا بعض حولها تلقائياً لقائمة نقطية تبدأ بـ (- ).
6. كلمات في قاموس المتحدث (انتبه لكتابتها بدقة لو اتقالت): $dict
7. أرجِع النص النهائي المنظف فقط بدون أي مقدمات أو شروحات أو علامات تنصيص."""
    }

    /**
     * Builds the Gemini generateContent JSON request payload with inline audio data and
     * thinkingConfig.thinkingLevel = "MINIMAL" (never deprecated thinkingBudget).
     */
    fun buildGenerateContentRequestJson(
        audioBase64: String,
        customDictionary: String?,
        mimeType: String = AUDIO_MIME_TYPE,
    ): String {
        val payload = buildJsonObject {
            put("system_instruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject {
                        put("text", buildSystemPrompt(customDictionary))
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
                    put("thinkingLevel", THINKING_LEVEL_MINIMAL)
                })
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
