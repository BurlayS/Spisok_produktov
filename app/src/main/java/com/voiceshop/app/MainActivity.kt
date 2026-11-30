package com.voiceshop.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Locale
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                VoiceShopScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceShopScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("voiceshop_prefs", Context.MODE_PRIVATE) }
    val gson = remember { Gson() }

    val initialList = remember {
        val json = prefs.getString("saved_list", null)
        if (json != null) {
            val type = object : TypeToken<List<ProductItem>>() {}.type
            gson.fromJson<List<ProductItem>>(json, type)
        } else {
            emptyList()
        }
    }

    var items by remember { mutableStateOf(initialList) }
    var listenMode by remember { mutableStateOf(ListenMode.IDLE) }
    var liveText by remember { mutableStateOf("") }

    var showAddDialog by remember { mutableStateOf(false) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (!granted) {
            Toast.makeText(context, "Нужен доступ к микрофону", Toast.LENGTH_SHORT).show()
        }
    }

    val handler = remember { Handler(Looper.getMainLooper()) }
    var currentDraft by remember { mutableStateOf("") }

    fun commitDraft(text: String) {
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
            val newProducts = parts.map { ProductItem(name = it) }
            items = items + newProducts
        }
        currentDraft = ""
        liveText = ""
    }

    val pauseRunnable = remember {
        Runnable {
            if (listenMode == ListenMode.RECORDING && currentDraft.isNotBlank()) {
                commitDraft(currentDraft)
            }
        }
    }

    val speechRecognizer = remember { SpeechRecognizer.createSpeechRecognizer(context) }

    fun stopRecording() {
        if (currentDraft.isNotBlank()) {
            commitDraft(currentDraft)
        }
        listenMode = ListenMode.IDLE
        liveText = ""
        handler.removeCallbacks(pauseRunnable)
        try {
            speechRecognizer.stopListening()
        } catch (_: Exception) {
        }
    }

    fun startListeningLoop(mode: ListenMode) {
        if (mode == ListenMode.IDLE) {
            speechRecognizer.stopListening()
            handler.removeCallbacks(pauseRunnable)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                    arrayListOf("uk-UA", "ru-RU", "en-US")
                )
            } else {
                putExtra(
                    "android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES",
                    arrayOf("uk-UA", "ru-RU", "en-US")
                )
            }
        }
        try {
            speechRecognizer.startListening(intent)
        } catch (_: Exception) {
        }
    }
