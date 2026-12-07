package ir.thepoo7an.chand.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/**
 * Battery-aware motion for the two decorations that used to animate forever.
 *
 * The price screen stays on screen for minutes at a time, and a `rememberInfiniteTransition` never lets
 * the render thread idle: it asks the frame clock for a frame every 16 ms and re-runs the composition
 * that reads it, for as long as the screen is on — for a pulsing dot and a spinner that is invisible
 * whenever nothing is refreshing.
 *
 * Two rules come out of that:
 *
 * 1. **Respect the system switch.** Android's "remove animations" developer setting (and the equivalent
 *    accessibility toggle on several OEM skins) zeroes `ANIMATOR_DURATION_SCALE`. When it is zero the
 *    static value is painted and nothing is scheduled at all.
 * 2. **Step instead of sweep.** [rememberSteppedPulse] toggles a boolean on a slow period and lets a short
 *    `tween` fade between the two ends, so frames are requested only while the fade runs. On a 6 dp dot
 *    the difference is imperceptible; the cost drops from "every frame, forever" to "one short fade every
 *    few seconds".
 *
 * The policy is a pure function of a system setting so it can be unit-tested on the JVM (see
 * `MotionPolicyTest`).
 */
object MotionPolicy {

    /** `true` unless the platform reports that animations are switched off. */
    fun systemAnimationsEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) > 0f
    }.getOrDefault(true)
}

/**
 * Alpha of the "live" dot: holds at [lowAlpha], fades to [highAlpha], holds, fades back.
 *
 * @param holdMillis how long each end of the breath is held. This is the dominant saving, because the
 *   frame clock stays idle for this long between two fades.
 * @param fadeMillis length of the fade itself.
 */
@Composable
fun rememberSteppedPulse(
    lowAlpha: Float = 0.35f,
    highAlpha: Float = 1f,
    holdMillis: Long = 2_400L,
    fadeMillis: Int = 600
): Float {
    val context = LocalContext.current
    val enabled = remember(context) { MotionPolicy.systemAnimationsEnabled(context) }

    val bright by produceState(initialValue = false, enabled) {
        if (!enabled) return@produceState
        while (true) {
            delay(holdMillis)
            value = !value
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (bright) highAlpha else lowAlpha,
        animationSpec = tween(durationMillis = if (enabled) fadeMillis else 0, easing = LinearEasing),
        label = "stepped_pulse"
    )
    return if (enabled) alpha else lowAlpha
}
