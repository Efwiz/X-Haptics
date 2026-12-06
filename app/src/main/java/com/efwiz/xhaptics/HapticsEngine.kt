package com.efwiz.xhaptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Uses only effects the device explicitly reports as supported.
 * Unsupported primitives are never replaced with a long buzzing one-shot.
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
        return Build.VERSION.SDK_INT >= 31 &&
            available() &&
            vibrator.areAllPrimitivesSupported(id)
    }

    fun playPrimitive(kind: String, strength: Float = .75f): Boolean {
        val id = primitiveId(kind) ?: return false
        if (!isPrimitiveSupported(kind)) return false
        return try {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(id, strength.coerceIn(0.1f, 1f))
                .compose()
            vibrator.vibrate(effect)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun isPredefinedEffectSupported(effectId: Int): Boolean {
        if (Build.VERSION.SDK_INT < 30 || !available()) return false
        return try {
            vibrator.areEffectsSupported(effectId).firstOrNull() ==
                Vibrator.VIBRATION_EFFECT_SUPPORT_YES
        } catch (_: Exception) {
            false
        }
    }

    fun playPredefinedEffect(effectId: Int): Boolean {
        if (!isPredefinedEffectSupported(effectId)) return false
        return try {
            vibrator.vibrate(VibrationEffect.createPredefined(effectId))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun cancel() = vibrator.cancel()
}
