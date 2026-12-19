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
        val customDict = prefs.getString(
            Settings.PREF_VOICE_CUSTOM_DICTIONARY,
            Defaults.PREF_VOICE_CUSTOM_DICTIONARY
        )

        ioExecutor.execute {
            var transcribedText: String? = null
            var errorMessage: String? = null
            try {
                if (!CloudManager.isFeatureAllowed(context, CloudManager.CloudFeature.AI_VOICE_INPUT) || apiKey.isEmpty()) {
                    errorMessage = context.getString(R.string.voice_ai_cloud_disabled)
                } else {
                    val audioBytes = audioFile.readBytes()
                    if (audioBytes.isEmpty()) {
                        errorMessage = context.getString(R.string.voice_ai_too_short)
                    } else {
                        val audioBase64 = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
                        val requestJson = GeminiVoiceProtocol.buildGenerateContentRequestJson(
                            audioBase64 = audioBase64,
                            customDictionary = customDict,
                        )
                        val result = executeWithFallback(apiKey, requestJson, token)
                        transcribedText = result.first
                        errorMessage = result.second
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "AI voice transcription failed", e)
                errorMessage = context.getString(R.string.voice_ai_failed)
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
                } else if (!errorMessage.isNullOrEmpty()) {
                    listener.onError(errorMessage)
                }
            }
        }
    }

    private fun executeWithFallback(
        apiKey: String,
        requestJson: String,
        token: Int,
    ): Pair<String?, String?> {
        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        var lastError: String? = null

        for (model in GeminiVoiceProtocol.MODEL_FALLBACK_CHAIN) {
            if (isDestroyed || token != sessionToken) {
                return Pair(null, null)
            }
            val url = GeminiVoiceProtocol.endpointUrl(model.name)
            val request = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .post(requestJson.toRequestBody(jsonMediaType))
                .build()

            val perModelClient = CloudManager.client.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(model.timeoutSeconds, TimeUnit.SECONDS)
                .writeTimeout(model.timeoutSeconds, TimeUnit.SECONDS)
                .callTimeout(model.timeoutSeconds, TimeUnit.SECONDS)
                .build()

            val call = perModelClient.newCall(request)
            activeCall = call
            try {
                call.execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        val extracted = GeminiVoiceProtocol.extractTranscribedText(body)
                        if (!extracted.isNullOrEmpty()) {
                            return Pair(extracted, null)
                        }
                        Log.w(TAG, "Model ${model.name} returned empty transcription body")
                        lastError = context.getString(R.string.voice_ai_failed)
                    } else {
                        Log.w(TAG, "Model ${model.name} HTTP ${response.code}: ${body.take(200)}")
                        lastError = context.getString(R.string.voice_ai_failed)
                    }
                }
            } catch (e: Exception) {
                if (call.isCanceled() || token != sessionToken) {
                    return Pair(null, null)
                }
                Log.w(TAG, "Model ${model.name} request failed: ${e.message}")
                lastError = context.getString(R.string.voice_ai_failed)
            }
        }

        return Pair(null, lastError ?: context.getString(R.string.voice_ai_failed))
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
