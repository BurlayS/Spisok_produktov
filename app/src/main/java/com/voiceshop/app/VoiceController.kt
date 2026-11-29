package com.voiceshop.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

class VoiceController(
    context: Context,
    private val onLiveTextChange: (String) -> Unit,
    private val onAddProducts: (List<String>) -> Unit
) {
    private val speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
    private val handler = Handler(Looper.getMainLooper())
    private var isRecording = false
    private var currentDraft = ""

    private val pauseRunnable = Runnable {
        if (isRecording && currentDraft.isNotBlank()) {
            commitDraft(currentDraft)
        }
    }

    init {
        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {
                handler.removeCallbacks(pauseRunnable)
            }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (isRecording) {
                    if (currentDraft.isNotBlank()) commitDraft(currentDraft)
                    handler.postDelayed({ if (isRecording) listen() }, 250)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim() ?: return
                if (text.isEmpty() || !isRecording) return

                currentDraft = text
                onLiveTextChange(text)

                val delimiterMatch = Regex(
                    "\\b(следующий|далее|дальше|наступний|далі|next)\\b",
                    RegexOption.IGNORE_CASE
                )
                if (delimiterMatch.containsMatchIn(text)) {
                    handler.removeCallbacks(pauseRunnable)
                    commitDraft(text)
                    speechRecognizer.cancel()
                    listen()
                    return
                }

                handler.removeCallbacks(pauseRunnable)
                handler.postDelayed(pauseRunnable, 3000L)
            }

            override fun onResults(results: Bundle?) {
                val finalStr = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim() ?: ""

                if (isRecording) {
                    handler.removeCallbacks(pauseRunnable)
                    val toSave = finalStr.ifEmpty { currentDraft }
                    commitDraft(toSave)
                    listen()
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun commitDraft(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return

        val delimitersRegex = Regex(
            "\\b(следующий|далее|дальше|наступний|далі|next)\\b",
            RegexOption.IGNORE_CASE
        )
        val parts = cleaned.split(delimitersRegex)
            .map { it.trim().replaceFirstChar { c -> c.uppercase() } }
            .filter { it.isNotEmpty() }

        if (parts.isNotEmpty()) {
            onAddProducts(parts)
        }
        currentDraft = ""
        onLiveTextChange("")
    }

    fun start() {
        isRecording = true
        listen()
    }

    fun stop() {
        if (currentDraft.isNotBlank()) commitDraft(currentDraft)
        isRecording = false
        currentDraft = ""
        onLiveTextChange("")
        handler.removeCallbacks(pauseRunnable)
        speechRecognizer.stopListening()
    }

    private fun listen() {
        if (!isRecording) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
        }
        try {
            speechRecognizer.startListening(intent)
        } catch (_: Exception) {
        }
    }

    fun destroy() {
        isRecording = false
        handler.removeCallbacksAndMessages(null)
        speechRecognizer.destroy()
    }
}
