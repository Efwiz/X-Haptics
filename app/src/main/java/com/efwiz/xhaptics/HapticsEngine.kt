package com.efwiz.xhaptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

class HapticsEngine(context: Context) {
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    fun available() = vibrator.hasVibrator()

    fun playPrimitive(kind: String, strength: Float = .75f) {
        if (!available()) return
        val scale = strength.coerceIn(.1f, 1f)
        if (Build.VERSION.SDK_INT >= 30) {
            val primitive = when (kind) {
                "CLICK" -> VibrationEffect.Composition.PRIMITIVE_CLICK
                "TICK" -> VibrationEffect.Composition.PRIMITIVE_TICK
                "LOW_TICK" -> VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                "QUICK_RISE" -> VibrationEffect.Composition.PRIMITIVE_QUICK_RISE
                "QUICK_FALL" -> VibrationEffect.Composition.PRIMITIVE_QUICK_FALL
                "SPIN" -> VibrationEffect.Composition.PRIMITIVE_SPIN
                else -> VibrationEffect.Composition.PRIMITIVE_THUD
            }
            if (vibrator.areAllPrimitivesSupported(primitive)) {
                vibrator.vibrate(VibrationEffect.startComposition().addPrimitive(primitive, scale).compose())
                return
            }
        }
        val duration = if (kind == "SPIN") 90L else if (kind == "CLICK" || kind == "TICK" || kind == "LOW_TICK") 18L else 45L
        vibrator.vibrate(VibrationEffect.createOneShot(duration, (scale * 255).toInt().coerceIn(1, 255)))
    }

    fun playWaveform(amplitudes: IntArray, timings: LongArray) {
        if (!available() || amplitudes.isEmpty() || amplitudes.size != timings.size) return
        vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
    }

    fun cancel() = vibrator.cancel()
}
