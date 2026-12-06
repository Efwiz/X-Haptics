package com.efwiz.xhaptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/** Stable internal IDs for the 19 system feedback events and four predefined effects. */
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

private data class HapticPattern(
    val timings: LongArray,
    val amplitudes: IntArray,
    val primitives: IntArray
)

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
                    .addPrimitive(id, strength.coerceIn(0.08f, 1f))
                    .compose()
            )
            true
        } catch (_: Exception) { false }
    }

    /**
     * At full strength use the phone's native Android haptic event.
     * At adjustable strengths use a distinct amplitude-scaled pattern/primitive,
     * because performHapticFeedback itself does not expose an intensity parameter.
     */
    fun playAudioEvent(view: View, eventType: Int, intensity: Float = 1f): Boolean {
        if (!available()) return false
        val safeIntensity = intensity.coerceIn(0.08f, 1f)

        if (safeIntensity >= 0.98f) {
            if (eventType >= HapticEventTypes.EFFECT_CLICK) {
                val effect = predefinedEffect(eventType)
                if (effect != null && isPredefinedEffectSupported(effect)) {
                    try {
                        vibrator.vibrate(VibrationEffect.createPredefined(effect))
                        return true
                    } catch (_: Exception) { }
                }
            } else {
                val constant = feedbackConstant(eventType)
                val performed = try { view.performHapticFeedback(constant) } catch (_: Exception) { false }
                if (performed) return true
            }
        }
        return playPattern(eventType, safeIntensity)
    }

    private fun predefinedEffect(type: Int): Int? = when (type) {
        HapticEventTypes.EFFECT_CLICK -> VibrationEffect.EFFECT_CLICK
        HapticEventTypes.EFFECT_DOUBLE_CLICK -> VibrationEffect.EFFECT_DOUBLE_CLICK
        HapticEventTypes.EFFECT_TICK -> VibrationEffect.EFFECT_TICK
        HapticEventTypes.EFFECT_HEAVY_CLICK -> VibrationEffect.EFFECT_HEAVY_CLICK
        else -> null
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

    private fun patternFor(type: Int): HapticPattern {
        // Timings include silent gaps, so a pattern remains distinctive even without primitive support.
        return when (type) {
            HapticEventTypes.CONFIRM -> HapticPattern(longArrayOf(0, 34), intArrayOf(0, 190), intArrayOf(VibrationEffect.Composition.PRIMITIVE_CLICK))
            HapticEventTypes.REJECT -> HapticPattern(longArrayOf(0, 24, 28, 48), intArrayOf(0, 210, 0, 145), intArrayOf(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, VibrationEffect.Composition.PRIMITIVE_THUD))
            HapticEventTypes.TOGGLE_ON -> HapticPattern(longArrayOf(0, 26, 22, 38), intArrayOf(0, 120, 0, 205), intArrayOf(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE))
            HapticEventTypes.TOGGLE_OFF -> HapticPattern(longArrayOf(0, 40, 24, 22), intArrayOf(0, 205, 0, 115), intArrayOf(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL))
            HapticEventTypes.LONG_PRESS -> HapticPattern(longArrayOf(0, 68), intArrayOf(0, 235), intArrayOf(VibrationEffect.Composition.PRIMITIVE_THUD))
            HapticEventTypes.KEYBOARD_PRESS -> HapticPattern(longArrayOf(0, 20), intArrayOf(0, 150), intArrayOf(VibrationEffect.Composition.PRIMITIVE_CLICK))
            HapticEventTypes.KEYBOARD_RELEASE -> HapticPattern(longArrayOf(0, 15), intArrayOf(0, 100), intArrayOf(VibrationEffect.Composition.PRIMITIVE_LOW_TICK))
            HapticEventTypes.CLOCK_TICK -> HapticPattern(longArrayOf(0, 13), intArrayOf(0, 115), intArrayOf(VibrationEffect.Composition.PRIMITIVE_TICK))
            HapticEventTypes.CONTEXT_CLICK -> HapticPattern(longArrayOf(0, 21, 22, 17), intArrayOf(0, 165, 0, 110), intArrayOf(VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_TICK))
            HapticEventTypes.GESTURE_START -> HapticPattern(longArrayOf(0, 25, 16, 36), intArrayOf(0, 125, 0, 185), intArrayOf(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, VibrationEffect.Composition.PRIMITIVE_CLICK))
            HapticEventTypes.GESTURE_END -> HapticPattern(longArrayOf(0, 34, 20, 20), intArrayOf(0, 175, 0, 105), intArrayOf(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, VibrationEffect.Composition.PRIMITIVE_TICK))
            HapticEventTypes.GESTURE_THRESHOLD_ACTIVATE -> HapticPattern(longArrayOf(0, 18, 18, 42), intArrayOf(0, 95, 0, 215), intArrayOf(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE))
            HapticEventTypes.GESTURE_THRESHOLD_DEACTIVATE -> HapticPattern(longArrayOf(0, 42, 18, 18), intArrayOf(0, 215, 0, 95), intArrayOf(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL))
            HapticEventTypes.TEXT_HANDLE_MOVE -> HapticPattern(longArrayOf(0, 12), intArrayOf(0, 80), intArrayOf(VibrationEffect.Composition.PRIMITIVE_LOW_TICK))
            HapticEventTypes.VIRTUAL_KEY -> HapticPattern(longArrayOf(0, 24), intArrayOf(0, 175), intArrayOf(VibrationEffect.Composition.PRIMITIVE_CLICK))
            HapticEventTypes.VIRTUAL_KEY_RELEASE -> HapticPattern(longArrayOf(0, 10), intArrayOf(0, 85), intArrayOf(VibrationEffect.Composition.PRIMITIVE_LOW_TICK))
            HapticEventTypes.DRAG_START -> HapticPattern(longArrayOf(0, 52, 18, 22), intArrayOf(0, 185, 0, 120), intArrayOf(VibrationEffect.Composition.PRIMITIVE_THUD, VibrationEffect.Composition.PRIMITIVE_QUICK_RISE))
            HapticEventTypes.SEGMENT_TICK -> HapticPattern(longArrayOf(0, 16), intArrayOf(0, 125), intArrayOf(VibrationEffect.Composition.PRIMITIVE_TICK))
            HapticEventTypes.SEGMENT_FREQUENT_TICK -> HapticPattern(longArrayOf(0, 11, 12, 11), intArrayOf(0, 120, 0, 120), intArrayOf(VibrationEffect.Composition.PRIMITIVE_TICK, VibrationEffect.Composition.PRIMITIVE_TICK))
            HapticEventTypes.EFFECT_CLICK -> HapticPattern(longArrayOf(0, 28), intArrayOf(0, 180), intArrayOf(VibrationEffect.Composition.PRIMITIVE_CLICK))
            HapticEventTypes.EFFECT_DOUBLE_CLICK -> HapticPattern(longArrayOf(0, 19, 24, 19), intArrayOf(0, 190, 0, 190), intArrayOf(VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_CLICK))
            HapticEventTypes.EFFECT_TICK -> HapticPattern(longArrayOf(0, 12), intArrayOf(0, 95), intArrayOf(VibrationEffect.Composition.PRIMITIVE_TICK))
            HapticEventTypes.EFFECT_HEAVY_CLICK -> HapticPattern(longArrayOf(0, 72), intArrayOf(0, 245), intArrayOf(VibrationEffect.Composition.PRIMITIVE_THUD))
            else -> HapticPattern(longArrayOf(0, 24), intArrayOf(0, 140), intArrayOf(VibrationEffect.Composition.PRIMITIVE_CLICK))
        }
    }

    private fun playPattern(type: Int, intensity: Float): Boolean {
        val pattern = patternFor(type)
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                if (vibrator.areAllPrimitivesSupported(*pattern.primitives)) {
                    val composition = VibrationEffect.startComposition()
                    pattern.primitives.forEach { id ->
                        composition.addPrimitive(id, intensity.coerceIn(0.08f, 1f))
                    }
                    vibrator.vibrate(composition.compose())
                    return true
                }
            } catch (_: Exception) { }
        }

        return try {
            val amplitudes = pattern.amplitudes.map { amplitude ->
                if (amplitude == 0) 0 else (amplitude * intensity).toInt().coerceIn(1, 255)
            }.toIntArray()
            vibrator.vibrate(VibrationEffect.createWaveform(pattern.timings, amplitudes, -1))
            true
        } catch (_: Exception) { false }
    }

    fun isPredefinedEffectSupported(effectId: Int): Boolean {
        if (Build.VERSION.SDK_INT < 29 || !available()) return false
        return try {
            vibrator.areEffectsSupported(effectId).firstOrNull() == Vibrator.VIBRATION_EFFECT_SUPPORT_YES
        } catch (_: Exception) { false }
    }

    fun playTextFallback(intensity: Float = .65f): Boolean =
        playPattern(HapticEventTypes.KEYBOARD_PRESS, intensity.coerceIn(0.08f, 1f))

    fun cancel() {
        try { vibrator.cancel() } catch (_: Exception) { }
    }
}
