package app.materialclock.ui.util

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * Every haptic moment in Samay.
 *
 * ## Why only short transient impulses
 *
 * Ramped primitives (`QUICK_RISE`, `QUICK_FALL`, `SLOW_RISE`, `THUD`) drive an LRA motor across
 * 60–150 ms of shifting frequency, which reads as a loose buzz or rattle rather than a crisp
 * mechanical click. Every haptic here is therefore built strictly from single damped transient
 * primitives (`PRIMITIVE_TICK` and `PRIMITIVE_CLICK`) at restrained amplitudes, with a minimum
 * spacing gate on rapid continuous ticks so the actuator finishes damping between steps.
 */
enum class Haptic {
    /** a light crisp tap on a secondary control or major detent */
    Tap,
    /** a switch turned on: one clean mechanical snap */
    ToggleOn,
    /** a switch turned off: a quieter crisp release */
    ToggleOff,
    /** a swipe or scrubber crosses a meaningful detent */
    Threshold,
    /** a long press opens a menu */
    Hold,
    /** something set going: a timer started, an alarm saved */
    Confirm,
    /** a decisive finish: an alarm dismissed */
    Success,
    /** removed or reset: a tight falling double-tick */
    Delete,
    /** a fine step while winding, scrubbing, or paging */
    Segment,
}

class Haptics(private val view: View) {
    private val vibrator: Vibrator? = view.context.vibrator()
    private var lastTickElapsedMs: Long = 0L

    fun play(haptic: Haptic) {
        val now = SystemClock.elapsedRealtime()
        val minGap = when (haptic) {
            Haptic.Segment -> MIN_SEGMENT_GAP_MS
            Haptic.Tap -> MIN_TAP_GAP_MS
            else -> 0L
        }
        if (minGap > 0L && now - lastTickElapsedMs < minGap) {
            return
        }
        lastTickElapsedMs = now

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && playComposition(haptic)) {
            return
        }
        view.performHapticFeedback(fallbackConstant(haptic))
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun playComposition(haptic: Haptic): Boolean {
        val vibrator = vibrator ?: return false
        // below Android 13 the vibrator ignores the user's touch feedback setting, so honor it here
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && !touchFeedbackEnabled()) {
            return true
        }
        val steps = compositionSteps(haptic)
        val primitives = steps.map { it.primitive }.distinct().toIntArray()
        if (!vibrator.areAllPrimitivesSupported(*primitives)) {
            return false
        }
        val effect = steps
            .fold(VibrationEffect.startComposition()) { composition, step ->
                composition.addPrimitive(step.primitive, step.scale, step.delayMs)
            }
            .compose()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect)
        }
        return true
    }

    private fun touchFeedbackEnabled(): Boolean =
        @Suppress("DEPRECATION")
        Settings.System.getInt(
            view.context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1
        ) != 0

    private data class Step(val primitive: Int, val scale: Float, val delayMs: Int = 0)

    @RequiresApi(Build.VERSION_CODES.R)
    private fun compositionSteps(haptic: Haptic): List<Step> = when (haptic) {
        Haptic.Segment -> listOf(
            Step(Composition.PRIMITIVE_TICK, 0.22f),
        )
        Haptic.Tap -> listOf(
            Step(Composition.PRIMITIVE_TICK, 0.40f),
        )
        Haptic.ToggleOn -> listOf(
            Step(Composition.PRIMITIVE_CLICK, 0.56f),
        )
        Haptic.ToggleOff -> listOf(
            Step(Composition.PRIMITIVE_TICK, 0.30f),
        )
        Haptic.Threshold -> listOf(
            Step(Composition.PRIMITIVE_CLICK, 0.74f),
        )
        Haptic.Hold -> listOf(
            Step(Composition.PRIMITIVE_CLICK, 0.48f),
        )
        Haptic.Confirm -> listOf(
            Step(Composition.PRIMITIVE_TICK, 0.36f),
            Step(Composition.PRIMITIVE_CLICK, 0.64f, 36),
        )
        Haptic.Success -> listOf(
            Step(Composition.PRIMITIVE_CLICK, 0.52f),
            Step(Composition.PRIMITIVE_CLICK, 0.82f, 52),
        )
        Haptic.Delete -> listOf(
            Step(Composition.PRIMITIVE_TICK, 0.42f),
            Step(Composition.PRIMITIVE_TICK, 0.22f, 28),
        )
    }

    private fun fallbackConstant(haptic: Haptic): Int = when (haptic) {
        Haptic.Tap -> HapticFeedbackConstants.CLOCK_TICK
        Haptic.ToggleOn -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.TOGGLE_ON
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        Haptic.ToggleOff -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        Haptic.Threshold -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        Haptic.Hold -> HapticFeedbackConstants.CONTEXT_CLICK
        Haptic.Confirm, Haptic.Success -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        Haptic.Delete -> HapticFeedbackConstants.CLOCK_TICK
        Haptic.Segment -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
    }

    private companion object {
        /** Gives the LRA actuator time to brake cleanly between rapid ticks during flings/drags. */
        const val MIN_SEGMENT_GAP_MS = 28L
        const val MIN_TAP_GAP_MS = 18L
    }
}

private fun Context.vibrator(): Vibrator? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }?.takeIf { it.hasVibrator() }

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}
