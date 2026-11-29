package com.voiceshop.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast

class VoiceController(
    private val context: Context,
    private val onModeChange: (ListenMode) -> Unit,
    private val onLiveTextChange: (String) -> Unit,
    private val onAddProducts: (List<String>) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)

    private var currentMode = ListenMode.IDLE
    private var currentLang = AppLanguage.UK.code
    private var currentDraft = ""

    private val delimitersRegex = Regex(
        "\\b(следующий|далее|дальше|наступний|далі|next)\\b",
        RegexOption.IGNORE_CASE
    )
    private val triggerRegex = Regex("\\b(запиши|запись|record)\\b", RegexOption.IGNORE_CASE)

    private val pauseRunnable = Runnable {
        if (currentMode == ListenMode.RECORDING && currentDraft.isNotBlank()) {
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
                if (currentMode != ListenMode.IDLE) {
                    if (currentMode == ListenMode.RECORDING && currentDraft.isNotBlank()) {
                        commitDraft(currentDraft)
                    }
                    handler.postDelayed({
                        if (currentMode != ListenMode.IDLE) startLoop()
                    }, 250)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim() ?: return
                if (text.isEmpty()) return

                if (currentMode == ListenMode.WAITING_COMMAND) {
                    onLiveTextChange("Ожидание: $text")
                    if (triggerRegex.containsMatchIn(text)) {
                        val after = text.replace(triggerRegex, "").trim()
                        switchMode(ListenMode.RECORDING)
                        currentDraft = after
                        onLiveTextChange(after)
                        Toast.makeText(context, "Запись пошла!", Toast.LENGTH_SHORT).show()
                        if (after.isNotEmpty()) {
                            handler.removeCallbacks(pauseRunnable)
                            handler.postDelayed(pauseRunnable, 3000L)
                        }
                    }
                } else if (currentMode == ListenMode.RECORDING) {
                    currentDraft = text
                    onLiveTextChange(text)

                    if (delimitersRegex.containsMatchIn(text)) {
                        handler.removeCallbacks(pauseRunnable)
                        commitDraft(text)
                        speechRecognizer.cancel()
                        startLoop()
                        return
                    }
                    handler.removeCallbacks(pauseRunnable)
                    handler.postDelayed(pauseRunnable, 3000L)
                }
            }

            override fun onResults(results: Bundle?) {
                val finalStr = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim() ?: ""

                if (currentMode == ListenMode.WAITING_COMMAND) {
                    if (triggerRegex.containsMatchIn(finalStr)) {
                        val after = finalStr.replace(triggerRegex, "").trim()
                        switchMode(ListenMode.RECORDING)
                        if (after.isNotEmpty()) commitDraft(after)
                        Toast.makeText(context, "Запись пошла!", Toast.LENGTH_SHORT).show()
                    }
                    onLiveTextChange("")
                } else if (currentMode == ListenMode.RECORDING) {
                    handler.removeCallbacks(pauseRunnable)
                    val toSave = finalStr.ifEmpty { currentDraft }
                    commitDraft(toSave)
                }

                if (currentMode != ListenMode.IDLE) startLoop()
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun switchMode(newMode: ListenMode) {
        currentMode = newMode
        onModeChange(newMode)
    }

    private fun commitDraft(text: String) {
        val parts = text.trim().split(delimitersRegex)
            .map { it.trim().replaceFirstChar { c -> c.uppercase() } }
            .filter { it.isNotEmpty() }

        if (parts.isNotEmpty()) onAddProducts(parts)
        currentDraft = ""
        onLiveTextChange("")
    }

    fun setMode(mode: ListenMode, langCode: String) {
        currentLang = langCode
        if (mode == ListenMode.IDLE) {
            if (currentMode == ListenMode.RECORDING && currentDraft.isNotBlank()) {
                commitDraft(currentDraft)
            }
            switchMode(ListenMode.IDLE)
            onLiveTextChange("")
            handler.removeCallbacks(pauseRunnable)
            speechRecognizer.stopListening()
        } else {
            switchMode(mode)
            startLoop()
        }
    }

    fun updateLanguage(langCode: String) {
        currentLang = langCode
        if (currentMode != ListenMode.IDLE) {
            speechRecognizer.cancel()
            startLoop()
        }
    }

    private fun startLoop() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLang)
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
        handler.removeCallbacksAndMessages(null)
        speechRecognizer.destroy()
    }
}
