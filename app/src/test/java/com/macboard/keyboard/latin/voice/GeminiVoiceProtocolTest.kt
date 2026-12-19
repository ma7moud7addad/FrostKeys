// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.voice

import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import kotlinx.serialization.json.Json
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
    fun defaultsAndModelFallbackChainAreConfiguredCorrectly() {
        assertEquals(Settings.VOICE_ENGINE_GOOGLE, Defaults.PREF_VOICE_INPUT_ENGINE)
        assertEquals("MacroDroid, Termux, prompt, macros, theme", Defaults.PREF_VOICE_CUSTOM_DICTIONARY)

        assertEquals(2, GeminiVoiceProtocol.MODEL_FALLBACK_CHAIN.size)
        assertEquals("gemini-helium", GeminiVoiceProtocol.MODEL_FALLBACK_CHAIN[0].name)
        assertEquals(15L, GeminiVoiceProtocol.MODEL_FALLBACK_CHAIN[0].timeoutSeconds)
        assertEquals("gemini-3.5-flash-lite", GeminiVoiceProtocol.MODEL_FALLBACK_CHAIN[1].name)
        assertEquals(20L, GeminiVoiceProtocol.MODEL_FALLBACK_CHAIN[1].timeoutSeconds)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-helium:generateContent",
            GeminiVoiceProtocol.endpointUrl("gemini-helium")
        )
    }

    @Test
    fun requestJsonUsesMinimalThinkingLevelAndInjectsCustomDictionary() {
        val json = GeminiVoiceProtocol.buildGenerateContentRequestJson(
            audioBase64 = "AAAA",
            customDictionary = "FrostKeys, MacroDroid، Termux",
        )
        assertFalse(json.contains("thinkingBudget"), "Deprecated thinkingBudget must never be sent")

        val root = Json.parseToJsonElement(json).jsonObject
        val systemText = root["system_instruction"]!!.jsonObject["parts"]!!.jsonArray[0]
            .jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(systemText.contains("Wispr Flow"))
        assertTrue(systemText.contains("FrostKeys, MacroDroid, Termux"))

        val inlineData = root["contents"]!!.jsonArray[0]
            .jsonObject["parts"]!!.jsonArray[0]
            .jsonObject["inline_data"]!!.jsonObject
        assertEquals("audio/mp4", inlineData["mime_type"]!!.jsonPrimitive.content)
        assertEquals("AAAA", inlineData["data"]!!.jsonPrimitive.content)

        val thinkingLevel = root["generationConfig"]!!.jsonObject["thinkingConfig"]!!
            .jsonObject["thinkingLevel"]!!.jsonPrimitive.content
        assertEquals("MINIMAL", thinkingLevel)
    }

    @Test
    fun extractTranscribedTextSkipsThoughtPartsAndTrims() {
        val response = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "thought": true, "text": "internal reasoning" },
                      { "text": "  أهلاً يا صديقي، الـ prompt جاهز.  " }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals("أهلاً يا صديقي، الـ prompt جاهز.", GeminiVoiceProtocol.extractTranscribedText(response))
        assertNull(GeminiVoiceProtocol.extractTranscribedText("{}"))
        assertNull(GeminiVoiceProtocol.extractTranscribedText("not json"))
    }

    @Test
    fun dualModeGestureSupportsShortTapToggleAndPressAndHoldPushToTalk() {
        val sm = VoiceGestureStateMachine()

        // 1. Short tap (< 400ms) -> starts on down, locks hands-free on up, stops on second tap
        assertEquals(VoiceGestureStateMachine.Action.START_RECORDING, sm.onMicDown(1000L))
        assertEquals(VoiceGestureStateMachine.State.RECORDING_PRESSING, sm.state)

        assertEquals(VoiceGestureStateMachine.Action.LOCK_RECORDING, sm.onMicUp(1200L))
        assertEquals(VoiceGestureStateMachine.State.RECORDING_LOCKED, sm.state)

        // Second tap after 3 seconds -> stops & transcribes
        assertEquals(VoiceGestureStateMachine.Action.STOP_AND_TRANSCRIBE, sm.onMicDown(4000L))
        assertEquals(VoiceGestureStateMachine.State.TRANSCRIBING, sm.state)
        // Matching up and extra taps while transcribing are ignored
        assertEquals(VoiceGestureStateMachine.Action.NONE, sm.onMicUp(4100L))
        assertEquals(VoiceGestureStateMachine.Action.NONE, sm.onMicDown(4500L))

        sm.onTranscriptionFinished()
        assertEquals(VoiceGestureStateMachine.State.IDLE, sm.state)

        // 2. Press & hold (>= 400ms) -> starts on down, stops & transcribes on release
        assertEquals(VoiceGestureStateMachine.Action.START_RECORDING, sm.onMicDown(5000L))
        assertEquals(VoiceGestureStateMachine.Action.STOP_AND_TRANSCRIBE, sm.onMicUp(5800L))
        assertEquals(VoiceGestureStateMachine.State.TRANSCRIBING, sm.state)

        // Cancel during transcribing returns to IDLE
        assertEquals(VoiceGestureStateMachine.Action.CANCEL, sm.onCancelClicked())
        assertEquals(VoiceGestureStateMachine.State.IDLE, sm.state)

        // 3. Stopping a recording shorter than 300ms discards it cleanly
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
