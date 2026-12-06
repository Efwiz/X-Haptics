package com.efwiz.xhaptics

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.sqrt

private data class HapticFrame(
    val timeMs: Int,
    val eventType: Int,
    val energy: Float
)

private data class DecodeResult(
    val frames: List<HapticFrame>,
    val durationMs: Int
)

/**
 * Offline audio-to-haptics pipeline:
 * 1) Decode the selected file to PCM on a worker thread.
 * 2) Analyse loudness, bass/mid/treble balance and transient changes.
 * 3) Store a timestamped haptic event timeline.
 * 4) Play that timeline with the original sound muted by default.
 *
 * The song's audio volume and haptic intensity are independent controls.
 */
class AudioHapticsController(
    private val context: Context,
    private val haptics: HapticsEngine
) {
    private val decoderExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var generation = 0
    private var sourceUri: Uri? = null
    private var frames: List<HapticFrame> = emptyList()
    private var durationMs = 0
    private var playbackPositionMs = 0
    private var startedAtMs = 0L
    private var playing = false
    private var intensity = .82f
    private var audioVolume = 0f
    private var hapticsEnabled = true
    private var outputView: View? = null
    private var statusCallback: ((String) -> Unit)? = null
    private var pendingEvent: Runnable? = null
    private var cursor = 0

    private var mediaPlayer: MediaPlayer? = null
    private var mediaPrepared = false

    fun prepare(uri: Uri, onPrepared: (String, Int) -> Unit) {
        stopPlayback(resetPosition = true)
        generation++
        val requestId = generation
        releaseMediaPlayer()
        sourceUri = uri
        frames = emptyList()
        durationMs = 0
        playbackPositionMs = 0
        cursor = 0
        statusCallback = { message -> onPrepared(message, durationMs) }

        onPrepared("Преобразую аудио в тактильную дорожку…", 0)

        decoderExecutor.execute {
            try {
                val result = decode(uri, requestId)
                if (requestId != generation || result == null) return@execute

                mainHandler.post {
                    if (requestId != generation) return@post
                    frames = result.frames
                    durationMs = result.durationMs
                    playbackPositionMs = 0
                    cursor = 0
                    val message = when {
                        frames.isEmpty() -> "Файл разобран, но активных тактильных событий не найдено"
                        else -> "Готово: ${frames.size} тактильных событий · оригинальный звук готов отдельно"
                    }
                    onPrepared(message, durationMs)
                    prepareAudioPlayer(uri, requestId)
                }
            } catch (e: Exception) {
                if (requestId == generation) {
                    mainHandler.post {
                        if (requestId == generation) {
                            onPrepared("Не удалось преобразовать файл: ${e.localizedMessage ?: "ошибка декодирования"}", 0)
                        }
                    }
                }
            }
        }
    }

    private fun prepareAudioPlayer(uri: Uri, requestId: Int) {
        try {
            val player = MediaPlayer()
            mediaPlayer = player
            mediaPrepared = false
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            player.setDataSource(context, uri)
            player.setOnPreparedListener { ready ->
                if (requestId != generation || mediaPlayer !== ready) {
                    try { ready.release() } catch (_: Exception) { }
                    return@setOnPreparedListener
                }
                mediaPrepared = true
                ready.setVolume(audioVolume, audioVolume)
                if (playing) {
                    try {
                        ready.seekTo(currentPosition())
                        ready.start()
                    } catch (_: Exception) { }
                }
            }
            player.setOnErrorListener { _, _, _ ->
                statusCallback?.invoke("Оригинальный звук недоступен; тактильная дорожка продолжит работать")
                true
            }
            player.prepareAsync()
        } catch (_: Exception) {
            releaseMediaPlayer()
            statusCallback?.invoke("Не удалось подготовить звук; тактильное воспроизведение доступно")
        }
    }

    private fun releaseMediaPlayer() {
        try {
            mediaPlayer?.setOnPreparedListener(null)
            mediaPlayer?.setOnErrorListener(null)
            mediaPlayer?.setOnCompletionListener(null)
            mediaPlayer?.release()
        } catch (_: Exception) { }
        mediaPlayer = null
        mediaPrepared = false
    }

    private fun decode(uri: Uri, requestId: Int): DecodeResult? {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null

        try {
            extractor.setDataSource(context, uri, null)

            var audioTrack = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                val mime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    trackFormat = candidate
                    break
                }
            }
            if (audioTrack < 0 || trackFormat == null) {
                throw IOException("В выбранном файле не найдена аудиодорожка")
            }

            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Неизвестный аудиоформат")
            val inputSampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            val inputChannels = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            val sourceDurationMs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                (trackFormat.getLong(MediaFormat.KEY_DURATION) / 1000L).toInt().coerceAtLeast(0)
            } else 0

            extractor.selectTrack(audioTrack)
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(trackFormat, null, null, 0)
            decoder.start()

            val eventFrames = ArrayList<HapticFrame>()
            val windowSize = (inputSampleRate / 18).coerceIn(640, 8192)
            val minEventGapMs = 78
            var samplesInWindow = 0
            var totalSamples = 0L
            var sumSquares = 0.0
            var bassSquares = 0.0
            var midSquares = 0.0
            var highSquares = 0.0
            var bassFilter = 0f
            var midFilter = 0f
            var previousRms = 0f
            var previousBass = 0f
            var rollingEnergy = 0.025f
            var windowIndex = 0
            var lastEventAtMs = -minEventGapMs
            var lastOnsetAtMs = -1
            var lastBeatCandidateAtMs = -1
            var estimatedBeatMs = 0f
            var processingSampleRate = inputSampleRate
            var bassAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * 145.0 / processingSampleRate)).toFloat()
            var midAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * 1750.0 / processingSampleRate)).toFloat()

            fun finishWindow() {
                if (samplesInWindow <= 0) return

                val count = samplesInWindow.toDouble()
                val rms = sqrt(sumSquares / count).toFloat()
                val bass = sqrt(bassSquares / count).toFloat()
                val mid = sqrt(midSquares / count).toFloat()
                val treble = sqrt(highSquares / count).toFloat()
                val timeMs = ((totalSamples * 1000L) / processingSampleRate).toInt()

                val bassRatio = (bass / (rms + 0.0001f)).coerceIn(0f, 1.6f)
                val midRatio = (mid / (rms + 0.0001f)).coerceIn(0f, 1.6f)
                val trebleRatio = (treble / (rms + 0.0001f)).coerceIn(0f, 1.6f)

                val delta = rms - previousRms
                val bassDelta = bass - previousBass
                val onset = (delta > maxOf(0.008f, rollingEnergy * 0.17f) && rms > 0.025f) ||
                    (bassDelta > maxOf(0.006f, previousBass * 0.24f) && bass > 0.018f)
                val release = delta < -maxOf(0.009f, previousRms * 0.25f) && previousRms > 0.03f
                val audible = rms >= maxOf(0.008f, rollingEnergy * 0.38f)
                val sustainedPulse = audible && !onset && !release &&
                    rms > rollingEnergy * 0.98f && windowIndex % 3 == 0

                var doubleAttack = false
                var beatHit = false
                if (onset) {
                    val onsetGap = if (lastOnsetAtMs >= 0) timeMs - lastOnsetAtMs else -1
                    doubleAttack = onsetGap in 90..310

                    if (lastBeatCandidateAtMs < 0) {
                        lastBeatCandidateAtMs = timeMs
                    } else {
                        val beatGap = timeMs - lastBeatCandidateAtMs
                        if (beatGap in 280..1400) {
                            if (estimatedBeatMs <= 0f) {
                                estimatedBeatMs = beatGap.toFloat()
                                beatHit = true
                            } else {
                                val multiple = (beatGap / estimatedBeatMs).toInt().coerceIn(1, 4)
                                val normalizedGap = beatGap.toFloat() / multiple
                                if (kotlin.math.abs(normalizedGap - estimatedBeatMs) <= estimatedBeatMs * 0.28f) {
                                    beatHit = multiple == 1
                                    estimatedBeatMs = estimatedBeatMs * 0.80f + normalizedGap * 0.20f
                                }
                            }
                            lastBeatCandidateAtMs = timeMs
                        } else if (beatGap > 1400) {
                            lastBeatCandidateAtMs = timeMs
                        }
                    }
                    lastOnsetAtMs = timeMs
                }

                if (audible && (onset || release || sustainedPulse) &&
                    timeMs - lastEventAtMs >= minEventGapMs
                ) {
                    val event = chooseEvent(
                        onset = onset,
                        release = release,
                        beatHit = beatHit,
                        doubleAttack = doubleAttack,
                        bass = bassRatio,
                        mid = midRatio,
                        treble = trebleRatio,
                        level = rms
                    )
                    val relativeImpact = (rms / (rollingEnergy + 0.018f)).coerceIn(0.35f, 1.7f)
                    val frameEnergy = (0.34f + relativeImpact * 0.32f + rms * 0.72f).coerceIn(0.28f, 1f)
                    eventFrames.add(HapticFrame(timeMs, event, frameEnergy))
                    lastEventAtMs = timeMs
                }

                rollingEnergy = (rollingEnergy * 0.90f + rms * 0.10f).coerceIn(0.004f, 0.7f)
                previousRms = rms
                previousBass = bass
                windowIndex++
                samplesInWindow = 0
                sumSquares = 0.0
                bassSquares = 0.0
                midSquares = 0.0
                highSquares = 0.0
            }

            fun acceptSample(sample: Float) {
                val x = sample.coerceIn(-1f, 1f)
                bassFilter += bassAlpha * (x - bassFilter)
                midFilter += midAlpha * (x - midFilter)
                val midBand = midFilter - bassFilter
                val highBand = x - midFilter

                sumSquares += x.toDouble() * x
                bassSquares += bassFilter.toDouble() * bassFilter
                midSquares += midBand.toDouble() * midBand
                highSquares += highBand.toDouble() * highBand
                samplesInWindow++
                totalSamples++

                if (samplesInWindow >= windowSize) finishWindow()
            }

            var inputDone = false
            var outputDone = false
            var pcmEncoding = if (trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT
            var outputChannels = inputChannels
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (requestId != generation || Thread.currentThread().isInterrupted) return null

                if (!inputDone) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputIndex)
                            ?: throw IOException("Не удалось получить входной буфер декодера")
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(
                                inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            val presentationTime = extractor.sampleTime.coerceAtLeast(0L)
                            decoder.queueInputBuffer(inputIndex, 0, size, presentationTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outputFormat = decoder.outputFormat
                        if (outputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            outputChannels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                        if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        if (outputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            processingSampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                            bassAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * 145.0 / processingSampleRate)).toFloat()
                            midAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * 1750.0 / processingSampleRate)).toFloat()
                        }
                    }
                    outputIndex >= 0 -> {
                        if (info.size > 0) {
                            val outputBuffer = decoder.getOutputBuffer(outputIndex)
                                ?: throw IOException("Декодер вернул пустой PCM-буфер")
                            outputBuffer.position(info.offset)
                            outputBuffer.limit(info.offset + info.size)
                            val pcm = outputBuffer.slice().order(ByteOrder.LITTLE_ENDIAN)
                            readPcm(pcm, pcmEncoding, outputChannels, ::acceptSample)
                        }
                        val endOfStream = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        decoder.releaseOutputBuffer(outputIndex, false)
                        if (endOfStream) outputDone = true
                    }
                }
            }

            finishWindow()
            val decodedDuration = if (totalSamples > 0L) {
                ((totalSamples * 1000L) / processingSampleRate).toInt()
            } else sourceDurationMs
            val duration = maxOf(
                sourceDurationMs,
                decodedDuration,
                eventFrames.lastOrNull()?.timeMs ?: 0
            )
            return DecodeResult(eventFrames, duration)
        } finally {
            try { decoder?.stop() } catch (_: Exception) { }
            try { decoder?.release() } catch (_: Exception) { }
            try { extractor.release() } catch (_: Exception) { }
        }
    }

    private fun readPcm(
        buffer: ByteBuffer,
        encoding: Int,
        channels: Int,
        onMonoSample: (Float) -> Unit
    ) {
        val bytesPerSample = when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_8BIT -> 1
            else -> 2
        }
        val bytesPerFrame = bytesPerSample * channels
        while (buffer.remaining() >= bytesPerFrame) {
            var mixed = 0f
            repeat(channels) {
                val sample = when (encoding) {
                    AudioFormat.ENCODING_PCM_FLOAT -> buffer.float
                    AudioFormat.ENCODING_PCM_32BIT -> buffer.int / 2147483648f
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                        val b0 = buffer.get().toInt() and 0xFF
                        val b1 = buffer.get().toInt() and 0xFF
                        val b2 = buffer.get().toInt()
                        var value = b0 or (b1 shl 8) or (b2 shl 16)
                        if ((value and 0x800000) != 0) value = value or -0x1000000
                        value / 8388608f
                    }
                    AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 0xFF) - 128) / 128f
                    else -> buffer.short / 32768f
                }
                mixed += sample / channels
            }
            onMonoSample(mixed)
        }
    }

    /**
     * The event selection uses musical role, not random cycling:
     * bass transients become weighty hits, treble attacks become crisp ticks,
     * midrange phrases become clicks/gestures, and release envelopes become release events.
     * Every one of the 23 supported event types is represented in the classifier.
     */
    private fun chooseEvent(
        onset: Boolean,
        release: Boolean,
        beatHit: Boolean,
        doubleAttack: Boolean,
        bass: Float,
        mid: Float,
        treble: Float,
        level: Float
    ): Int = when {
        // Beat and transient accents get the strongest, most distinct events.
        onset && beatHit && bass > 0.38f -> HapticEventTypes.EFFECT_HEAVY_CLICK
        onset && doubleAttack && treble > 0.38f -> HapticEventTypes.EFFECT_DOUBLE_CLICK
        onset && bass > 0.76f -> HapticEventTypes.LONG_PRESS
        onset && bass > 0.54f -> HapticEventTypes.GESTURE_THRESHOLD_ACTIVATE
        onset && treble > 0.72f -> HapticEventTypes.KEYBOARD_PRESS
        onset && treble > 0.54f -> HapticEventTypes.EFFECT_TICK
        onset && mid > 0.72f -> HapticEventTypes.VIRTUAL_KEY
        onset && mid > 0.52f -> HapticEventTypes.CONFIRM
        onset && level > 0.27f -> HapticEventTypes.GESTURE_START
        onset -> HapticEventTypes.CONTEXT_CLICK

        // Falling envelopes are represented by release/deactivation events.
        release && treble > 0.74f -> HapticEventTypes.REJECT
        release && bass > 0.60f -> HapticEventTypes.TOGGLE_OFF
        release && mid > 0.62f -> HapticEventTypes.GESTURE_THRESHOLD_DEACTIVATE
        release && mid > 0.36f -> HapticEventTypes.VIRTUAL_KEY_RELEASE
        release && treble > 0.42f -> HapticEventTypes.KEYBOARD_RELEASE
        release -> HapticEventTypes.GESTURE_END

        // Sustained frequency bands choose different texture families.
        bass > 0.86f && level > 0.20f -> HapticEventTypes.TOGGLE_ON
        bass > 0.70f -> HapticEventTypes.LONG_PRESS
        bass > 0.46f && level > 0.18f -> HapticEventTypes.DRAG_START
        treble > 0.82f -> HapticEventTypes.SEGMENT_FREQUENT_TICK
        treble > 0.64f -> HapticEventTypes.CLOCK_TICK
        treble > 0.38f && level < 0.10f -> HapticEventTypes.TEXT_HANDLE_MOVE
        treble > 0.28f -> HapticEventTypes.SEGMENT_TICK
        mid > 0.74f -> HapticEventTypes.CONTEXT_CLICK
        mid > 0.60f -> HapticEventTypes.EFFECT_CLICK
        mid > 0.42f -> HapticEventTypes.GESTURE_THRESHOLD_ACTIVATE
        level > 0.38f -> HapticEventTypes.DRAG_START
        level > 0.22f -> HapticEventTypes.VIRTUAL_KEY
        else -> HapticEventTypes.EFFECT_TICK
    }

    fun play(view: View, onStatus: (String) -> Unit) {
        if (frames.isEmpty()) {
            onStatus("Сначала выбери и преобразуй аудиофайл")
            return
        }

        if (playbackPositionMs >= durationMs) {
            playbackPositionMs = 0
            cursor = 0
        } else {
            cursor = frames.indexOfFirst { it.timeMs >= playbackPositionMs }
                .let { if (it < 0) frames.size else it }
        }

        outputView = view
        statusCallback = { message -> onStatus(message) }
        playing = true
        startedAtMs = SystemClock.elapsedRealtime()
        startAudioAt(playbackPositionMs)
        scheduleNextEvent()
        onStatus(
            if (audioVolume > 0f) "Играет вибрация и звук · уровни регулируются отдельно"
            else "Играет только тактильная дорожка · звук выключен"
        )
    }

    private fun startAudioAt(positionMs: Int) {
        val player = mediaPlayer ?: return
        if (!mediaPrepared) return
        try {
            player.setVolume(audioVolume, audioVolume)
            player.seekTo(positionMs.coerceAtLeast(0))
            player.start()
        } catch (_: Exception) { }
    }

    private fun scheduleNextEvent() {
        if (!playing) return

        val frame = frames.getOrNull(cursor)
        if (frame == null) {
            val remaining = (durationMs - currentPosition()).coerceAtLeast(0)
            val endTask = Runnable {
                playbackPositionMs = durationMs
                playing = false
                cursor = frames.size
                try { mediaPlayer?.pause() } catch (_: Exception) { }
                haptics.cancel()
                statusCallback?.invoke("Тактильная дорожка завершена")
            }
            pendingEvent = endTask
            mainHandler.postDelayed(endTask, remaining.toLong())
            return
        }

        val waitMs = (frame.timeMs - currentPosition()).coerceAtLeast(0)
        val task = Runnable {
            if (!playing) return@Runnable
            if (hapticsEnabled) {
                outputView?.let { view ->
                    val eventIntensity = (intensity * frame.energy).coerceIn(0.08f, 1f)
                    haptics.playAudioEvent(view, frame.eventType, eventIntensity)
                }
            }
            cursor = (cursor + 1).coerceAtMost(frames.size)
            scheduleNextEvent()
        }
        pendingEvent = task
        mainHandler.postDelayed(task, waitMs.toLong())
    }

    private fun currentPosition(): Int =
        if (playing) {
            (playbackPositionMs + (SystemClock.elapsedRealtime() - startedAtMs).toInt())
                .coerceIn(0, durationMs)
        } else {
            playbackPositionMs
        }

    fun pause() {
        if (!playing) return
        playbackPositionMs = currentPosition()
        playing = false
        pendingEvent?.let { mainHandler.removeCallbacks(it) }
        pendingEvent = null
        try { mediaPlayer?.pause() } catch (_: Exception) { }
        haptics.cancel()
    }

    fun resume(view: View, onStatus: (String) -> Unit) = play(view, onStatus)

    fun seekTo(positionMs: Int) {
        val wasPlaying = playing
        if (wasPlaying) {
            playbackPositionMs = currentPosition()
            playing = false
            pendingEvent?.let { mainHandler.removeCallbacks(it) }
            pendingEvent = null
            try { mediaPlayer?.pause() } catch (_: Exception) { }
        }

        playbackPositionMs = positionMs.coerceIn(0, durationMs)
        cursor = frames.indexOfFirst { it.timeMs >= playbackPositionMs }
            .let { if (it < 0) frames.size else it }

        try {
            if (mediaPrepared) mediaPlayer?.seekTo(playbackPositionMs)
        } catch (_: Exception) { }

        if (wasPlaying) {
            playing = true
            startedAtMs = SystemClock.elapsedRealtime()
            startAudioAt(playbackPositionMs)
            scheduleNextEvent()
        }
    }

    fun stop() {
        if (frames.isEmpty() && sourceUri != null) {
            // Invalidate a decode currently running in the worker thread.
            generation++
            statusCallback?.invoke("Преобразование отменено")
        }
        stopPlayback(resetPosition = true)
    }

    private fun stopPlayback(resetPosition: Boolean) {
        playing = false
        pendingEvent?.let { mainHandler.removeCallbacks(it) }
        pendingEvent = null
        if (resetPosition) {
            playbackPositionMs = 0
            cursor = 0
        } else {
            playbackPositionMs = currentPosition()
        }
        try {
            mediaPlayer?.pause()
            if (mediaPrepared && resetPosition) mediaPlayer?.seekTo(0)
        } catch (_: Exception) { }
        haptics.cancel()
    }

    fun isPlaying(): Boolean = playing
    fun duration(): Int = durationMs
    fun position(): Int = currentPosition()

    fun setHapticsEnabled(enabled: Boolean) {
        hapticsEnabled = enabled
        if (!enabled) haptics.cancel()
    }

    fun setIntensity(value: Float) {
        intensity = value.coerceIn(0.08f, 1f)
    }

    fun setAudioVolume(value: Float) {
        audioVolume = value.coerceIn(0f, 1f)
        try { mediaPlayer?.setVolume(audioVolume, audioVolume) } catch (_: Exception) { }
    }

    fun release() {
        generation++
        stopPlayback(resetPosition = true)
        releaseMediaPlayer()
        sourceUri = null
        frames = emptyList()
        decoderExecutor.shutdownNow()
        mainHandler.removeCallbacksAndMessages(null)
    }
}
