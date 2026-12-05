package com.efwiz.xhaptics

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XHapticsApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XHapticsApp() {
    val context = LocalContext.current
    val engine = remember { HapticsEngine(context) }
    val audio = remember { AudioHapticsController(context) }
    var tab by remember { mutableIntStateOf(0) }
    var strength by remember { mutableFloatStateOf(.75f) }
    var volume by remember { mutableFloatStateOf(.65f) }
    var status by remember { mutableStateOf("Готово") }
    var phrase by remember { mutableStateOf("Привет! Это X-Haptics.") }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) audio.play(uri, volume) { status = it }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status = if (granted) "RECORD_AUDIO разрешено" else "RECORD_AUDIO не разрешено"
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
                        Text("Проверь отклик вибромотора и доступные примитивы.")
                        val pads = listOf("THUD", "CLICK", "TICK", "LOW_TICK", "QUICK_RISE", "QUICK_FALL", "SPIN", "SOLO")
                        pads.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { name ->
                                    Button(
                                        onClick = { engine.playPrimitive(if (name == "SOLO") "THUD" else name, strength) },
                                        modifier = Modifier.weight(1f).height(58.dp)
                                    ) { Text(name) }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        Text("Сила · " + (strength * 100).toInt() + "%")
                        Slider(value = strength, onValueChange = { strength = it })
                        OutlinedButton(onClick = {
                            engine.playWaveform(intArrayOf(0, 100, 0, 180, 0, 255, 0), longArrayOf(0, 35, 25, 45, 25, 55, 30))
                        }, modifier = Modifier.fillMaxWidth()) { Text("X-Axis Precision Solo · waveform") }
                    }
                    1 -> {
                        Text("DIRECT AUDIO → HAPTICS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text("Выбери аудиофайл. HapticGenerator доступен не на каждом устройстве.")
                        Button(onClick = { picker.launch("audio/*") }, modifier = Modifier.fillMaxWidth()) { Text("Выбрать MP3 / WAV / FLAC / OGG") }
                        Text("Громкость динамика · " + (volume * 100).toInt() + "%")
                        Slider(value = volume, onValueChange = { volume = it; audio.setVolume(it) })
                        OutlinedButton(onClick = { audio.stop(); engine.cancel(); status = "Остановлено" }, modifier = Modifier.fillMaxWidth()) { Text("Остановить") }
                        OutlinedButton(onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                status = "Разрешение уже выдано"
                            } else permission.launch(Manifest.permission.RECORD_AUDIO)
                        }, modifier = Modifier.fillMaxWidth()) { Text("Разрешить анализ аудио") }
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
                                    'п','б','т','д','к','г','p','b','t','d','k','g' -> "THUD"
                                    'р','ж','ш','щ','с','з','r','s','z','f','h' -> "SPIN"
                                    'а','о','у','э','ы','я','ё','и','е','ю','a','e','i','o','u' -> "QUICK_RISE"
                                    else -> "TICK"
                                }
                            }.take(90)
                            events.forEachIndexed { index, event ->
                                handler.postDelayed({ engine.playPrimitive(event, strength) }, index * 75L)
                            }
                            status = "Создано тактильных событий: " + events.size
                        }, modifier = Modifier.fillMaxWidth()) { Text("Преобразовать в haptics") }
                        Text("Взрывные согласные → THUD · шипящие → SPIN · гласные → QUICK_RISE")
                    }
                }
                HorizontalDivider()
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                Text("POCO F6 · Android 12+ · поддержка зависит от прошивки", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}
