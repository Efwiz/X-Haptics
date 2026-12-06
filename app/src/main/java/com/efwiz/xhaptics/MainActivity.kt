package com.efwiz.xhaptics

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XHapticsApp() }
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else null
        } ?: uri.lastPathSegment ?: "Аудиофайл"
    } catch (_: Exception) { uri.lastPathSegment ?: "Аудиофайл" }
}

private fun timeLabel(ms: Int): String {
    val seconds = (ms.coerceAtLeast(0) / 1000)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XHapticsApp() {
    val context = LocalContext.current
    val appView = LocalView.current
    val engine = remember { HapticsEngine(context) }
    val audio = remember { AudioHapticsController(context, engine) }
    var tab by remember { mutableIntStateOf(1) }
    var strength by remember { mutableFloatStateOf(.82f) }
    var audioVolume by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf("Выбери трек и включи тактильный анализ") }
    var phrase by remember { mutableStateOf("Привет! Это X-Haptics.") }
    var selectedAudio by remember { mutableStateOf("Трек не выбран") }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var playing by remember { mutableStateOf(false) }
    var prepared by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var hapticsOn by remember { mutableStateOf(true) }
    var duration by remember { mutableIntStateOf(0) }
    var position by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    val handler = remember { Handler(Looper.getMainLooper()) }

    fun startTrack(uri: Uri) {
        prepared = false
        preparing = true
        playing = false
        duration = 0
        position = 0
        status = "Преобразую аудио в тактильную дорожку…"
        audio.prepare(uri) { message, trackDuration ->
            status = message
            if (message.startsWith("Преобразую аудио")) {
                // Keep the loading state until PCM analysis has actually completed.
                return@prepare
            }
            preparing = false
            if (trackDuration <= 0 || message.startsWith("Файл разобран")) {
                prepared = false
            } else if (message.startsWith("Готово:")) {
                prepared = true
            }
            // A later optional MediaPlayer error must not disable an already prepared haptic timeline.
            duration = trackDuration
            position = 0
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {}
            selectedUri = uri
            selectedAudio = displayName(context, uri)
            startTrack(uri)
        }
    }

    DisposableEffect(Unit) {
        onDispose { audio.release(); engine.cancel(); handler.removeCallbacksAndMessages(null) }
    }

    LaunchedEffect(playing, selectedUri, dragging) {
        while (playing && !dragging) {
            position = audio.position()
            duration = audio.duration()
            delay(180)
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFFD0BCFF),
            onPrimary = Color(0xFF381E72),
            secondary = Color(0xFFCCC2DC),
            background = Color(0xFF100F14),
            surface = Color(0xFF1B1921),
            surfaceVariant = Color(0xFF302D38)
        )
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text("X-Haptics") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                )
            },
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF1D1B22)) {
                    NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.Waves, null) }, label = { Text("Пэды") })
                    NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.MusicNote, null) }, label = { Text("Плеер") })
                    NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.TextFields, null) }, label = { Text("Текст") })
                }
            }
        ) { padding ->
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                when (tab) {
                    0 -> {
                        Text("HAPTIC PADS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text("Тест отдельных эффектов и примитивов вибромотора.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val primitives = listOf("THUD", "CLICK", "TICK", "LOW_TICK", "QUICK_RISE", "QUICK_FALL", "SPIN")
                        primitives.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { name ->
                                    val supported = engine.isPrimitiveSupported(name)
                                    OutlinedButton(
                                        enabled = engine.available(),
                                        onClick = {
                                            status = if (supported && engine.playPrimitive(name, strength)) "Выполнено: $name"
                                            else if (engine.playAudioEvent(appView, HapticEventTypes.EFFECT_TICK, strength)) "Выполнено через системный тактильный отклик"
                                            else "Вибрация недоступна"
                                        },
                                        modifier = Modifier.weight(1f).height(54.dp)
                                    ) { Text(if (supported) name else "$name · fallback") }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        Text("Интенсивность · ${(strength * 100).toInt()}%")
                        Slider(value = strength, onValueChange = { strength = it })
                        Text("Наличие вибромотора: ${if (engine.available()) "обнаружен" else "не обнаружен"}")
                    }
                    1 -> {
                        Text("AUDIO → HAPTICS · OFFLINE", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text("Почувствуй ритм трека. Громкость и частотные составляющие управляют рисунком вибрации.", color = MaterialTheme.colorScheme.onSurfaceVariant)

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(28.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF211E29))
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(1.15f).clip(RoundedCornerShape(22.dp))
                                        .background(Brush.linearGradient(listOf(Color(0xFF46366C), Color(0xFF201D2B), Color(0xFF332B48)))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Filled.GraphicEq, null, tint = Color(0xFFE0D2FF), modifier = Modifier.size(100.dp))
                                }
                                Text(selectedAudio, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                                Text(
                                    when {
                                        preparing -> "ПРЕОБРАЗОВАНИЕ ФАЙЛА…"
                                        playing -> "ВИБРОВОСПРОИЗВЕДЕНИЕ"
                                        prepared -> "ГОТОВО К ВИБРОВОСПРОИЗВЕДЕНИЮ"
                                        else -> "ВЫБЕРИ АУДИОФАЙЛ"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Slider(
                                    value = if (duration > 0) position.coerceIn(0, duration).toFloat() else 0f,
                                    onValueChange = {
                                        dragging = true
                                        position = it.toInt()
                                    },
                                    onValueChangeFinished = {
                                        audio.seekTo(position)
                                        dragging = false
                                    },
                                    valueRange = 0f..(duration.coerceAtLeast(1).toFloat()),
                                    enabled = prepared && duration > 0
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(timeLabel(position), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(timeLabel(duration), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { audio.seekTo((position - 10000).coerceAtLeast(0)); position = (position - 10000).coerceAtLeast(0) }) {
                                        Icon(Icons.Filled.Replay10, "Назад на 10 секунд", modifier = Modifier.size(30.dp))
                                    }
                                    FilledIconButton(
                                        onClick = {
                                            if (playing) {
                                                audio.pause()
                                                position = audio.position()
                                                playing = false
                                                status = "Пауза тактильного воспроизведения"
                                            } else if (prepared) {
                                                audio.resume(appView) { message ->
                                                    status = message
                                                    if (message == "Тактильная дорожка завершена") {
                                                        playing = false
                                                        position = duration
                                                    }
                                                }
                                                playing = audio.isPlaying()
                                            } else if (!preparing) {
                                                picker.launch(arrayOf("audio/*"))
                                            }
                                        },
                                        enabled = !preparing && (prepared || selectedUri == null),
                                        modifier = Modifier.size(68.dp)
                                    ) {
                                        Icon(
                                            when {
                                                playing -> Icons.Filled.Pause
                                                preparing -> Icons.Filled.HourglassTop
                                                else -> Icons.Filled.PlayArrow
                                            },
                                            if (playing) "Пауза" else "Вибровоспроизведение",
                                            modifier = Modifier.size(38.dp)
                                        )
                                    }
                                    IconButton(onClick = { audio.seekTo((position + 10000).coerceAtMost(duration)); position = (position + 10000).coerceAtMost(duration) }) {
                                        Icon(Icons.Filled.Forward10, "Вперёд на 10 секунд", modifier = Modifier.size(30.dp))
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(onClick = { picker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Filled.FolderOpen, null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Открыть трек")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            audio.stop()
                                            playing = false
                                            preparing = false
                                            prepared = duration > 0
                                            position = 0
                                            status = "Тактильное воспроизведение остановлено"
                                        },
                                        enabled = !preparing,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Filled.Stop, null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Стоп")
                                    }
                                }
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Тактильная дорожка", style = MaterialTheme.typography.titleSmall)
                                        Text("23 типа событий · системные эффекты и настраиваемые паттерны", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Switch(checked = hapticsOn, onCheckedChange = {
                                        hapticsOn = it
                                        audio.setHapticsEnabled(it)
                                    })
                                }
                                Text("Жёсткость вибрации · ${(strength * 100).toInt()}%")
                                Slider(
                                    value = strength,
                                    onValueChange = {
                                        strength = it
                                        audio.setIntensity(it)
                                    },
                                    valueRange = 0.08f..1f
                                )
                                Text("Громкость песни · ${(audioVolume * 100).toInt()}%")
                                Slider(
                                    value = audioVolume,
                                    onValueChange = {
                                        audioVolume = it
                                        audio.setAudioVolume(it)
                                    },
                                    valueRange = 0f..1f
                                )
                                Text(
                                    if (audioVolume == 0f) "Оригинальный звук выключен — воспроизводится только вибрация."
                                    else "Оригинальная песня включена отдельно от тактильной дорожки.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text("Анализ: бас · середина · высокие частоты · атаки и затухания")
                            }
                        }
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        Text(
                            "Файл сначала декодируется в PCM. Анализируются бас, середина, высокие частоты, атаки и затухания; затем строится временная тактильная дорожка. Звук оригинала по умолчанию выключен и регулируется отдельно.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                            val events = phrase.lowercase().take(90).map { ch ->
                                when (ch) {
                                    'п','б','т','д','к','г','p','b','t','d','k','g' -> HapticEventTypes.EFFECT_HEAVY_CLICK
                                    'р','ж','ш','щ','с','з','r','s','z','f','h' -> HapticEventTypes.CONTEXT_CLICK
                                    'а','о','у','э','ы','я','ё','и','е','ю','a','e','i','o','u' -> HapticEventTypes.KEYBOARD_PRESS
                                    '!' , '?', '.', ',' -> HapticEventTypes.EFFECT_DOUBLE_CLICK
                                    ' ' -> HapticEventTypes.GESTURE_END
                                    else -> HapticEventTypes.CLOCK_TICK
                                }
                            }
                            events.forEachIndexed { index, event ->
                                handler.postDelayed({
                                    engine.playAudioEvent(appView, event, strength)
                                }, index * 90L)
                            }
                            status = "Текст преобразован в ${events.size} тактильных событий"
                        }, modifier = Modifier.fillMaxWidth()) { Text("Преобразовать в haptics") }
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
        }
    }
}
