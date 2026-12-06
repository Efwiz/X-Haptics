package com.efwiz.xhaptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Haptics for both discrete UI feedback and continuous audio-reactive playback.
 * System HapticFeedbackConstants are intentionally not used as a music stream:
 * they are short UI events, not a controllable audio-to-haptic channel.
 */
class HapticsEngine(context: Context) {
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    fun available(): Boolean = vibrator.hasVibrator()

    private fun primitiveId(kind: String): Int? = when (kind) {
        "CLICK" -> VibrationEffect.Composition.PRIMITIVE_CLICK
        "TICK" -> VibrationEffect.Composition.PRIMITIVE_TICK
        "LOW_TICK" -> VibrationEffect.Composition.PRIMITIVE_LOW_TICK
        "QUICK_RISE" -> VibrationEffect.Composition.PRIMITIVE_QUICK_RISE
        "QUICK_FALL" -> VibrationEffect.Composition.PRIMITIVE_QUICK_FALL
        "SPIN" -> VibrationEffect.Composition.PRIMITIVE_SPIN
        "THUD" -> VibrationEffect.Composition.PRIMITIVE_THUD
        else -> null
    }

    fun isPrimitiveSupported(kind: String): Boolean {
        val id = primitiveId(kind) ?: return false
        return Build.VERSION.SDK_INT >= 31 && available() &&
            try { vibrator.areAllPrimitivesSupported(id) } catch (_: Exception) { false }
    }

    fun playPrimitive(kind: String, strength: Float = .75f): Boolean {
        val id = primitiveId(kind) ?: return false
        if (!isPrimitiveSupported(kind)) return false
        return try {
            vibrator.vibrate(
                VibrationEffect.startComposition()
                    .addPrimitive(id, strength.coerceIn(0.1f, 1f))
                    .compose()
            )
            true
        } catch (_: Exception) { false }
    }

    /** Called from the audio visualizer. RMS controls intensity; low-frequency energy selects THUD. */
    fun playAudioFrame(level: Float, bass: Boolean, intensity: Float = 1f): Boolean {
        if (!available() || level < 0.055f) return false
        val strength = (level * 2.8f * intensity).coerceIn(0.12f, 1f)
        val kind = when {
            bass && isPrimitiveSupported("THUD") -> "THUD"
            level > 0.48f && isPrimitiveSupported("CLICK") -> "CLICK"
            isPrimitiveSupported("TICK") -> "TICK"
            isPrimitiveSupported("LOW_TICK") -> "LOW_TICK"
            else -> null
        }
        if (kind != null && playPrimitive(kind, strength)) return true

        // Universal fallback: short amplitude-controlled pulses using the vibrator API.
        return try {
            val amplitude = (level * intensity * 255f).toInt().coerceIn(18, 255)
            vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 24), intArrayOf(0, amplitude), -1))
            true
        } catch (_: Exception) { false }
    }

    fun isPredefinedEffectSupported(effectId: Int): Boolean {
        if (Build.VERSION.SDK_INT < 30 || !available()) return false
        return try {
            vibrator.areEffectsSupported(effectId).firstOrNull() == Vibrator.VIBRATION_EFFECT_SUPPORT_YES
        } catch (_: Exception) { false }
    }

    fun playPredefinedEffect(effectId: Int): Boolean {
        if (!isPredefinedEffectSupported(effectId)) return false
        return try { vibrator.vibrate(VibrationEffect.createPredefined(effectId)); true }
        catch (_: Exception) { false }
    }

    fun cancel() = vibrator.cancel()
}
