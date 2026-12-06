package com.efwiz.xhaptics

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.SystemClock

/**
 * Plays the selected track and samples its output with Android Visualizer.
 * The samples drive vibrator primitives, with a waveform-pulse fallback.
 */
class AudioHapticsController(
    private val context: Context,
    private val haptics: HapticsEngine
) {
    private var player: MediaPlayer? = null
    private var visualizer: Visualizer? = null
    private var lastHapticAt = 0L
    private var lastLevel = 0f
    private var intensity = 1f
    private var hapticsEnabled = true
    private var analysisEnabled = false
    private var statusCallback: ((String) -> Unit)? = null

    fun play(uri: Uri, volume: Float, canAnalyze: Boolean, onStatus: (String) -> Unit) {
        stop()
        statusCallback = onStatus
        analysisEnabled = canAnalyze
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
                if (player !== ready) { ready.release(); return@setOnPreparedListener }
                ready.setVolume(volume.coerceIn(0f, 1f), volume.coerceIn(0f, 1f))
                ready.start()
                if (analysisEnabled) attachVisualizer(ready.audioSessionId)
                onStatus(
                    if (visualizer != null) "Играет · звук преобразуется в вибрацию"
                    else if (!analysisEnabled) "Играет · разреши анализ аудио для вибрации"
                    else "Играет · анализ аудио недоступен, пробую обычные импульсы при повторном запуске"
                )
            }
            mp.setOnCompletionListener {
                stopHapticsOnly()
                statusCallback?.invoke("Трек завершён")
            }
            mp.setOnErrorListener { _, what, extra ->
                statusCallback?.invoke("Ошибка воспроизведения ($what/$extra)")
                true
            }
            mp.prepareAsync()
            onStatus("Загружаю аудио…")
        } catch (e: Exception) {
            stop()
            onStatus("Не удалось открыть файл: ${e.localizedMessage ?: "ошибка"}")
        }
    }

    private fun attachVisualizer(sessionId: Int) {
        releaseVisualizer()
        try {
            val v = Visualizer(sessionId)
            val size = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
            v.captureSize = size
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer, waveform: ByteArray, samplingRate: Int) {
                    var sum = 0.0
                    for (sample in waveform) {
                        val centered = (sample.toInt() and 0xFF) - 128
                        sum += centered.toDouble() * centered
                    }
                    val rms = kotlin.math.sqrt(sum / waveform.size.coerceAtLeast(1)) / 128.0
                    lastLevel = (rms.toFloat() * 1.65f).coerceIn(0f, 1f)
                    dispatchHaptic(lastLevel, false)
                }

                override fun onFftDataCapture(v: Visualizer, fft: ByteArray, samplingRate: Int) {
                    if (fft.size < 8) return
                    var bass = 0.0
                    var treble = 0.0
                    val bins = fft.size / 2
                    for (i in 2 until bins) {
                        val re = fft[i * 2].toInt()
                        val im = fft[i * 2 + 1].toInt()
                        val energy = re * re + im * im
                        if (i < 9) bass += energy else treble += energy
                    }
                    dispatchHaptic(lastLevel, bass > treble * 0.7)
                }
            }, (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(8000), true, true)
            v.enabled = true
            visualizer = v
        } catch (_: Exception) {
            releaseVisualizer()
            statusCallback?.invoke("Анализ звука заблокирован Android; проверь разрешение микрофона")
        }
    }

    private fun dispatchHaptic(level: Float, bass: Boolean) {
        if (!hapticsEnabled || level < 0.055f) return
        val now = SystemClock.elapsedRealtime()
        // The visualizer can callback very frequently; throttle to a musical, motor-safe cadence.
        if (now - lastHapticAt < 48L) return
        lastHapticAt = now
        haptics.playAudioFrame(level, bass, intensity)
    }

    fun setHapticsEnabled(enabled: Boolean) {
        hapticsEnabled = enabled
        if (!enabled) haptics.cancel()
    }

    fun setIntensity(value: Float) { intensity = value.coerceIn(0f, 1f) }

    fun setVolume(value: Float) {
        try { player?.setVolume(value.coerceIn(0f, 1f), value.coerceIn(0f, 1f)) } catch (_: Exception) {}
    }

    fun pause() {
        try { if (player?.isPlaying == true) player?.pause() } catch (_: Exception) {}
        haptics.cancel()
    }

    fun resume() {
        try { player?.start() } catch (_: Exception) {}
    }

    fun seekTo(positionMs: Int) {
        try { player?.seekTo(positionMs.coerceAtLeast(0)) } catch (_: Exception) {}
    }

    fun isPlaying(): Boolean = try { player?.isPlaying == true } catch (_: Exception) { false }
    fun duration(): Int = try { player?.duration ?: 0 } catch (_: Exception) { 0 }
    fun position(): Int = try { player?.currentPosition ?: 0 } catch (_: Exception) { 0 }

    private fun stopHapticsOnly() {
        haptics.cancel()
        releaseVisualizer()
    }

    private fun releaseVisualizer() {
        try { visualizer?.enabled = false; visualizer?.release() } catch (_: Exception) {}
        visualizer = null
    }

    fun stop() {
        stopHapticsOnly()
        try {
            player?.setOnPreparedListener(null)
            player?.setOnCompletionListener(null)
            player?.setOnErrorListener(null)
            if (player != null) {
                if (player?.isPlaying == true) player?.stop()
                player?.release()
            }
        } catch (_: Exception) {}
        player = null
    }
}
