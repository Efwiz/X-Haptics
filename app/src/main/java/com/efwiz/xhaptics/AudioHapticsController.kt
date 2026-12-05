package com.efwiz.xhaptics

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.HapticGenerator
import android.net.Uri
import android.os.Build

class AudioHapticsController(private val context: Context) {
    private var player: MediaPlayer? = null
    private var generator: HapticGenerator? = null

    fun play(uri: Uri, volume: Float, onStatus: (String) -> Unit) {
        stop()
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(context, uri)
            mp.setOnPreparedListener { ready ->
                ready.setVolume(volume.coerceIn(0f, 1f), volume.coerceIn(0f, 1f))
                if (Build.VERSION.SDK_INT >= 31 && HapticGenerator.isAvailable()) {
                    try {
                        generator = HapticGenerator.create(ready.audioSessionId)?.apply {
                            setEnabled(true)
                        }
                        onStatus(
                            if (generator != null) "Аудио + HapticGenerator активен"
                            else "Аудио играет; HapticGenerator недоступен"
                        )
                    } catch (_: Exception) {
                        onStatus("Аудио играет; HapticGenerator недоступен")
                    }
                } else {
                    onStatus("Аудио играет; HapticGenerator недоступен")
                }
                ready.start()
            }
            mp.setOnCompletionListener { onStatus("Воспроизведение завершено") }
            mp.setOnErrorListener { _, _, _ ->
                onStatus("Не удалось декодировать файл")
                true
            }
            mp.prepareAsync()
            onStatus("Подготовка аудио…")
        } catch (e: Exception) {
            onStatus("Ошибка: " + (e.localizedMessage ?: "не удалось открыть файл"))
        }
    }

    fun stop() {
        try {
            generator?.setEnabled(false)
            generator?.release()
        } catch (_: Exception) {
        }
        generator = null
        try {
            player?.stop()
            player?.release()
        } catch (_: Exception) {
        }
        player = null
    }

    fun setVolume(value: Float) {
        player?.setVolume(value.coerceIn(0f, 1f), value.coerceIn(0f, 1f))
    }
}
