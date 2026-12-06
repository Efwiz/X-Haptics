package com.efwiz.xhaptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Event IDs used by the offline audio-to-haptics timeline.
 * The first 19 map to Android HapticFeedbackConstants; the last four to
 * Android's predefined vibrator effects.
 */
object HapticEventTypes {
    const val CONFIRM = 0
    const val REJECT = 1
    const val TOGGLE_ON = 2
    const val TOGGLE_OFF = 3
    const val LONG_PRESS = 4
    const val KEYBOARD_PRESS = 5
    const val KEYBOARD_RELEASE = 6
    const val CLOCK_TICK = 7
    const val CONTEXT_CLICK = 8
    const val GESTURE_START = 9
    const val GESTURE_END = 10
    const val GESTURE_THRESHOLD_ACTIVATE = 11
    const val GESTURE_THRESHOLD_DEACTIVATE = 12
    const val TEXT_HANDLE_MOVE = 13
    const val VIRTUAL_KEY = 14
    const val VIRTUAL_KEY_RELEASE = 15
    const val DRAG_START = 16
    const val SEGMENT_TICK = 17
    const val SEGMENT_FREQUENT_TICK = 18
    const val EFFECT_CLICK = 19
    const val EFFECT_DOUBLE_CLICK = 20
    const val EFFECT_TICK = 21
    const val EFFECT_HEAVY_CLICK = 22
}

class HapticsEngine(context: Context) {
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    fun available(): Boolean = try { vibrator.hasVibrator() } catch (_: Exception) { false }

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

    /** Dispatch a single event from the precomputed music timeline. */
    fun playAudioEvent(view: View, eventType: Int, intensity: Float = 1f): Boolean {
        if (!available()) return false

        if (eventType >= HapticEventTypes.EFFECT_CLICK) {
            val effect = when (eventType) {
                HapticEventTypes.EFFECT_CLICK -> VibrationEffect.EFFECT_CLICK
                HapticEventTypes.EFFECT_DOUBLE_CLICK -> VibrationEffect.EFFECT_DOUBLE_CLICK
                HapticEventTypes.EFFECT_TICK -> VibrationEffect.EFFECT_TICK
                HapticEventTypes.EFFECT_HEAVY_CLICK -> VibrationEffect.EFFECT_HEAVY_CLICK
                else -> VibrationEffect.EFFECT_TICK
            }
            if (playPredefinedEffect(effect)) return true
            return playFallback(eventType, intensity)
        }

        val constant = feedbackConstant(eventType)
        val performed = try { view.performHapticFeedback(constant) } catch (_: Exception) { false }
        if (performed) return true
        return playFallback(eventType, intensity)
    }

    private fun feedbackConstant(type: Int): Int = when (type) {
        HapticEventTypes.CONFIRM -> HapticFeedbackConstants.CONFIRM
        HapticEventTypes.REJECT -> HapticFeedbackConstants.REJECT
        HapticEventTypes.TOGGLE_ON ->
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.CONFIRM
        HapticEventTypes.TOGGLE_OFF ->
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.REJECT
        HapticEventTypes.LONG_PRESS -> HapticFeedbackConstants.LONG_PRESS
        HapticEventTypes.KEYBOARD_PRESS -> HapticFeedbackConstants.KEYBOARD_PRESS
        HapticEventTypes.KEYBOARD_RELEASE -> HapticFeedbackConstants.KEYBOARD_RELEASE
        HapticEventTypes.CLOCK_TICK -> HapticFeedbackConstants.CLOCK_TICK
        HapticEventTypes.CONTEXT_CLICK -> HapticFeedbackConstants.CONTEXT_CLICK
        HapticEventTypes.GESTURE_START -> HapticFeedbackConstants.GESTURE_START
        HapticEventTypes.GESTURE_END -> HapticFeedbackConstants.GESTURE_END
        HapticEventTypes.GESTURE_THRESHOLD_ACTIVATE ->
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.GESTURE_START
        HapticEventTypes.GESTURE_THRESHOLD_DEACTIVATE ->
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE else HapticFeedbackConstants.GESTURE_END
        HapticEventTypes.TEXT_HANDLE_MOVE -> HapticFeedbackConstants.TEXT_HANDLE_MOVE
        HapticEventTypes.VIRTUAL_KEY -> HapticFeedbackConstants.VIRTUAL_KEY
        HapticEventTypes.VIRTUAL_KEY_RELEASE -> HapticFeedbackConstants.VIRTUAL_KEY_RELEASE
        HapticEventTypes.DRAG_START ->
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.DRAG_START else HapticFeedbackConstants.GESTURE_START
        HapticEventTypes.SEGMENT_TICK ->
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK
        HapticEventTypes.SEGMENT_FREQUENT_TICK ->
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
        else -> HapticFeedbackConstants.CLOCK_TICK
    }

    private fun playFallback(type: Int, intensity: Float): Boolean {
        val primitive = when (type) {
            HapticEventTypes.EFFECT_HEAVY_CLICK, HapticEventTypes.LONG_PRESS,
            HapticEventTypes.GESTURE_START, HapticEventTypes.DRAG_START -> "THUD"
            HapticEventTypes.EFFECT_DOUBLE_CLICK, HapticEventTypes.CONFIRM,
            HapticEventTypes.VIRTUAL_KEY, HapticEventTypes.KEYBOARD_PRESS -> "CLICK"
            HapticEventTypes.CLOCK_TICK, HapticEventTypes.SEGMENT_TICK,
            HapticEventTypes.SEGMENT_FREQUENT_TICK, HapticEventTypes.TEXT_HANDLE_MOVE -> "TICK"
            else -> "LOW_TICK"
        }
        if (playPrimitive(primitive, intensity.coerceIn(0.12f, 1f))) return true
        return try {
            val amplitude = (150f * intensity.coerceIn(0.15f, 1f)).toInt().coerceIn(30, 255)
            vibrator.vibrate(VibrationEffect.createOneShot(38, amplitude))
            true
        } catch (_: Exception) { false }
    }

    fun isPredefinedEffectSupported(effectId: Int): Boolean {
        if (Build.VERSION.SDK_INT < 29 || !available()) return false
        return try {
            vibrator.areEffectsSupported(effectId).firstOrNull() == Vibrator.VIBRATION_EFFECT_SUPPORT_YES
        } catch (_: Exception) { false }
    }

    fun playPredefinedEffect(effectId: Int): Boolean {
        if (Build.VERSION.SDK_INT < 29 || !available()) return false
        return try {
            // Request the platform fallback when a device does not implement this exact effect.
            vibrator.vibrate(VibrationEffect.createPredefined(effectId, true))
            true
        } catch (_: Exception) { false }
    }

    /** Short fallback for text events when the system has disabled view haptics. */
    fun playTextFallback(intensity: Float = .65f): Boolean =
        playFallback(HapticEventTypes.KEYBOARD_PRESS, intensity)

    fun cancel() {
        try { vibrator.cancel() } catch (_: Exception) {}
    }
}
