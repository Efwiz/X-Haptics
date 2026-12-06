package com.efwiz.xhaptics

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.VibrationEffect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import android.view.HapticFeedbackConstants
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import android.provider.OpenableColumns

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XHapticsApp() }
    }
}

private fun displayName(context: android.content.Context, uri: android.net.Uri): String {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else null
        } ?: uri.lastPathSegment ?: "Аудиофайл"
    } catch (_: Exception) {
        uri.lastPathSegment ?: "Аудиофайл"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XHapticsApp() {
    val context = LocalContext.current
    val view = LocalView.current
    val view = LocalView.current
    val engine = remember { HapticsEngine(context) }
    val audio = remember { AudioHapticsController(context) }
    var tab by remember { mutableIntStateOf(0) }
    var strength by remember { mutableFloatStateOf(.75f) }
    var volume by remember { mutableFloatStateOf(.65f) }
    var status by remember { mutableStateOf("Готово") }
    var phrase by remember { mutableStateOf("Привет! Это X-Haptics.") }
    var selectedAudio by remember { mutableStateOf<String?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status = if (granted) "RECORD_AUDIO разрешено" else "RECORD_AUDIO не разрешено"
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Some document providers grant only temporary read access.
            }
            selectedAudio = displayName(context, uri)
            audio.play(uri, volume) { status = it }
        }
    }

    DisposableEffect(Unit) {
        onDispose { audio.stop(); engine.cancel(); handler.removeCallbacksAndMessages(null) }
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(
            topBar = { TopAppBar(title = { Text("X-Haptics") }) },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = {}, label = { Text("Пэды") })
                    NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = {}, label = { Text("Аудио") })
                    NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = {}, label = { Text("Текст") })
                }
            }
        ) { padding ->
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (tab) {
                    0 -> {
                        Text("HAPTIC PADS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text("Проверка реальных возможностей вибромотора. Неподдерживаемые эффекты не заменяются обычным жужжанием.")

                        val primitives = listOf("THUD", "CLICK", "TICK", "LOW_TICK", "QUICK_RISE", "QUICK_FALL", "SPIN")
                        primitives.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { name ->
                                    val supported = engine.isPrimitiveSupported(name)
                                    Button(
                                        enabled = supported,
                                        onClick = {
                                            status = if (engine.playPrimitive(name, strength)) "Выполнено: $name" else "$name не удалось воспроизвести"
                                        },
                                        modifier = Modifier.weight(1f).height(58.dp)
                                    ) {
                                        Text(if (supported) name else "$name · N/A")
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }

                        Text("Сила примитива · " + (strength * 100).toInt() + "%")
                        Slider(value = strength, onValueChange = { strength = it })

                        HorizontalDivider()
                        Text("PREDEFINED EFFECTS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        val effects = listOf(
                            "CLICK" to VibrationEffect.EFFECT_CLICK,
                            "TICK" to VibrationEffect.EFFECT_TICK,
                            "HEAVY CLICK" to VibrationEffect.EFFECT_HEAVY_CLICK,
                            "DOUBLE CLICK" to VibrationEffect.EFFECT_DOUBLE_CLICK
                        )
                        effects.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { (name, id) ->
                                    val supported = engine.isPredefinedEffectSupported(id)
                                    OutlinedButton(
                                        enabled = supported,
                                        onClick = {
                                            status = if (engine.playPredefinedEffect(id)) "Выполнено: $name" else "$name не удалось воспроизвести"
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text(if (supported) name else "$name · N/A") }
                                }
                            }
                        }

                        HorizontalDivider()
                        Text("HAPTIC FEEDBACK", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text("Системные тактильные отклики Android")
                        val feedbacks = listOf(
                            Triple("CONFIRM", HapticFeedbackConstants.CONFIRM, 30),
                            Triple("REJECT", HapticFeedbackConstants.REJECT, 30),
                            Triple("TOGGLE_ON", 21, 34),
                            Triple("TOGGLE_OFF", 22, 34),
                            Triple("LONG_PRESS", HapticFeedbackConstants.LONG_PRESS, 3),
                            Triple("KEYBOARD_PRESS", HapticFeedbackConstants.KEYBOARD_PRESS, 27),
                            Triple("KEYBOARD_RELEASE", HapticFeedbackConstants.KEYBOARD_RELEASE, 27),
                            Triple("CLOCK_TICK", HapticFeedbackConstants.CLOCK_TICK, 21),
                            Triple("CONTEXT_CLICK", HapticFeedbackConstants.CONTEXT_CLICK, 23),
                            Triple("GESTURE_START", 12, 30),
                            Triple("GESTURE_END", 13, 30),
                            Triple("GESTURE_THRESHOLD_ACTIVATE", 23, 34),
                            Triple("GESTURE_THRESHOLD_DEACTIVATE", 24, 34),
                            Triple("TEXT_HANDLE_MOVE", HapticFeedbackConstants.TEXT_HANDLE_MOVE, 27),
                            Triple("VIRTUAL_KEY", HapticFeedbackConstants.VIRTUAL_KEY, 3),
                            Triple("VIRTUAL_KEY_RELEASE", HapticFeedbackConstants.VIRTUAL_KEY_RELEASE, 27),
                            Triple("DRAG_START", 25, 34),
                            Triple("SEGMENT_TICK", 26, 34),
                            Triple("SEGMENT_FREQUENT_TICK", 27, 34)
                        )
                        feedbacks.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { (name, id, minApi) ->
                                    OutlinedButton(
                                        enabled = android.os.Build.VERSION.SDK_INT >= minApi,
                                        onClick = {
                                            val done = view.performHapticFeedback(id)
                                            status = if (done) "Системный отклик: $name" else "Android не выполнил $name (проверь системную настройку тактильной отдачи)"
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text(if (android.os.Build.VERSION.SDK_INT >= minApi) name else "$name · API $minApi+") }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    1 -> {
                        Text("DIRECT AUDIO → HAPTICS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text("Выбери аудиофайл. HapticGenerator работает только если его поддерживают прошивка и вибромотор.")
                        Button(onClick = { picker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Выбрать аудиофайл")
                        }
                        Text("Файл: " + (selectedAudio ?: "не выбран"))
                        Text("Громкость динамика · " + (volume * 100).toInt() + "%")
                        Slider(value = volume, onValueChange = { volume = it; audio.setVolume(it) })
                        OutlinedButton(
                            onClick = { audio.stop(); engine.cancel(); status = "Остановлено" },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Остановить") }
                        OutlinedButton(
                            onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    status = "Разрешение уже выдано"
                                } else permission.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Разрешить анализ аудио") }
                    }
                    else -> {
                        Text("TEXT → HAPTICS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        OutlinedTextField(
                            value = phrase, onValueChange = { phrase = it },
                            label = { Text("Русский или English") },
                            modifier = Modifier.fillMaxWidth(), minLines = 3
                        )
                        Button(onClick = {
                            handler.removeCallbacksAndMessages(null)
                            val events = phrase.lowercase().map { ch ->
                                when (ch) {
                                    'п','б','т','д','к','г','p','b','t','d','k','g' -> HapticFeedbackConstants.LONG_PRESS
                                    'р','ж','ш','щ','с','з','r','s','z','f','h' -> HapticFeedbackConstants.CONTEXT_CLICK
                                    'а','о','у','э','ы','я','ё','и','е','ю','a','e','i','o','u' -> HapticFeedbackConstants.KEYBOARD_PRESS
                                    else -> HapticFeedbackConstants.CLOCK_TICK
                                }
                            }.take(90)
                            events.forEachIndexed { index, event ->
                                handler.postDelayed({ view.performHapticFeedback(event) }, index * 75L)
                            }
                            status = "Отправлено системных haptic-запросов: ${events.size}"
                        }, modifier = Modifier.fillMaxWidth()) { Text("Преобразовать в haptics") }
                        Text("Здесь используется только поддерживаемая мотором тактильная отдача.")
                    }
                }
                HorizontalDivider()
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                Text("POCO F6 · Android 12+ · набор эффектов зависит от прошивки и мотора", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}
