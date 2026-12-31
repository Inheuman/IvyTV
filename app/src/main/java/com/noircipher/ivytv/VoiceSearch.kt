package com.noircipher.ivytv

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Listens through the system speech service, without opening any other screen or keyboard. */
class VoiceSearch(private val ctx: Context, private val onText: (String) -> Unit) {
    var listening by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set

    var askPermission: () -> Unit = {}
    private var recognizer: SpeechRecognizer? = null

    fun toggle() {
        when {
            listening -> stop()
            !SpeechRecognizer.isRecognitionAvailable(ctx) -> status = ctx.getString(R.string.voice_unavailable)
            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                askPermission()
            else -> start()
        }
    }

    fun permissionResult(granted: Boolean) {
        if (granted) start() else status = ctx.getString(R.string.voice_allow_microphone)
    }

    private fun start() {
        try {
            val speech = recognizer ?: SpeechRecognizer.createSpeechRecognizer(ctx).also { recognizer = it }
            speech.setRecognitionListener(listener)
            speech.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            )
            listening = true
            status = ctx.getString(R.string.search_listening)
        } catch (_: Exception) {
            listening = false
            status = ctx.getString(R.string.voice_could_not_start)
        }
    }

    private fun stop() {
        recognizer?.cancel()
        listening = false
        status = null
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
        listening = false
    }

    private fun deliver(results: Bundle?): Boolean {
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        if (text.isNullOrBlank()) return false
        onText(text)
        return true
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResults(partialResults: Bundle?) { deliver(partialResults) }

        override fun onResults(results: Bundle?) {
            listening = false
            status = if (deliver(results)) null else ctx.getString(R.string.voice_didnt_catch)
        }

        override fun onError(error: Int) {
            listening = false
            status = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> ctx.getString(R.string.voice_didnt_catch)
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> ctx.getString(R.string.voice_mic_not_allowed)
                else -> ctx.getString(R.string.voice_failed, error)
            }
        }

        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}

@Composable
fun rememberVoiceSearch(onText: (String) -> Unit): VoiceSearch {
    val ctx = LocalContext.current
    val latest by rememberUpdatedState(onText)
    val voice = remember { VoiceSearch(ctx) { latest(it) } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        voice.permissionResult(it)
    }
    voice.askPermission = { permission.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(voice) { onDispose { voice.release() } }
    return voice
}
