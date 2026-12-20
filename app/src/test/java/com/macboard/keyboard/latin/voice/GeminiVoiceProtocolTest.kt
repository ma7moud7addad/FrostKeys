// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.voice

import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.voice.GeminiVoiceProtocol.GeminiVoiceConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeminiVoiceProtocolTest {

    @Test
    fun defaultsMatchPriorityHierarchyAndMultilingualPromptSpec() {
        val expectedModels = listOf(
            "gemini-helium",
            "gemini-3-flash-preview",
            "gemini-3.1-flash-lite",
            "gemini-3.5-flash-lite",
            "gemini-3.6-flash",
        )
        val expectedPrompt =
            "Strict verbatim transcription!\nif multilingual, transcribe every word in its native language."

        assertEquals(Settings.VOICE_ENGINE_GOOGLE, Defaults.PREF_VOICE_INPUT_ENGINE)
        assertEquals(expectedModels, GeminiVoiceProtocol.DEFAULT_MODELS)
        assertEquals(expectedModels, GeminiVoiceProtocol.parseModelList(null))
        assertEquals(expectedModels, GeminiVoiceProtocol.parseModelList(Defaults.PREF_VOICE_AI_MODELS))
        assertEquals("MINIMAL", Defaults.PREF_VOICE_AI_THINKING_LEVEL)
        assertEquals(expectedPrompt, Defaults.PREF_VOICE_AI_PROMPT)
        assertEquals(expectedPrompt, GeminiVoiceProtocol.DEFAULT_PROMPT)
        assertEquals("", Defaults.PREF_VOICE_AI_TEMPERATURE)
        assertEquals(2048, Defaults.PREF_VOICE_AI_MAX_OUTPUT_TOKENS)
        assertEquals(15, Defaults.PREF_VOICE_AI_TIMEOUT_SECONDS)

        val defaultConfig = GeminiVoiceConfig()
        assertEquals("gemini-helium", defaultConfig.model)
        assertEquals("MINIMAL", defaultConfig.thinkingLevel)
        assertEquals(expectedPrompt, defaultConfig.prompt)
        assertNull(defaultConfig.temperature)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-helium:generateContent",
            GeminiVoiceProtocol.endpointUrl(defaultConfig.model)
        )
    }

    @Test
    fun modelListSerializationDeduplicationAndSummaryFormatting() {
        val encoded = GeminiVoiceProtocol.encodeModelList(
            listOf("  gemini-3.5-flash-lite ", "models/gemini-helium", "gemini-3.5-flash-lite", "")
        )
        assertEquals(
            listOf("gemini-3.5-flash-lite", "gemini-helium"),
            GeminiVoiceProtocol.parseModelList(encoded),
        )

        // Explicitly empty list encodes sentinel and parses back to empty (not DEFAULT_MODELS)
        val encodedEmpty = GeminiVoiceProtocol.encodeModelList(emptyList())
        assertEquals(GeminiVoiceProtocol.EMPTY_MODELS_SENTINEL, encodedEmpty)
        assertEquals(emptyList(), GeminiVoiceProtocol.parseModelList(encodedEmpty))

        // Summary formatting
        assertEquals("gemini-helium (+4)", GeminiVoiceProtocol.formatModelsSummary(GeminiVoiceProtocol.DEFAULT_MODELS, "None"))
        assertEquals("gemini-helium", GeminiVoiceProtocol.formatModelsSummary(listOf("gemini-helium"), "None"))
        assertEquals("None", GeminiVoiceProtocol.formatModelsSummary(emptyList(), "None"))
    }

    @Test
    fun waterfallStopsOnFirstSuccessFallsThroughOnErrorsAndRespectsCancellation() {
        // 1. First model succeeds -> stops immediately
        val res1 = GeminiVoiceProtocol.executeWaterfall(
            models = GeminiVoiceProtocol.DEFAULT_MODELS,
            isCancelled = { false },
            attemptModel = { model -> if (model == "gemini-helium") "Hello" else "Should not run" },
        )
        assertEquals("Hello", res1.text)
        assertEquals("gemini-helium", res1.succeededModel)
        assertEquals(listOf("gemini-helium"), res1.attemptedModels)
        assertFalse(res1.emptyModelList)
        assertFalse(res1.cancelled)

        // 2. First two fail (null & exception), third succeeds -> stops before 4th
        val res2 = GeminiVoiceProtocol.executeWaterfall(
            models = GeminiVoiceProtocol.DEFAULT_MODELS,
            isCancelled = { false },
            attemptModel = { model ->
                when (model) {
                    "gemini-helium" -> null
                    "gemini-3-flash-preview" -> throw RuntimeException("HTTP 429")
                    "gemini-3.1-flash-lite" -> "  Transcribed text  "
                    else -> "Should not run"
                }
            },
        )
        assertEquals("Transcribed text", res2.text)
        assertEquals("gemini-3.1-flash-lite", res2.succeededModel)
        assertEquals(
            listOf("gemini-helium", "gemini-3-flash-preview", "gemini-3.1-flash-lite"),
            res2.attemptedModels,
        )

        // 3. All models fail -> returns null text, emptyModelList = false
        val res3 = GeminiVoiceProtocol.executeWaterfall(
            models = listOf("m1", "m2"),
            isCancelled = { false },
            attemptModel = { null },
        )
        assertNull(res3.text)
        assertNull(res3.succeededModel)
        assertEquals(listOf("m1", "m2"), res3.attemptedModels)
        assertFalse(res3.emptyModelList)

        // 4. Empty list -> emptyModelList = true
        val res4 = GeminiVoiceProtocol.executeWaterfall(
            models = emptyList(),
            isCancelled = { false },
            attemptModel = { "nope" },
        )
        assertNull(res4.text)
        assertTrue(res4.emptyModelList)

        // 5. Cancelled mid-waterfall -> stops immediately
        var cancelFlag = false
        val res5 = GeminiVoiceProtocol.executeWaterfall(
            models = listOf("m1", "m2", "m3"),
            isCancelled = { cancelFlag },
            attemptModel = {
                cancelFlag = true
                null
            },
        )
        assertTrue(res5.cancelled)
        assertEquals(listOf("m1"), res5.attemptedModels)
    }

    @Test
    fun modelAwareThinkingConfigMapsBudgetFor25AndLevelFor3xHeliumAnd4() {
        // 1. Custom Gemini 2.5 maps symbolic thinkingLevel -> numeric thinkingBudget
        val json25Minimal = GeminiVoiceProtocol.buildGenerateContentRequestJson(
            audioBase64 = "AAAA",
            config = GeminiVoiceConfig(model = "gemini-2.5-flash-lite", thinkingLevel = "MINIMAL"),
        )
        val tc25Minimal = Json.parseToJsonElement(json25Minimal).jsonObject["generationConfig"]!!
            .jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals(0, tc25Minimal["thinkingBudget"]!!.jsonPrimitive.int)
        assertFalse(tc25Minimal.containsKey("thinkingLevel"))

        val json25Low = GeminiVoiceProtocol.buildGenerateContentRequestJson(
            audioBase64 = "AAAA",
            config = GeminiVoiceConfig(model = "gemini-2.5-pro", thinkingLevel = "LOW"),
        )
        val tc25Low = Json.parseToJsonElement(json25Low).jsonObject["generationConfig"]!!
            .jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals(1024, tc25Low["thinkingBudget"]!!.jsonPrimitive.int)

        // 2. Default 5 models use thinkingLevel (never thinkingBudget)
        for (model in GeminiVoiceProtocol.DEFAULT_MODELS) {
            val json = GeminiVoiceProtocol.buildGenerateContentRequestJson(
                audioBase64 = "AAAA",
                config = GeminiVoiceConfig(model = model, thinkingLevel = "MINIMAL"),
            )
            val tc = Json.parseToJsonElement(json).jsonObject["generationConfig"]!!
                .jsonObject["thinkingConfig"]!!.jsonObject
            assertEquals("MINIMAL", tc["thinkingLevel"]!!.jsonPrimitive.content)
            assertFalse(tc.containsKey("thinkingBudget"), "thinkingBudget must not be sent for $model")
        }

        // 3. Custom gemini-4-* clamps MINIMAL -> LOW, preserves HIGH
        val json4Minimal = GeminiVoiceProtocol.buildGenerateContentRequestJson(
            audioBase64 = "AAAA",
            config = GeminiVoiceConfig(model = "gemini-4-neon", thinkingLevel = "MINIMAL"),
        )
        val tc4Minimal = Json.parseToJsonElement(json4Minimal).jsonObject["generationConfig"]!!
            .jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals("LOW", tc4Minimal["thinkingLevel"]!!.jsonPrimitive.content)
    }

    @Test
    fun customModelPromptMaxTokensAndTemperatureRulesSerializeCleanly() {
        val defaultJson = GeminiVoiceProtocol.buildGenerateContentRequestJson("AAAA", GeminiVoiceConfig())
        val defaultGenConfig = Json.parseToJsonElement(defaultJson).jsonObject["generationConfig"]!!.jsonObject
        assertFalse(defaultGenConfig.containsKey("temperature"))
        assertEquals(2048, defaultGenConfig["maxOutputTokens"]!!.jsonPrimitive.int)

        val customJson = GeminiVoiceProtocol.buildGenerateContentRequestJson(
            audioBase64 = "BBBB",
            config = GeminiVoiceConfig(
                model = "gemini-3.1-custom-exp",
                thinkingLevel = "MEDIUM",
                prompt = "Clean Egyptian Arabic dictation.",
                temperature = 0.4,
                maxOutputTokens = 4096,
            ),
        )
        val root = Json.parseToJsonElement(customJson).jsonObject
        val systemText = root["system_instruction"]!!.jsonObject["parts"]!!.jsonArray[0]
            .jsonObject["text"]!!.jsonPrimitive.content
        assertEquals("Clean Egyptian Arabic dictation.", systemText)

        val genConfig = root["generationConfig"]!!.jsonObject
        assertEquals("MEDIUM", genConfig["thinkingConfig"]!!.jsonObject["thinkingLevel"]!!.jsonPrimitive.content)
        assertEquals(0.4, genConfig["temperature"]!!.jsonPrimitive.double, 0.001)
        assertEquals(4096, genConfig["maxOutputTokens"]!!.jsonPrimitive.int)

        for (unsupportedModel in listOf("gemini-3.5-flash-lite", "gemini-3.6-flash", "gemini-4-neon")) {
            val json = GeminiVoiceProtocol.buildGenerateContentRequestJson(
                audioBase64 = "CCCC",
                config = GeminiVoiceConfig(model = unsupportedModel, temperature = 0.7),
            )
            val gc = Json.parseToJsonElement(json).jsonObject["generationConfig"]!!.jsonObject
            assertFalse(gc.containsKey("temperature"), "Temperature must be omitted on $unsupportedModel")
        }
    }

    @Test
    fun extractTranscribedTextAndApiErrorMessages() {
        val response = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "thought": true, "text": "internal reasoning" },
                      { "text": "  Hello world  " }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals("Hello world", GeminiVoiceProtocol.extractTranscribedText(response))
        assertNull(GeminiVoiceProtocol.extractTranscribedText("{}"))
        assertNull(GeminiVoiceProtocol.extractTranscribedText("not json"))

        val errorBody = """{"error":{"code":404,"message":"Model not found for your API key tier."}}"""
        assertEquals(
            "HTTP 404: Model not found for your API key tier.",
            GeminiVoiceProtocol.extractApiErrorMessage(404, errorBody)
        )
        assertEquals("HTTP 500", GeminiVoiceProtocol.extractApiErrorMessage(500, ""))
    }

    @Test
    fun dualModeGestureSupportsShortTapToggleAndPressAndHoldPushToTalk() {
        val sm = VoiceGestureStateMachine()

        assertEquals(VoiceGestureStateMachine.Action.START_RECORDING, sm.onMicDown(1000L))
        assertEquals(VoiceGestureStateMachine.Action.LOCK_RECORDING, sm.onMicUp(1200L))
        assertEquals(VoiceGestureStateMachine.Action.STOP_AND_TRANSCRIBE, sm.onMicDown(4000L))
        assertEquals(VoiceGestureStateMachine.Action.NONE, sm.onMicUp(4100L))
        sm.onTranscriptionFinished()

        assertEquals(VoiceGestureStateMachine.Action.START_RECORDING, sm.onMicDown(5000L))
        assertEquals(VoiceGestureStateMachine.Action.STOP_AND_TRANSCRIBE, sm.onMicUp(5800L))
        assertEquals(VoiceGestureStateMachine.Action.CANCEL, sm.onCancelClicked())
        assertEquals(VoiceGestureStateMachine.State.IDLE, sm.state)

        assertEquals(VoiceGestureStateMachine.Action.START_RECORDING, sm.onToggleClick(10_000L))
        assertEquals(VoiceGestureStateMachine.Action.DISCARD_TOO_SHORT, sm.onSendClicked(10_150L))
        assertEquals(VoiceGestureStateMachine.State.IDLE, sm.state)
    }

    @Test
    fun timerAndAmplitudeFormatting() {
        assertEquals("0:00", GeminiVoiceProtocol.formatElapsedTimer(0L))
        assertEquals("0:04", GeminiVoiceProtocol.formatElapsedTimer(4_500L))
        assertEquals("1:05", GeminiVoiceProtocol.formatElapsedTimer(65_000L))
        assertEquals(0f, GeminiVoiceProtocol.normalizeAmplitude(0))
        assertTrue(GeminiVoiceProtocol.normalizeAmplitude(4000) in 0.1f..0.95f)
        assertEquals(1f, GeminiVoiceProtocol.normalizeAmplitude(32767), 0.001f)
    }
}
