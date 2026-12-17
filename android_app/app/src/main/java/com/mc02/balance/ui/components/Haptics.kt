package com.mc02.balance.ui.components

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/**
 * Tactile haptic feedback controller for MC02 instrument keys.
 * Uses hardware [VibratorManager] / [Vibrator] one-shot & waveform effects when available,
 * with View / Compose [HapticFeedback] fallbacks so devices without a vibrator and unit tests
 * never throw.
 */
object Mc02Haptics {

    private fun resolveVibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private fun vibrateEffect(context: Context, effect: VibrationEffect): Boolean = runCatching {
        val vib = resolveVibrator(context) ?: return@runCatching false
        if (!vib.hasVibrator()) return@runCatching false
        vib.vibrate(effect)
        true
    }.getOrDefault(false)

    private fun fallbackPerform(
        view: View,
        haptics: HapticFeedback,
        viewConstant: Int,
        composeType: HapticFeedbackType
    ) {
        val viewHandled = runCatching { view.performHapticFeedback(viewConstant) }.getOrDefault(false)
        if (!viewHandled) {
            runCatching { haptics.performHapticFeedback(composeType) }
        }
    }

    fun tap(context: Context, view: View, haptics: HapticFeedback) {
        val ok = vibrateEffect(context, VibrationEffect.createOneShot(14L, 95))
        if (!ok) {
            fallbackPerform(
                view = view,
                haptics = haptics,
                viewConstant = HapticFeedbackConstants.KEYBOARD_TAP,
                composeType = HapticFeedbackType.TextHandleMove
            )
        }
    }

    fun toggle(context: Context, view: View, haptics: HapticFeedback) {
        val ok = vibrateEffect(context, VibrationEffect.createOneShot(18L, 140))
        if (!ok) {
            fallbackPerform(
                view = view,
                haptics = haptics,
                viewConstant = HapticFeedbackConstants.CONTEXT_CLICK,
                composeType = HapticFeedbackType.TextHandleMove
            )
        }
    }

    fun holdStep(context: Context, view: View, haptics: HapticFeedback, step: Int) {
        val durationMs = (16L + step * 4L).coerceIn(16L, 56L)
        val amp = (110 + step * 15).coerceIn(110, 255)
        val ok = vibrateEffect(context, VibrationEffect.createOneShot(durationMs, amp))
        if (!ok) {
            fallbackPerform(
                view = view,
                haptics = haptics,
                viewConstant = HapticFeedbackConstants.KEYBOARD_TAP,
                composeType = HapticFeedbackType.TextHandleMove
            )
        }
    }

    fun holdConfirm(context: Context, view: View, haptics: HapticFeedback) {
        val ok = vibrateEffect(
            context,
            VibrationEffect.createWaveform(
                longArrayOf(0L, 70L, 35L, 100L),
                intArrayOf(0, 255, 0, 255),
                -1
            )
        )
        if (!ok) {
            fallbackPerform(
                view = view,
                haptics = haptics,
                viewConstant = HapticFeedbackConstants.LONG_PRESS,
                composeType = HapticFeedbackType.LongPress
            )
        }
    }

    fun danger(context: Context, view: View, haptics: HapticFeedback) {
        val ok = vibrateEffect(context, VibrationEffect.createOneShot(85L, 255))
        if (!ok) {
            fallbackPerform(
                view = view,
                haptics = haptics,
                viewConstant = HapticFeedbackConstants.LONG_PRESS,
                composeType = HapticFeedbackType.LongPress
            )
        }
    }
}
