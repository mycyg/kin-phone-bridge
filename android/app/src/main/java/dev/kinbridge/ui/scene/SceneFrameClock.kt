// LocalLifecycleOwner moved to lifecycle-runtime-compose, which is not among this module's dependencies.
// The Compose UI name still works with the 2024.11.00 BOM.
@file:Suppress("DEPRECATION")

package dev.kinbridge.ui.scene

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Choreographer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LongState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.math.max
import kotlin.math.min

/** How often the scene is drawn while nobody touches it. */
enum class SceneCadence(val intervalNanos: Long) {
    /** Presence at rest: 30 frames a second. */
    PRESENCE(33_333_333L),

    /** A page one reads: 12 frames a second. */
    READING(83_333_333L),

    /** A still picture: once a second, and whenever something asks for a frame. */
    STILL(1_000_000_000L),
}

/**
 * Decides when the living scene draws. Between frames it sleeps instead of asking for every vsync and
 * throwing most of them away, so a still page costs nothing.
 *
 * Read [frameNanos] or [sceneSeconds] while drawing or in a graphics layer, never in composition.
 */
@Stable
class SceneFrameClock {
    private val scheduler = Choreographer.getInstance()
    private var deadline = 0L
    private var last = 0L
    private var queued = false
    internal fun interface FrameListener { fun frame(seconds: Float, time: Long) }
    internal var onFrame: FrameListener? = null
    internal var onPause: (() -> Unit)? = null
    private val callback = Choreographer.FrameCallback { frame ->
        queued = false
        if (onScreen) {
            val interval = intervalNanos(frame)
            if (frame + 500_000L >= deadline || interval == 0L) {
                publish(frame, last, interval)
                last = frame
                deadline = if (deadline == 0L || frame - deadline >= interval) frame + interval else deadline + interval
                onFrame?.frame(secondsState.floatValue, frame)
            }
            enqueue(((deadline - System.nanoTime()) / NANOS_PER_MS - 16L).coerceAtLeast(0L))
        }
    }
    private val frameState = mutableLongStateOf(0L)
    private val secondsState = mutableFloatStateOf(0f)

    private var cadenceState by mutableStateOf(SceneCadence.PRESENCE)
    private var reducedMotionState by mutableStateOf(false)
    private var thermalState by mutableIntStateOf(PowerManager.THERMAL_STATUS_NONE)
    private var isSlow by mutableStateOf(false)

    private var onScreen = false
    private var hurryUntilNanos = 0L
    private var seconds = 0.0
    private var lateness = 0
    private var slowSinceNanos = 0L

    /** The time of the last frame, on the clock of System.nanoTime. */
    val frameNanos: LongState get() = frameState

    /**
     * How long the scene has been moving. It never jumps: time in the background does not count, and
     * with reduced motion it stands still.
     */
    val sceneSeconds: FloatState get() = secondsState

    var cadence: SceneCadence
        get() = cadenceState
        set(value) {
            if (value == cadenceState) return
            cadenceState = value
            // The place goes out of focus, or comes back into it, and that has to be smooth.
            hurry(SETTLE_MS)
        }

    /** The person has turned animations off. The scene then changes only once a second or on request. */
    var isReducedMotion: Boolean
        get() = reducedMotionState
        internal set(value) {
            if (value == reducedMotionState) return
            reducedMotionState = value
            requestFrame()
        }

    /** One of PowerManager.THERMAL_STATUS_*. */
    var thermalStatus: Int
        get() = thermalState
        internal set(value) {
            if (value == thermalState) return
            thermalState = value
            requestFrame()
        }

    /** Hot, or steadily missing frames: whoever draws the scene should draw it smaller. */
    val isUnderPressure: Boolean
        get() = isSlow || thermalState >= PowerManager.THERMAL_STATUS_MODERATE

    /**
     * Draw at the display's own rate for [durationMs]: a finger is on the glass, or something is
     * travelling. A longer hurry already under way is kept. Main thread only.
     */
    fun hurry(durationMs: Long) {
        hurryUntilNanos = max(hurryUntilNanos, System.nanoTime() + durationMs * NANOS_PER_MS)
        requestFrame()
    }

    /** One frame as soon as possible, for a change that should not wait for the next beat. */
    fun requestFrame() {
        deadline = 0L
        if (queued) scheduler.removeFrameCallback(callback)
        queued = false
        if (onScreen) enqueue(0L)
    }

    private fun enqueue(delay: Long) {
        if (queued) return
        queued = true
        scheduler.postFrameCallbackDelayed(callback, delay)
    }

    internal fun setActive(active: Boolean) {
        if (active == onScreen) return
        onScreen = active
        last = 0L
        if (!active) onPause?.invoke()
        requestFrame()
    }

    /** The wait between two frames at [nowNanos]. Zero means every vsync. */
    internal fun intervalNanos(nowNanos: Long): Long {
        if (!reducedMotionState && nowNanos < hurryUntilNanos) {
            // A finger always wins, but not at the price of a phone too hot to hold.
            return if (thermalState >= PowerManager.THERMAL_STATUS_SEVERE) SceneCadence.PRESENCE.intervalNanos else 0L
        }
        val wanted = if (reducedMotionState) SceneCadence.STILL.intervalNanos else cadenceState.intervalNanos
        val cooling = when {
            thermalState >= PowerManager.THERMAL_STATUS_CRITICAL -> SceneCadence.STILL.intervalNanos
            thermalState >= PowerManager.THERMAL_STATUS_SEVERE -> SceneCadence.READING.intervalNanos
            thermalState >= PowerManager.THERMAL_STATUS_MODERATE -> WARM_INTERVAL_NANOS
            else -> 0L
        }
        return max(wanted, cooling)
    }

    private fun publish(frame: Long, previous: Long, interval: Long) {
        if (previous != 0L) {
            val elapsed = max(0L, frame - previous)
            if (onFrame == null) judge(frame, elapsed, interval)
            if (!reducedMotionState) {
                seconds += min(elapsed, max(interval, LONGEST_STEP_NANOS)) / 1e9
                if (seconds >= SECONDS_WRAP) seconds -= SECONDS_WRAP
                secondsState.floatValue = seconds.toFloat()
            }
        }
        frameState.longValue = frame
    }

    /** Counts frames that come late. Slow beats say nothing about load, so they are not judged. */
    internal fun renderCost(elapsed: Long, frame: Long) {
        if (elapsed > 0L) judge(frame, elapsed, intervalNanos(frame))
    }

    private fun judge(frame: Long, elapsed: Long, interval: Long) {
        if (interval >= SceneCadence.READING.intervalNanos) return
        val expected = if (interval == 0L) NATIVE_BUDGET_NANOS else interval
        lateness = if (elapsed > expected * 3L / 2L) min(lateness + 2, LATENESS_MAX) else max(lateness - 1, 0)
        if (!isSlow && lateness >= LATENESS_LIMIT) {
            isSlow = true
            slowSinceNanos = frame
        } else if (isSlow && lateness == 0 && frame - slowSinceNanos > SLOW_HOLD_NANOS) {
            isSlow = false
        }
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L

        const val SETTLE_MS = 700L

        /** 20 frames a second while the phone is warm. */
        const val WARM_INTERVAL_NANOS = 50_000_000L

        /** One frame at 60 Hz; a faster display is a bonus, not a debt. */
        const val NATIVE_BUDGET_NANOS = 16_666_667L

        /** After a hitch the scene moves on from where it was. */
        const val LONGEST_STEP_NANOS = 250_000_000L

        const val LATENESS_LIMIT = 24
        const val LATENESS_MAX = 40

        /** Once made smaller, the picture stays so for a while: changing back and forth would show. */
        const val SLOW_HOLD_NANOS = 10_000_000_000L

        /** Ten hours: beyond that a 32-bit float has too few digits left for smooth motion. */
        const val SECONDS_WRAP = 36_000.0
    }
}

/**
 * A [SceneFrameClock] that runs while this is on screen. It stops in the background, slows down when
 * the phone gets warm, and holds still when the person has turned animations off.
 */
@Composable
fun rememberSceneFrameClock(cadence: SceneCadence = SceneCadence.PRESENCE): SceneFrameClock {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val clock = remember { SceneFrameClock() }

    SideEffect { clock.cadence = cadence }

    DisposableEffect(clock, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> clock.setActive(true)
                Lifecycle.Event.ON_STOP -> clock.setActive(false)
                else -> Unit
            }
        }
        // A new observer is told about every state already reached, ON_START included.
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            clock.setActive(false)
        }
    }

    DisposableEffect(clock, context) {
        val stopThermal = watchThermalStatus(context, clock)
        val stopMotion = watchAnimatorScale(context, clock)
        onDispose {
            stopThermal()
            stopMotion()
        }
    }

    return clock
}

private fun watchThermalStatus(context: Context, clock: SceneFrameClock): () -> Unit {
    val power = context.getSystemService(PowerManager::class.java) ?: return {}
    val listener = PowerManager.OnThermalStatusChangedListener { status -> clock.thermalStatus = status }
    clock.thermalStatus = power.currentThermalStatus
    power.addThermalStatusListener(context.mainExecutor, listener)
    return { power.removeThermalStatusListener(listener) }
}

private fun watchAnimatorScale(context: Context, clock: SceneFrameClock): () -> Unit {
    val resolver = context.contentResolver
    fun read() {
        val scale = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        clock.isReducedMotion = scale == 0f
    }
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = read()
    }
    read()
    resolver.registerContentObserver(
        Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
        false,
        observer,
    )
    return { resolver.unregisterContentObserver(observer) }
}
