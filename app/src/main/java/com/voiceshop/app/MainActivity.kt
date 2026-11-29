package com.voiceshop.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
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
import androidx.compose.material.icons.filled.*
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { VoiceShopScreen() } }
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
        } else emptyList()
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
        if (!granted) Toast.makeText(context, "Нужен доступ к микрофону", Toast.LENGTH_SHORT).show()
    }

    val voiceController = remember {
        VoiceController(
            context = context,
            onModeChange = { listenMode = it },
            onLiveTextChange = { liveText = it },
            onAddProducts = { names ->
                items = items + names.map { ProductItem(name = it) }
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose { voiceController.destroy() }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Список продуктов", fontWeight = FontWeight.Bold) },
                actions = {
                    Row(modifier = Modifier.padding(end = 8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = lang == selectedLang,
                                onClick = {
                                    selectedLang = lang
                                    prefs.edit().putString("lang_code", lang.code).apply()
                                    voiceController.updateLanguage(lang.code)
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
                        Text("${index + 1}.", modifier = Modifier.width(34.dp), fontSize = 16.sp)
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
                        Box(
                            modifier = Modifier
                                .width(54.dp)
                                .clickable {
                                    items = items.mapIndexed { i, p ->
                                        if (i == index) p.copy(isBought = !p.isBought) else p
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (item.isBought) {
                                Icon(Icons.Default.CheckCircle, "Куплено", tint = Color(0xFF4CAF50), modifier = Modifier.size(30.dp))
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
                        IconButton(
                            onClick = { items = items.filterIndexed { i, _ -> i != index } },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.Close, "Удалить", tint = Color(0xFFD32F2F), modifier = Modifier.size(20.dp))
                        }
                    }
                    HorizontalDivider(color = Color(0xFFEEEEEE))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { showAddDialog = true }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Добавить", fontSize = 13.sp)
                }
                Button(
                    onClick = {
                        prefs.edit().putString("saved_list", gson.toJson(items)).apply()
                        Toast.makeText(context, "Список сохранён!", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2)),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("Сохранить", fontSize = 13.sp) }
                OutlinedButton(
                    onClick = { if (items.isNotEmpty()) showClearConfirm = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFD32F2F)),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Icon(Icons.Default.Delete, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Очистить", fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (!hasMicPermission) { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO); return@Button }
                        val next = if (listenMode == ListenMode.WAITING_COMMAND) ListenMode.IDLE else ListenMode.WAITING_COMMAND
                        voiceController.setMode(next, selectedLang.code)
                    },
                    modifier = Modifier.weight(1f).height(54.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (listenMode == ListenMode.WAITING_COMMAND) Color(0xFFFF9800) else Color(0xFF455A64)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.RecordVoiceOver, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (listenMode == ListenMode.WAITING_COMMAND) "Жду «Запиши»" else "Голосовая команда", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = {
                        if (!hasMicPermission) { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO); return@Button }
                        val next = if (listenMode == ListenMode.RECORDING) ListenMode.IDLE else ListenMode.RECORDING
                        voiceController.setMode(next, selectedLang.code)
                    },
                    modifier = Modifier.weight(1f).height(54.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (listenMode == ListenMode.RECORDING) Color(0xFFD32F2F) else Color(0xFF2E7D32)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(if (listenMode == ListenMode.RECORDING) Icons.Default.Stop else Icons.Default.Mic, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (listenMode == ListenMode.RECORDING) "Стоп" else "Запись", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showAddDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Добавить продукт") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, placeholder = { Text("Например: Молоко 2л") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) items = items + ProductItem(name = newName.trim())
                    showAddDialog = false
                }) { Text("Добавить") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Отмена") } }
        )
    }

    editingIndex?.let { idx ->
        items.getOrNull(idx)?.let { currentItem ->
            var editedText by remember { mutableStateOf(currentItem.name) }
            AlertDialog(
                onDismissRequest = { editingIndex = null },
                title = { Text("Редактировать №${idx + 1}") },
                text = { OutlinedTextField(value = editedText, onValueChange = { editedText = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        if (editedText.isNotBlank()) {
                            items = items.mapIndexed { i, p -> if (i == idx) p.copy(name = editedText.trim()) else p }
                        }
                        editingIndex = null
                    }) { Text("Сохранить") }
                },
                dismissButton = { TextButton(onClick = { editingIndex = null }) { Text("Отмена") } }
            )
        }
    }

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
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("Отмена") } }
        )
    }
}
