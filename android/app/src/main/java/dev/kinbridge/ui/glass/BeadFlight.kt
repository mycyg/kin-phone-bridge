package dev.kinbridge.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.scene.FloatSource
import dev.kinbridge.ui.scene.GlassSceneState
import dev.kinbridge.ui.scene.SceneFrameClock
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.pow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** So close to home her picture covers the glass in the window exactly: only then may they change places. */
private const val Covers = 0.012f

/** The place is drawn on a surface of its own and is a little late. Her picture leaves after and stays before it. */
private const val SetsOutMs = 60L
private const val StaysMs = 100L

/** Where she is between the window on Presence, 0, and her place beside the dock, 1. She can turn round half way. */
@Stable
class BeadTrip internal constructor(isAway: Boolean) {
    private val way = Animatable(if (isAway) 1f else 0f, 0.002f)
    private val picture = Animatable(if (isAway) 1f else 0f)
    private val glass = Animatable(if (isAway) 0f else 1f)
    val share: Float get() = way.value

    /** She has arrived beside the dock. */
    val isBesideTheDock: Boolean get() = way.value > 0.995f

    /** How much of the large bead is there. */
    internal val atHome: Float get() = glass.value

    /** How much of the picture that travels in her stead is there. */
    internal val pictured: Float get() = picture.value

    internal suspend fun jump(isAway: Boolean) {
        way.snapTo(if (isAway) 1f else 0f)
        picture.snapTo(if (isAway) 1f else 0f)
        glass.snapTo(if (isAway) 0f else 1f)
    }

    internal suspend fun leave() = coroutineScope {
        launch { picture.animateTo(1f, tween(50)) }
        launch { glass.animateTo(0f, tween(70)) }
        if (way.value < Covers) delay(SetsOutMs)
        way.animateTo(1f, LivingMotion.Flight)
    }

    internal suspend fun comeHome() = coroutineScope {
        launch { way.animateTo(0f, Homewards) }
        snapshotFlow { way.value }.first { it < Covers }
        launch { glass.animateTo(1f, tween(60)) }
        delay(StaysMs)
        picture.animateTo(0f, tween(160))
    }

    private companion object {
        /** A little quicker than away: somebody is waiting for her. */
        val Homewards = LivingMotion.springOf(210f, 28f, 0.002f)
    }
}

/** [isAway]: a page is open, and she stands beside the dock. */
@Composable
fun rememberBeadTrip(isAway: Boolean, scene: GlassSceneState, clock: SceneFrameClock): BeadTrip {
    val trip = remember { BeadTrip(isAway) }
    val isReduced = LocalReducedMotion.current
    LaunchedEffect(isAway) {
        clock.hurry(900)
        if (isReduced || scene.beadHome == null) trip.jump(isAway) else if (isAway) trip.leave() else trip.comeHome()
    }
    DisposableEffect(scene) {
        scene.beadStrength = FloatSource { trip.atHome }
        scene.beadWords = FloatSource { 1f - trip.pictured }
        onDispose {
            scene.beadStrength = FloatSource { 1f }
            scene.beadWords = FloatSource { 1f }
        }
    }
    return trip
}

/** Her picture on its way between the two, over the page and under the dock. */
@Composable
fun BeadFlight(trip: BeadTrip, scene: GlassSceneState, modifier: Modifier = Modifier) {
    val colors = LivingGlassTheme.colors
    val painter = remember(colors) { SmallBeadPainter(colors) }
    val space = LocalShellSpace.current
    val density = LocalDensity.current.density
    Spacer(
        modifier.fillMaxSize().drawBehind {
            val home = scene.beadHome ?: return@drawBehind
            val share = trip.share.coerceAtLeast(0f)
            if (trip.pictured <= 0.003f || trip.isBesideTheDock) return@drawBehind
            inDp { width, height ->
                val away = berth(width.dp, height.dp, space)
                val large = home.radius / density
                val small = LivingGlassDimens.DockHeight.value * BeadInRing
                // She shrinks as something shrinks that one steps away from, and lies nearly on that line.
                val radius = large * (small / large).pow(share)
                val along = share * 0.55f + (large - radius) / (large - small) * 0.45f
                val x = home.x / density + (away.x - home.x / density) * along
                val y = home.y / density + (away.y - home.y / density) * along
                painter.bead(this, x, y, radius, scene.portrait, alpha = trip.pictured)
            }
        },
    )
}

/** The middle of her place beside the dock, in dp. */
internal fun berth(width: Dp, height: Dp, space: ShellSpace): Offset {
    val dock = minOf(width - space.edge * 2, ShellSpace.WidestDock)
    val half = LivingGlassDimens.DockHeight / 2
    return Offset((width / 2 + dock / 2 - half).value, (height - space.dockFoot - half).value)
}
