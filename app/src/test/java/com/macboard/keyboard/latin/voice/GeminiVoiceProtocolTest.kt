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
    fun defaultsMatchFastLightweightSpec() {
        assertEquals(Settings.VOICE_ENGINE_GOOGLE, Defaults.PREF_VOICE_INPUT_ENGINE)
        assertEquals("gemini-3.1-flash-lite", Defaults.PREF_VOICE_AI_MODEL)
        assertEquals("MINIMAL", Defaults.PREF_VOICE_AI_THINKING_LEVEL)
        assertEquals(0, Defaults.PREF_VOICE_AI_THINKING_BUDGET)
        assertEquals("Strict verbatim transcription", Defaults.PREF_VOICE_AI_PROMPT)
        assertEquals("", Defaults.PREF_VOICE_AI_TEMPERATURE)
        assertEquals(2048, Defaults.PREF_VOICE_AI_MAX_OUTPUT_TOKENS)
        assertEquals(15, Defaults.PREF_VOICE_AI_TIMEOUT_SECONDS)

        val defaultConfig = GeminiVoiceConfig()
        assertEquals("gemini-3.1-flash-lite", defaultConfig.model)
        assertEquals("MINIMAL", defaultConfig.thinkingLevel)
        assertEquals("Strict verbatim transcription", defaultConfig.prompt)
        assertNull(defaultConfig.temperature)
        assertEquals(2048, defaultConfig.maxOutputTokens)
        assertEquals(15, defaultConfig.timeoutSeconds)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent",
            GeminiVoiceProtocol.endpointUrl(defaultConfig.model)
        )
    }

    @Test
    fun modelAwareThinkingConfigSerializesBudgetFor25AndLevelFor3xHeliumAnd4() {
        // 1. Gemini 2.5 uses numeric thinkingBudget (never thinkingLevel)
        val json25Default = GeminiVoiceProtocol.buildGenerateContentRequestJson(
            audioBase64 = "AAAA",
            config = GeminiVoiceConfig(model = "gemini-2.5-flash-lite", thinkingBudget = 0),
        )
        val tc25Default = Json.parseToJsonElement(json25Default).jsonObject["generationConfig"]!!
            .jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals(0, tc25Default["thinkingBudget"]!!.jsonPrimitive.int)
        assertFalse(tc25Default.containsKey("thinkingLevel"))

        val json25Custom = GeminiVoiceProtocol.buildGenerateContentRequestJson(
            audioBase64 = "AAAA",
            config = GeminiVoiceConfig(model = "gemini-2.5-pro-custom", thinkingBudget = 1024),
        )
        val tc25Custom = Json.parseToJsonElement(json25Custom).jsonObject["generationConfig"]!!
            .jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals(1024, tc25Custom["thinkingBudget"]!!.jsonPrimitive.int)

        // 2. Gemini 3.1 / 3.5 / Helium / 3-flash-preview use thinkingLevel (never thinkingBudget)
        for (model in listOf("gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-helium", "gemini-3-flash-preview")) {
            val json = GeminiVoiceProtocol.buildGenerateContentRequestJson(
                audioBase64 = "AAAA",
                config = GeminiVoiceConfig(model = model, thinkingLevel = "MINIMAL"),
            )
            val tc = Json.parseToJsonElement(json).jsonObject["generationConfig"]!!
                .jsonObject["thinkingConfig"]!!.jsonObject
            assertEquals("MINIMAL", tc["thinkingLevel"]!!.jsonPrimitive.content)
            assertFalse(tc.containsKey("thinkingBudget"), "thinkingBudget must not be sent for $model")
        }

        // 3. gemini-4-neon clamps MINIMAL -> LOW, while preserving HIGH
        val json4Minimal = GeminiVoiceProtocol.buildGenerateContentRequestJson(
            audioBase64 = "AAAA",
            config = GeminiVoiceConfig(model = "gemini-4-neon", thinkingLevel = "MINIMAL"),
        )
        val tc4Minimal = Json.parseToJsonElement(json4Minimal).jsonObject["generationConfig"]!!
            .jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals("LOW", tc4Minimal["thinkingLevel"]!!.jsonPrimitive.content)

        val json4High = GeminiVoiceProtocol.buildGenerateContentRequestJson(
            audioBase64 = "AAAA",
            config = GeminiVoiceConfig(model = "gemini-4-neon", thinkingLevel = "HIGH"),
        )
        val tc4High = Json.parseToJsonElement(json4High).jsonObject["generationConfig"]!!
            .jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals("HIGH", tc4High["thinkingLevel"]!!.jsonPrimitive.content)
    }

    @Test
    fun customModelPromptMaxTokensAndTemperatureRulesSerializeCleanly() {
        // Default Auto temperature is omitted
        val defaultJson = GeminiVoiceProtocol.buildGenerateContentRequestJson("AAAA", GeminiVoiceConfig())
        val defaultGenConfig = Json.parseToJsonElement(defaultJson).jsonObject["generationConfig"]!!.jsonObject
        assertFalse(defaultGenConfig.containsKey("temperature"))
        assertEquals(2048, defaultGenConfig["maxOutputTokens"]!!.jsonPrimitive.int)

        // Custom model + custom prompt + explicit temperature on supported model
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

        // Unsupported models omit temperature even if user configured one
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
