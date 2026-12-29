package dev.kinbridge.ui.glass

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Small touches under the finger, API 29 to 35. Every effect is chosen once, when this is made, so
 * a detent during a drag costs a single call.
 *
 * The app's manifest must hold `android.permission.VIBRATE`. Without it, or without a vibrator, all
 * of these do nothing.
 */
@Stable
class LivingGlassHaptics(context: Context) {
    private val vibrator: Vibrator? = findVibrator(context)?.takeIf { it.hasVibrator() }

    private val tickEffect: VibrationEffect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
    private val clickEffect: VibrationEffect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
    private val heavyEffect: VibrationEffect =
        VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
    private val lowTickEffect: VibrationEffect = lowTickFor(vibrator) ?: tickEffect

    /** A choice moved one step. */
    fun tick() = play(tickEffect)

    /** Something was pressed or switched. */
    fun click() = play(clickEffect)

    /** A soft detent passing under the finger. Meant to be felt many times in a row. */
    fun lowTick() = play(lowTickEffect)

    /** Something with weight happened: an approval, a stop. */
    fun heavyClick() = play(heavyEffect)

    @SuppressLint("MissingPermission")
    private fun play(effect: VibrationEffect) {
        val target = vibrator ?: return
        try {
            // Played as touch feedback, so the person's own setting for that is respected.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Touch33.play(target, effect)
            } else {
                @Suppress("DEPRECATION")
                target.vibrate(effect, SONIFICATION)
            }
        } catch (noPermission: SecurityException) {
            // No VIBRATE permission in the manifest: stay silent rather than bring the page down.
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private object Touch33 {
        private val attributes: VibrationAttributes =
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

        @SuppressLint("MissingPermission")
        fun play(vibrator: Vibrator, effect: VibrationEffect) = vibrator.vibrate(effect, attributes)
    }

    private companion object {
        val SONIFICATION: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        fun findVibrator(context: Context): Vibrator? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

        /**
         * Compositions exist from API 30, but PRIMITIVE_LOW_TICK itself only from API 31, so API 30
         * plays the ordinary tick primitive at a low scale. Null when the motor can do neither.
         */
        fun lowTickFor(vibrator: Vibrator?): VibrationEffect? {
            if (vibrator == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                primitive(vibrator, VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.8f)
                    ?: primitive(vibrator, VibrationEffect.Composition.PRIMITIVE_TICK, 0.4f)
            } else {
                primitive(vibrator, VibrationEffect.Composition.PRIMITIVE_TICK, 0.4f)
            }
        }

        @RequiresApi(Build.VERSION_CODES.R)
        private fun primitive(vibrator: Vibrator, id: Int, scale: Float): VibrationEffect? =
            if (vibrator.areAllPrimitivesSupported(id)) {
                VibrationEffect.startComposition().addPrimitive(id, scale).compose()
            } else {
                null
            }
    }
}

@Composable
fun rememberLivingGlassHaptics(): LivingGlassHaptics {
    val context = LocalContext.current.applicationContext
    return remember(context) { LivingGlassHaptics(context) }
}
