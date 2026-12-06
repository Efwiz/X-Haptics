package com.efwiz.xhaptics

import android.content.Context
import android.media.AudioAttributes
import android.media.audiofx.AudioEffect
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
                    // Haptic channels are muted by default for audio-coupled content.
                    .setHapticChannelsMuted(false)
                    .build()
            )
            mp.setDataSource(context, uri)

            mp.setOnPreparedListener { ready ->
                if (player !== ready) {
                    ready.release()
                    return@setOnPreparedListener
                }

                ready.setVolume(volume.coerceIn(0f, 1f), volume.coerceIn(0f, 1f))

                var hapticsEnabled = false
                if (Build.VERSION.SDK_INT >= 31) {
                    try {
                        if (HapticGenerator.isAvailable()) {
                            val effect = HapticGenerator.create(ready.audioSessionId)
                            if (effect != null) {
                                if (effect.setEnabled(true) == AudioEffect.SUCCESS) {
                                    generator = effect
                                    hapticsEnabled = true
                                } else {
                                    effect.release()
                                }
                            }
                        }
                    } catch (_: Exception) {
                        hapticsEnabled = false
                    }
                }

                ready.start()
                onStatus(
                    if (hapticsEnabled) "Играет: аудио + HapticGenerator"
                    else "Играет аудио · генерация тактильного сигнала не поддерживается устройством"
                )
            }

            mp.setOnCompletionListener {
                onStatus("Воспроизведение завершено")
            }

            mp.setOnErrorListener { _, what, extra ->
                onStatus("Ошибка воспроизведения ($what/$extra)")
                true
            }

            mp.prepareAsync()
            onStatus("Открываю аудиофайл…")
        } catch (e: Exception) {
            stop()
            onStatus("Не удалось открыть файл: " + (e.localizedMessage ?: "неизвестная ошибка"))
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
            player?.setOnPreparedListener(null)
            player?.setOnCompletionListener(null)
            player?.setOnErrorListener(null)
            player?.stop()
            player?.release()
        } catch (_: Exception) {
        }
        player = null
    }

    fun setVolume(value: Float) {
        try {
            player?.setVolume(value.coerceIn(0f, 1f), value.coerceIn(0f, 1f))
        } catch (_: Exception) {
        }
    }
}
