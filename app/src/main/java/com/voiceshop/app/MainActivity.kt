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
                if (listenMode == ListenMode.RECORDING) {
                    if (currentDraft.isNotBlank()) {
                        commitDraft(currentDraft)
                    }
                    handler.postDelayed({
                        if (listenMode == ListenMode.RECORDING) {
                            startListeningLoop(ListenMode.RECORDING)
                        }
                    }, 250)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull()?.trim() ?: return
                if (text.isEmpty()) return

                if (listenMode == ListenMode.RECORDING) {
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
                        startListeningLoop(ListenMode.RECORDING)
                        return
                    }

                    handler.removeCallbacks(pauseRunnable)
                    handler.postDelayed(pauseRunnable, 3000L)
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val finalStr = matches?.firstOrNull()?.trim() ?: ""

                if (listenMode == ListenMode.RECORDING) {
                    handler.removeCallbacks(pauseRunnable)
                    val toSave = if (finalStr.isNotEmpty()) finalStr else currentDraft
                    commitDraft(toSave)
                    startListeningLoop(ListenMode.RECORDING)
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
                title = { Text("Список продуктов", fontWeight = FontWeight.Bold) }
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
                        color = if (listenMode == ListenMode.RECORDING) Color(0xFFFFEBEE) else Color(0xFFF5F5F5),
                        shape = RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = when {
                        liveText.isNotEmpty() -> liveText
                        listenMode == ListenMode.RECORDING -> "Говорите продукт (пауза 3 сек или «далее»)..."
                        else -> "Нажмите «Запись» чтобы надиктовать список"
                    },
                    color = Color.DarkGray,
                    fontSize = 14.sp,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            val listState = rememberLazyListState()
            val coroutineScope = rememberCoroutineScope()
            val showScrollbar by remember {
                derivedStateOf { listState.canScrollForward || listState.canScrollBackward }
            }

            // Заголовок таблицы с колонкой №
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFE0E0E0), RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                    .padding(vertical = 10.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "№",
                    modifier = Modifier.width(30.dp),
                    fontWeight = FontWeight.Bold,
                    color = Color.DarkGray
                )
                Text(
                    text = "Продукт",
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier.width(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Статус",
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.width(if (showScrollbar) 62.dp else 36.dp))
            }
            // Список (таблица) продуктов + ползунок со стрелочками
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .border(1.dp, Color.LightGray, RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                        val status = item.currentStatus
                        val isUkrainian = Locale.getDefault().language.equals("uk", ignoreCase = true)
                        val outOfStockLabel = if (isUkrainian) "Нема" else "Нету"

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 0. Номер пункта
                            Text(
                                text = "${index + 1}.",
                                modifier = Modifier.width(30.dp),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.Gray
                            )

                            // 1. Название продукта
                            Text(
                                text = item.name,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { editingIndex = index }
                                    .padding(vertical = 4.dp, horizontal = 4.dp),
                                fontSize = 17.sp,
                                fontWeight = if (status != 0) FontWeight.Bold else FontWeight.Normal,
                                color = when (status) {
                                    1 -> Color(0xFF2E7D32) // Зелёный (куплено)
                                    2 -> Color(0xFF1565C0) // Синий (нету/нема)
                                    else -> Color.Black    // Чёрный (нужно купить)
                                }
                            )

                            // 2. Колонка статуса: жёлтый кружок -> зелёная галочка -> синее "Нема"/"Нету"
                            Box(
                                modifier = Modifier
                                    .width(64.dp)
                                    .clickable {
                                        val nextStatus = (status + 1) % 3
                                        items = items.mapIndexed { i, product ->
                                            if (i == index) {
                                                product.copy(
                                                    status = nextStatus,
                                                    isBought = (nextStatus == 1)
                                                )
                                            } else {
                                                product
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                when (status) {
                                    1 -> {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Куплено",
                                            tint = Color(0xFF4CAF50),
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                    2 -> {
                                        Text(
                                            text = outOfStockLabel,
                                            color = Color(0xFF1976D2),
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    else -> {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFFFC107))
                                                .border(1.5.dp, Color(0xFFFFA000), CircleShape)
                                        )
                                    }
                                }
                            }

                            // 3. Кнопка удаления конкретного пункта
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
                // Боковая панель прокрутки (показывается, только если список не влазит в экран)
                if (showScrollbar) {
                    Column(
                        modifier = Modifier
                            .width(26.dp)
                            .fillMaxHeight()
                            .background(Color(0xFFF5F5F5)),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Стрелочка вверх
                        IconButton(
                            onClick = {
                                coroutineScope.launch {
                                    val target = (listState.firstVisibleItemIndex - 2).coerceAtLeast(0)
                                    listState.animateScrollToItem(target)
                                }
                            },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = "Вверх",
                                tint = Color.DarkGray,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Трек с перетаскиваемым ползунком
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                .background(Color(0xFFE0E0E0), RoundedCornerShape(4.dp))
                                .pointerInput(items.size) {
                                    detectDragGestures { change, _ ->
                                        change.consume()
                                        if (items.isNotEmpty() && size.height > 0) {
                                            val fraction = (change.position.y / size.height).coerceIn(0f, 1f)
                                            val targetIndex = (fraction * (items.size - 1)).toInt()
                                            coroutineScope.launch {
                                                listState.scrollToItem(targetIndex)
                                            }
                                        }
                                    }
                                }
                        ) {
                            val totalItems = items.size.coerceAtLeast(1)
                            val visibleCount = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
                            val thumbFraction = (visibleCount.toFloat() / totalItems).coerceIn(0.15f, 1f)
                            val thumbHeight = maxHeight * thumbFraction
                            val maxScrollIndex = (totalItems - visibleCount).coerceAtLeast(1)
                            val scrollProgress = (listState.firstVisibleItemIndex.toFloat() / maxScrollIndex).coerceIn(0f, 1f)
                            val offsetY = (maxHeight - thumbHeight) * scrollProgress

                            Box(
                                modifier = Modifier
                                    .offset(y = offsetY)
                                    .fillMaxWidth()
                                    .height(thumbHeight)
                                    .background(Color(0xFF9E9E9E), RoundedCornerShape(4.dp))
                            )
                        }

                        // Стрелочка вниз
                        IconButton(
                            onClick = {
                                coroutineScope.launch {
                                    val target = (listState.firstVisibleItemIndex + 2).coerceAtMost((items.size - 1).coerceAtLeast(0))
                                    listState.animateScrollToItem(target)
                                }
                            },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "Вниз",
                                tint = Color.DarkGray,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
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
                        // Автоматически прекращаем запись и фиксируем последний черновик
                        if (listenMode == ListenMode.RECORDING) {
                            stopRecording()
                        }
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

            // Нижняя кнопка "Запись" во всю ширину
            Button(
                onClick = {
                    if (!hasMicPermission) {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        return@Button
                    }
                    if (listenMode == ListenMode.RECORDING) {
                        stopRecording()
                    } else {
                        listenMode = ListenMode.RECORDING
                        startListeningLoop(ListenMode.RECORDING)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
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
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (listenMode == ListenMode.RECORDING) "Стоп" else "Запись",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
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
