package com.voiceshop.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class ProductItem(
    val id: Long = System.nanoTime(),
    val name: String,
    val isBought: Boolean = false
)

enum class ListenMode {
    IDLE,               // Выключено
    WAITING_COMMAND,    // Режим "Голосовая команда" (ждём "Запиши")
    RECORDING           // Режим "Запись" (диктовка продуктов)
}

enum class AppLanguage(val code: String, val label: String) {
    UK("uk-UA", "UA"),
    RU("ru-RU", "RU"),
    EN("en-US", "EN")
}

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
    var selectedLang by remember {
        val savedCode = prefs.getString("lang_code", AppLanguage.UK.code)
        mutableStateOf(AppLanguage.entries.find { it.code == savedCode } ?: AppLanguage.UK)
    }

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

    fun startListeningLoop(mode: ListenMode, langCode: String) {
        if (mode == ListenMode.IDLE) {
            speechRecognizer.stopListening()
            handler.removeCallbacks(pauseRunnable)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langCode)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
        }
        try {
            speechRecognizer.startListening(intent)
        } catch (_: Exception) {
        }
    }

    
    DisposableEffect(Unit) {
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {
                handler.removeCallbacks(pauseRunnable)
            }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (listenMode != ListenMode.IDLE) {
                    if (listenMode == ListenMode.RECORDING && currentDraft.isNotBlank()) {
                        commitDraft(currentDraft)
                    }
                    handler.postDelayed({
                        if (listenMode != ListenMode.IDLE) {
                            startListeningLoop(listenMode, selectedLang.code)
                        }
                    }, 250)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull()?.trim() ?: return
                if (text.isEmpty()) return

                if (listenMode == ListenMode.WAITING_COMMAND) {
                    liveText = "Ожидание: $text"
                    val triggerRegex = Regex("\\b(запиши|запись|record)\\b", RegexOption.IGNORE_CASE)
                    if (triggerRegex.containsMatchIn(text)) {
                        val afterTrigger = text.replace(triggerRegex, "").trim()
                        listenMode = ListenMode.RECORDING
                        currentDraft = afterTrigger
                        liveText = afterTrigger
                        Toast.makeText(context, "Запись пошла!", Toast.LENGTH_SHORT).show()
                        if (afterTrigger.isNotEmpty()) {
                            handler.removeCallbacks(pauseRunnable)
                            handler.postDelayed(pauseRunnable, 3000L)
                        }
                    }
                } else if (listenMode == ListenMode.RECORDING) {
                    currentDraft = text
                    liveText = text

                    val delimiterMatch = Regex(
                        "\\b(следующий|далее|дальше|наступний|далі|next)\\b",
                        RegexOption.IGNORE_CASE
                    )
                    if (delimiterMatch.containsMatchIn(text)) {
                        handler.removeCallbacks(pauseRunnable)
                        commitDraft(text)
                        speechRecognizer.cancel()
                        startListeningLoop(ListenMode.RECORDING, selectedLang.code)
                        return
                    }

                    handler.removeCallbacks(pauseRunnable)
                    handler.postDelayed(pauseRunnable, 3000L)
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val finalStr = matches?.firstOrNull()?.trim() ?: ""

                if (listenMode == ListenMode.WAITING_COMMAND) {
                    val triggerRegex = Regex("\\b(запиши|запись|record)\\b", RegexOption.IGNORE_CASE)
                    if (triggerRegex.containsMatchIn(finalStr)) {
                        val afterTrigger = finalStr.replace(triggerRegex, "").trim()
                        listenMode = ListenMode.RECORDING
                        if (afterTrigger.isNotEmpty()) commitDraft(afterTrigger)
                        Toast.makeText(context, "Запись пошла!", Toast.LENGTH_SHORT).show()
                    }
                    liveText = ""
                } else if (listenMode == ListenMode.RECORDING) {
                    handler.removeCallbacks(pauseRunnable)
                    val toSave = if (finalStr.isNotEmpty()) finalStr else currentDraft
                    commitDraft(toSave)
                }

                if (listenMode != ListenMode.IDLE) {
                    startListeningLoop(listenMode, selectedLang.code)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

        speechRecognizer.setRecognitionListener(listener)
        onDispose {
            handler.removeCallbacksAndMessages(null)
            speechRecognizer.destroy()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Список продуктов", fontWeight = FontWeight.Bold) },
                actions = {
                    Row(modifier = Modifier.padding(end = 8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            val isSelected = lang == selectedLang
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedLang = lang
                                    prefs.edit().putString("lang_code", lang.code).apply()
                                    if (listenMode != ListenMode.IDLE) {
                                        speechRecognizer.cancel()
                                        startListeningLoop(listenMode, lang.code)
                                    }
                                },
                                label = { Text(lang.label, fontWeight = FontWeight.Bold) },
                                modifier = Modifier.padding(horizontal = 2.dp)
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
        ) {
            // Индикатор речи
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(
                        color = when (listenMode) {
                            ListenMode.RECORDING -> Color(0xFFFFEBEE)
                            ListenMode.WAITING_COMMAND -> Color(0xFFFFF8E1)
                            ListenMode.IDLE -> Color(0xFFF5F5F5)
                        },
                        shape = RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = when {
                        liveText.isNotEmpty() -> liveText
                        listenMode == ListenMode.WAITING_COMMAND -> "Скажите «Запиши» (или «Record»)..."
                        listenMode == ListenMode.RECORDING -> "Говорите продукт (пауза 3 сек или «далее»)..."
                        else -> "Нажмите «Запись» или «Голосовая команда»"
                    },
                    color = Color.DarkGray,
                    fontSize = 14.sp,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Заголовок таблицы
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFE0E0E0), RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                    .padding(vertical = 10.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("№", modifier = Modifier.width(34.dp), fontWeight = FontWeight.Bold)
                Text("Продукт", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text("Статус", modifier = Modifier.width(54.dp), fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.width(36.dp))
            }


                        // Список (таблица) продуктов
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .border(1.dp, Color.LightGray, RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
            ) {
                itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1. Номер позиции
                        Text(
                            text = "${index + 1}.",
                            modifier = Modifier.width(34.dp),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )

                        // 2. Название продукта (нажатие открывает редактирование)
                        Text(
                            text = item.name,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { editingIndex = index }
                                .padding(vertical = 4.dp, horizontal = 4.dp),
                            fontSize = 17.sp,
                            fontWeight = if (item.isBought) FontWeight.Bold else FontWeight.Normal,
                            color = if (item.isBought) Color(0xFF2E7D32) else Color.Black
                        )

                        // 3. Колонка статуса: жёлтый кружок <-> зелёная галочка
                        Box(
                            modifier = Modifier
                                .width(54.dp)
                                .clickable {
                                    items = items.mapIndexed { i, product ->
                                        if (i == index) product.copy(isBought = !product.isBought) else product
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (item.isBought) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Куплено",
                                    tint = Color(0xFF4CAF50),
                                    modifier = Modifier.size(30.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFFC107))
                                        .border(1.5.dp, Color(0xFFFFA000), CircleShape)
                                )
                            }
                        }

                        // 4. Кнопка удаления конкретного пункта
                        IconButton(
                            onClick = {
                                items = items.filterIndexed { i, _ -> i != index }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Удалить пункт",
                                tint = Color(0xFFD32F2F),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = Color(0xFFEEEEEE))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Кнопки управления: + Добавить | Сохранить | Очистить
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Добавить", fontSize = 13.sp)
                }

                Button(
                    onClick = {
                        val json = gson.toJson(items)
                        prefs.edit().putString("saved_list", json).apply()
                        Toast.makeText(context, "Список сохранён!", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2)),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Text("Сохранить", fontSize = 13.sp)
                }

                OutlinedButton(
                    onClick = { if (items.isNotEmpty()) showClearConfirm = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFD32F2F)),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Очистить", fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))


                        // Нижний ряд голосовых кнопок: "Голосовая команда" и "Запись"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (!hasMicPermission) {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            return@Button
                        }
                        if (listenMode == ListenMode.WAITING_COMMAND) {
                            listenMode = ListenMode.IDLE
                            liveText = ""
                            speechRecognizer.stopListening()
                        } else {
                            listenMode = ListenMode.WAITING_COMMAND
                            startListeningLoop(ListenMode.WAITING_COMMAND, selectedLang.code)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (listenMode == ListenMode.WAITING_COMMAND) Color(0xFFFF9800) else Color(0xFF455A64)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (listenMode == ListenMode.WAITING_COMMAND) "Жду «Запиши»" else "Голосовая команда",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = {
                        if (!hasMicPermission) {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            return@Button
                        }
                        if (listenMode == ListenMode.RECORDING) {
                            if (currentDraft.isNotBlank()) commitDraft(currentDraft)
                            listenMode = ListenMode.IDLE
                            liveText = ""
                            speechRecognizer.stopListening()
                        } else {
                            listenMode = ListenMode.RECORDING
                            startListeningLoop(ListenMode.RECORDING, selectedLang.code)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (listenMode == ListenMode.RECORDING) Color(0xFFD32F2F) else Color(0xFF2E7D32)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = if (listenMode == ListenMode.RECORDING) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (listenMode == ListenMode.RECORDING) "Стоп" else "Запись",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    // Диалог ручного добавления продукта
    if (showAddDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Добавить продукт") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("Например: Молоко 2л") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        items = items + ProductItem(name = newName.trim())
                    }
                    showAddDialog = false
                }) { Text("Добавить") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Отмена") }
            }
        )
    }

    // Диалог ручного редактирования
    editingIndex?.let { idx ->
        val currentItem = items.getOrNull(idx)
        if (currentItem != null) {
            var editedText by remember { mutableStateOf(currentItem.name) }
            AlertDialog(
                onDismissRequest = { editingIndex = null },
                title = { Text("Редактировать №${idx + 1}") },
                text = {
                    OutlinedTextField(
                        value = editedText,
                        onValueChange = { editedText = it },
                        singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (editedText.isNotBlank()) {
                            items = items.mapIndexed { i, p ->
                                if (i == idx) p.copy(name = editedText.trim()) else p
                            }
                        }
                        editingIndex = null
                    }) { Text("Сохранить") }
                },
                dismissButton = {
                    TextButton(onClick = { editingIndex = null }) { Text("Отмена") }
                }
            )
        }
    }

    // Диалог подтверждения очистки
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Очистить список?") },
            text = { Text("Все продукты из таблицы будут удалены.") },
            confirmButton = {
                TextButton(onClick = {
                    items = emptyList()
                    prefs.edit().remove("saved_list").apply()
                    showClearConfirm = false
                }) { Text("Очистить", color = Color.Red) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Отмена") }
            }
        )
    }
}


            
