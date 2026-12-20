// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import androidx.core.content.ContextCompat
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.cloud.CloudManager
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.Log
import com.macboard.keyboard.latin.utils.prefs
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Built-in AI Voice Input manager (Wispr Flow-style dictation via Gemini API).
 * Records speech-optimized AAC/MPEG-4 audio to app-private cache, uploads to Gemini
 * using the verified model fallback chain, commits cleaned text, and always deletes temp files.
 */
class AiVoiceInputManager(
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onStateChanged(state: VoiceGestureStateMachine.State, elapsedText: String, audioLevel: Float)
        fun onTranscriptionResult(text: String)
        fun onPermissionRequired()
        fun onError(message: String)
        fun onAllModelsFailed(emptyModelList: Boolean)
    }

    companion object {
        private const val TAG = "AiVoiceInputManager"
        private const val TEMP_AUDIO_FILENAME = "ai_voice_input.m4a"
        private const val POLL_INTERVAL_MS = 100L
        private const val SAMPLE_RATE_HZ = 16_000
        private const val BIT_RATE_BPS = 32_000
        private const val CONNECT_TIMEOUT_SECONDS = 10L
        private const val PERMISSION_RETURN_DELAY_MS = 350L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val stateMachine = VoiceGestureStateMachine()

    private var mediaRecorder: MediaRecorder? = null
    private var activeAudioFile: File? = null
    private var smoothedLevel = 0f
    private var sessionToken = 0
    private var isDestroyed = false
    private var isWaitingForPermission = false

    @Volatile
    private var activeCall: Call? = null

    val isPermissionRequestPending: Boolean
        get() = isWaitingForPermission

    val isActive: Boolean
        get() = stateMachine.state != VoiceGestureStateMachine.State.IDLE

    private val pollRunnable = object : Runnable {
        override fun run() {
            val state = stateMachine.state
            if (isDestroyed || (state != VoiceGestureStateMachine.State.RECORDING_PRESSING &&
                    state != VoiceGestureStateMachine.State.RECORDING_LOCKED)
            ) {
                return
            }
            val elapsedMs = (SystemClock.elapsedRealtime() - stateMachine.recordingStartMs).coerceAtLeast(0L)
            if (elapsedMs >= GeminiVoiceProtocol.MAX_RECORDING_DURATION_MS) {
                if (stateMachine.onMaxDurationReached() == VoiceGestureStateMachine.Action.STOP_AND_TRANSCRIBE) {
                    stopRecordingAndTranscribe()
                }
                return
            }
            val amp = try {
                mediaRecorder?.maxAmplitude ?: 0
            } catch (_: Exception) {
                0
            }
            val targetLevel = GeminiVoiceProtocol.normalizeAmplitude(amp)
            smoothedLevel = smoothedLevel * 0.65f + targetLevel * 0.35f
            listener.onStateChanged(
                state,
                GeminiVoiceProtocol.formatElapsedTimer(elapsedMs),
                smoothedLevel,
            )
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun onMicDown() = onMainThread {
        if (isDestroyed) return@onMainThread
        if (stateMachine.state == VoiceGestureStateMachine.State.IDLE && !checkPreflightOrReport()) {
            return@onMainThread
        }
        val action = stateMachine.onMicDown(SystemClock.elapsedRealtime())
        handleAction(action)
    }

    fun onMicUp() = onMainThread {
        if (isDestroyed) return@onMainThread
        val action = stateMachine.onMicUp(SystemClock.elapsedRealtime())
        handleAction(action)
    }

    fun onToggleClick() = onMainThread {
        if (isDestroyed) return@onMainThread
        if (stateMachine.state == VoiceGestureStateMachine.State.IDLE && !checkPreflightOrReport()) {
            return@onMainThread
        }
        val action = stateMachine.onToggleClick(SystemClock.elapsedRealtime())
        handleAction(action)
    }

    fun onSendClicked() = onMainThread {
        if (isDestroyed) return@onMainThread
        val action = stateMachine.onSendClicked(SystemClock.elapsedRealtime())
        handleAction(action)
    }

    fun onCancelClicked() = onMainThread {
        if (isDestroyed) return@onMainThread
        val action = stateMachine.onCancelClicked()
        handleAction(action)
    }

    fun onPermissionResult(granted: Boolean) = onMainThread {
        if (!isWaitingForPermission || isDestroyed) return@onMainThread
        if (granted) {
            mainHandler.postDelayed({
                isWaitingForPermission = false
                if (!isDestroyed && stateMachine.state == VoiceGestureStateMachine.State.IDLE) {
                    val action = stateMachine.onToggleClick(SystemClock.elapsedRealtime())
                    handleAction(action)
                }
            }, PERMISSION_RETURN_DELAY_MS)
        } else {
            isWaitingForPermission = false
            listener.onError(context.getString(R.string.voice_input_permission_required))
        }
    }

    fun stopAndDiscard() = onMainThread {
        if (stateMachine.state == VoiceGestureStateMachine.State.IDLE &&
            mediaRecorder == null &&
            activeCall == null &&
            !isWaitingForPermission
        ) {
            return@onMainThread
        }
        sessionToken++
        isWaitingForPermission = false
        mainHandler.removeCallbacks(pollRunnable)
        cancelInFlightCall()
        releaseRecorder(deleteFile = true)
        stateMachine.reset()
        smoothedLevel = 0f
        listener.onStateChanged(VoiceGestureStateMachine.State.IDLE, "", 0f)
    }

    fun destroy() {
        isDestroyed = true
        stopAndDiscard()
        ioExecutor.shutdownNow()
    }

    private fun checkPreflightOrReport(): Boolean {
        val prefs = context.prefs()
        val cloudAllowed = CloudManager.isFeatureAllowed(context, CloudManager.CloudFeature.AI_VOICE_INPUT)
        val apiKey = prefs.getString(CloudManager.PREF_GEMINI_API_KEY, "").orEmpty().trim()
        if (!cloudAllowed || apiKey.isEmpty()) {
            listener.onError(context.getString(R.string.voice_ai_cloud_disabled))
            return false
        }
        val hasAudioPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudioPermission) {
            isWaitingForPermission = true
            listener.onError(context.getString(R.string.voice_input_permission_required))
            listener.onPermissionRequired()
            return false
        }
        return true
    }

    private fun handleAction(action: VoiceGestureStateMachine.Action) {
        when (action) {
            VoiceGestureStateMachine.Action.NONE -> Unit
            VoiceGestureStateMachine.Action.START_RECORDING -> startRecording()
            VoiceGestureStateMachine.Action.LOCK_RECORDING -> {
                val elapsedMs = (SystemClock.elapsedRealtime() - stateMachine.recordingStartMs).coerceAtLeast(0L)
                listener.onStateChanged(
                    VoiceGestureStateMachine.State.RECORDING_LOCKED,
                    GeminiVoiceProtocol.formatElapsedTimer(elapsedMs),
                    smoothedLevel,
                )
            }
            VoiceGestureStateMachine.Action.STOP_AND_TRANSCRIBE -> stopRecordingAndTranscribe()
            VoiceGestureStateMachine.Action.DISCARD_TOO_SHORT -> {
                sessionToken++
                mainHandler.removeCallbacks(pollRunnable)
                releaseRecorder(deleteFile = true)
                smoothedLevel = 0f
                listener.onStateChanged(VoiceGestureStateMachine.State.IDLE, "", 0f)
                listener.onError(context.getString(R.string.voice_ai_too_short))
            }
            VoiceGestureStateMachine.Action.CANCEL -> {
                sessionToken++
                mainHandler.removeCallbacks(pollRunnable)
                cancelInFlightCall()
                releaseRecorder(deleteFile = true)
                smoothedLevel = 0f
                listener.onStateChanged(VoiceGestureStateMachine.State.IDLE, "", 0f)
            }
        }
    }

    private fun startRecording() {
        sessionToken++
        mainHandler.removeCallbacks(pollRunnable)
        releaseRecorder(deleteFile = true)
        smoothedLevel = 0f

        val outputFile = File(context.cacheDir, TEMP_AUDIO_FILENAME)
        if (outputFile.exists()) {
            outputFile.delete()
        }
        activeAudioFile = outputFile

        val started = tryStartRecorderWithSource(outputFile, MediaRecorder.AudioSource.VOICE_RECOGNITION) ||
            tryStartRecorderWithSource(outputFile, MediaRecorder.AudioSource.MIC)
        if (!started) {
            releaseRecorder(deleteFile = true)
            stateMachine.onRecordingStartFailed()
            listener.onStateChanged(VoiceGestureStateMachine.State.IDLE, "", 0f)
            listener.onError(context.getString(R.string.voice_input_error))
            return
        }

        listener.onStateChanged(stateMachine.state, GeminiVoiceProtocol.formatElapsedTimer(0L), 0f)
        mainHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
    }

    @Suppress("DEPRECATION")
    private fun tryStartRecorderWithSource(outputFile: File, audioSource: Int): Boolean {
        val recorder = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                MediaRecorder()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed creating MediaRecorder", e)
            return false
        }
        return try {
            recorder.setAudioSource(audioSource)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioChannels(1)
            recorder.setAudioSamplingRate(SAMPLE_RATE_HZ)
            recorder.setAudioEncodingBitRate(BIT_RATE_BPS)
            recorder.setOutputFile(outputFile.absolutePath)
            recorder.prepare()
            recorder.start()
            mediaRecorder = recorder
            true
        } catch (e: Exception) {
            Log.w(TAG, "MediaRecorder failed for source=$audioSource: ${e.message}")
            try {
                recorder.reset()
            } catch (_: Exception) {
            }
            try {
                recorder.release()
            } catch (_: Exception) {
            }
            false
        }
    }

    private fun stopRecordingAndTranscribe() {
        val token = ++sessionToken
        mainHandler.removeCallbacks(pollRunnable)
        smoothedLevel = 0f

        val audioFile = activeAudioFile
        val stoppedCleanly = stopRecorderSafely()
        if (!stoppedCleanly || audioFile == null || !audioFile.exists() || audioFile.length() == 0L) {
            deleteFileSafely(audioFile)
            activeAudioFile = null
            stateMachine.onTranscriptionFinished()
            listener.onStateChanged(VoiceGestureStateMachine.State.IDLE, "", 0f)
            listener.onError(context.getString(R.string.voice_ai_too_short))
            return
        }

        listener.onStateChanged(VoiceGestureStateMachine.State.TRANSCRIBING, "", 0f)

        val prefs = context.prefs()
        val apiKey = prefs.getString(CloudManager.PREF_GEMINI_API_KEY, "").orEmpty().trim()
        val models = GeminiVoiceProtocol.parseModelList(
            prefs.getString(Settings.PREF_VOICE_AI_MODELS, null)
        )
        val baseConfig = GeminiVoiceProtocol.GeminiVoiceConfig(
            model = models.firstOrNull() ?: GeminiVoiceProtocol.DEFAULT_MODEL,
            thinkingLevel = prefs.getString(Settings.PREF_VOICE_AI_THINKING_LEVEL, Defaults.PREF_VOICE_AI_THINKING_LEVEL)
                .orEmpty().ifEmpty { Defaults.PREF_VOICE_AI_THINKING_LEVEL },
            thinkingBudget = prefs.getInt(Settings.PREF_VOICE_AI_THINKING_BUDGET, Defaults.PREF_VOICE_AI_THINKING_BUDGET),
            prompt = prefs.getString(Settings.PREF_VOICE_AI_PROMPT, Defaults.PREF_VOICE_AI_PROMPT)
                .orEmpty().ifEmpty { Defaults.PREF_VOICE_AI_PROMPT },
            temperature = GeminiVoiceProtocol.parseOptionalTemperature(
                prefs.getString(Settings.PREF_VOICE_AI_TEMPERATURE, Defaults.PREF_VOICE_AI_TEMPERATURE)
            ),
            maxOutputTokens = prefs.getInt(Settings.PREF_VOICE_AI_MAX_OUTPUT_TOKENS, Defaults.PREF_VOICE_AI_MAX_OUTPUT_TOKENS),
            timeoutSeconds = prefs.getInt(Settings.PREF_VOICE_AI_TIMEOUT_SECONDS, Defaults.PREF_VOICE_AI_TIMEOUT_SECONDS)
                .coerceIn(5, 120),
        )

        ioExecutor.execute {
            var transcribedText: String? = null
            var errorMessage: String? = null
            var allModelsFailed = false
            var emptyModelList = false
            try {
                if (!CloudManager.isFeatureAllowed(context, CloudManager.CloudFeature.AI_VOICE_INPUT) || apiKey.isEmpty()) {
                    errorMessage = context.getString(R.string.voice_ai_cloud_disabled)
                } else {
                    val audioBytes = audioFile.readBytes()
                    if (audioBytes.isEmpty()) {
                        errorMessage = context.getString(R.string.voice_ai_too_short)
                    } else {
                        val audioBase64 = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
                        val waterfall = GeminiVoiceProtocol.executeWaterfall(
                            models = models,
                            isCancelled = { isDestroyed || token != sessionToken },
                        ) { modelId ->
                            val modelConfig = baseConfig.copy(model = modelId)
                            val requestJson = GeminiVoiceProtocol.buildGenerateContentRequestJson(
                                audioBase64 = audioBase64,
                                config = modelConfig,
                            )
                            executeModelRequest(apiKey, modelConfig, requestJson, token).first
                        }
                        if (!waterfall.cancelled) {
                            if (!waterfall.text.isNullOrEmpty()) {
                                transcribedText = waterfall.text
                            } else {
                                allModelsFailed = true
                                emptyModelList = waterfall.emptyModelList
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "AI voice transcription failed", e)
                allModelsFailed = true
            } finally {
                deleteFileSafely(audioFile)
                activeCall = null
            }

            mainHandler.post {
                if (isDestroyed || token != sessionToken) return@post
                activeAudioFile = null
                stateMachine.onTranscriptionFinished()
                listener.onStateChanged(VoiceGestureStateMachine.State.IDLE, "", 0f)
                if (!transcribedText.isNullOrEmpty()) {
                    listener.onTranscriptionResult(transcribedText)
                } else if (allModelsFailed) {
                    listener.onAllModelsFailed(emptyModelList)
                } else if (!errorMessage.isNullOrEmpty()) {
                    listener.onError(errorMessage)
                }
            }
        }
    }

    private fun executeModelRequest(
        apiKey: String,
        config: GeminiVoiceProtocol.GeminiVoiceConfig,
        requestJson: String,
        token: Int,
    ): Pair<String?, String?> {
        if (isDestroyed || token != sessionToken) {
            return Pair(null, null)
        }
        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        val url = GeminiVoiceProtocol.endpointUrl(config.model)
        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("x-goog-api-key", apiKey)
            .post(requestJson.toRequestBody(jsonMediaType))
            .build()

        val timeoutSec = config.timeoutSeconds.toLong()
        val client = CloudManager.client.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS.coerceAtMost(timeoutSec), TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .writeTimeout(timeoutSec, TimeUnit.SECONDS)
            .callTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()

        val call = client.newCall(request)
        activeCall = call
        return try {
            call.execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val extracted = GeminiVoiceProtocol.extractTranscribedText(body)
                    if (!extracted.isNullOrEmpty()) {
                        Pair(extracted, null)
                    } else {
                        Log.w(TAG, "Model ${config.model} returned empty transcription body")
                        Pair(null, context.getString(R.string.voice_ai_failed))
                    }
                } else {
                    val conciseError = GeminiVoiceProtocol.extractApiErrorMessage(response.code, body)
                    Log.w(TAG, "Model ${config.model} failed: $conciseError")
                    Pair(null, conciseError)
                }
            }
        } catch (e: Exception) {
            if (call.isCanceled() || token != sessionToken) {
                Pair(null, null)
            } else {
                Log.w(TAG, "Model ${config.model} request error: ${e.message}")
                val msg = e.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.voice_ai_failed)
                Pair(null, msg)
            }
        }
    }

    private fun stopRecorderSafely(): Boolean {
        val recorder = mediaRecorder ?: return false
        mediaRecorder = null
        var stopped = false
        try {
            recorder.stop()
            stopped = true
        } catch (e: RuntimeException) {
            Log.w(TAG, "MediaRecorder.stop failed (likely too short): ${e.message}")
        } finally {
            try {
                recorder.reset()
            } catch (_: Exception) {
            }
            try {
                recorder.release()
            } catch (_: Exception) {
            }
        }
        return stopped
    }

    private fun releaseRecorder(deleteFile: Boolean) {
        val recorder = mediaRecorder
        mediaRecorder = null
        if (recorder != null) {
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            try {
                recorder.reset()
            } catch (_: Exception) {
            }
            try {
                recorder.release()
            } catch (_: Exception) {
            }
        }
        if (deleteFile) {
            deleteFileSafely(activeAudioFile)
            activeAudioFile = null
        }
    }

    private fun cancelInFlightCall() {
        val call = activeCall
        activeCall = null
        call?.cancel()
    }

    private fun deleteFileSafely(file: File?) {
        if (file != null && file.exists()) {
            try {
                file.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun onMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
