package dev.kinbridge.ui.glass

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.art.smoothBetween
import dev.kinbridge.ui.scene.FloatSource
import dev.kinbridge.ui.scene.GlassBody
import dev.kinbridge.ui.scene.GlassSceneState
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.scene.glassPane
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.WeatherVector
import dev.kinbridge.ui.theme.SurfaceMode
import kotlin.math.roundToInt

/**
 * Where the shell stands, so that a page can run under it and still leave its last line in the clear.
 *
 * @property head from the upper edge of the screen to where words may begin.
 * @property dockFoot from the lower edge of the screen to the dock.
 */
@Immutable
data class ShellSpace(val head: Dp = 0.dp, val dockFoot: Dp = 14.dp) {
    /** From the side of the screen to the glass. */
    val edge: Dp get() = 14.dp

    val dockTop: Dp get() = dockFoot + LivingGlassDimens.DockHeight

    /** Where the field stands on Presence. */
    val fieldFoot: Dp get() = dockTop + 8.dp

    /** What a page keeps free below: use it as the content padding of whatever scrolls. */
    val foot: Dp get() = dockTop + 24.dp

    /** The same on Presence, where the field stands on the dock. */
    val fieldTop: Dp get() = fieldFoot + LivingGlassDimens.DockHeight

    companion object {
        /** On a tablet the dock stays as wide as two thumbs reach. */
        val WidestDock: Dp = 474.dp
    }
}

val LocalShellSpace: ProvidableCompositionLocal<ShellSpace> = staticCompositionLocalOf { ShellSpace() }

/** Where the light comes from at this hour, as an angle for the rims of all glass: 180 runs from top to bottom. */
val LocalRimAngle: ProvidableCompositionLocal<Float> = compositionLocalOf { DefaultRimAngleDeg }

/**
 * The place outside as it is now: what the painted parts need to know of it.
 *
 * @property daylight 0 at night, 1 by day, in steps so small that nobody sees them.
 * @property isKnown whether somebody has said where it lies; if not, no hour is named for the sun and the moon.
 */
@Immutable
data class PlaceNow(val scene: SceneId, val weather: WeatherVector? = null, val daylight: Float = 1f, val isKnown: Boolean = true) {
    val season: Season get() = scene.season
}

/** How light it is when the sun stands [altDeg] over the horizon, in twenty steps. */
internal fun daylightAt(altDeg: Double): Float = (smoothBetween(-9f, 6f, altDeg.toFloat()) * 20f).roundToInt() / 20f

val LocalPlaceNow: ProvidableCompositionLocal<PlaceNow> = compositionLocalOf { PlaceNow(SceneId.SUMMER_1) }

/** What the shell and the pages tell each other. */
@Stable
class ShellState {
    /**
     * How far the conversation is open over the page, 0..1. Whoever moves it writes this while it moves:
     * the page steps back by it, and the dock goes.
     */
    var talk: Float by mutableFloatStateOf(0f)

    /** How far a pane lies over the page that ends above the dock by itself, 0..1. Whoever moves it writes this while it moves. */
    var pane: Float by mutableFloatStateOf(0f)

    /** Somebody asked for a new task from outside the Studio. The Studio takes the wish back when it opens one. */
    var wantsNewTask: Boolean by mutableStateOf(false)
}

val LocalShellState: ProvidableCompositionLocal<ShellState> = staticCompositionLocalOf { ShellState() }

/** How much is there of whatever is cut out of the place around here, 0..1. See [Fades]. */
internal val LocalGlassShare: ProvidableCompositionLocal<() -> Float> = staticCompositionLocalOf { { 1f } }

/** Whatever is in here comes and goes as one, with its glass. [share] is 0..1 and read while drawing. */
@Composable
fun Fades(share: () -> Float, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val around = LocalGlassShare.current
    val all = remember(share, around) { { share() * around() } }
    Box(modifier.graphicsLayer { alpha = share().coerceIn(0f, 1f) }) { CompositionLocalProvider(LocalGlassShare provides all) { content() } }
}

/** Her place, for whatever is cut out of it. Null in a preview or a test. */
val LocalGlassScene: ProvidableCompositionLocal<GlassSceneState?> = staticCompositionLocalOf { null }

/** What the phone keeps for itself at the sides: its keys and the camera, when it lies on its side. */
@Composable
internal fun shellSides(): WindowInsets = WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun rememberShellSpace(): ShellSpace {
    val head = WindowInsets.statusBars.union(WindowInsets.displayCutout).asPaddingValues().calculateTopPadding()
    val bar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val keys = WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding()
    return remember(head, bar, keys) { ShellSpace(head, dockFoot(bar, keys)) }
}

/** The dock may dip a little into the strip of a gesture bar, but never into the [keys] of the system. */
internal fun dockFoot(bar: Dp, keys: Dp): Dp = if (keys > 0.dp) keys + 8.dp else (bar - 6.dp).coerceAtLeast(14.dp)

/**
 * Glass that is cut out of the place itself: it bends and softens what lies behind it. Where the phone
 * cannot do that it is a pane like the others.
 *
 * @param strength how much of it is there, 0..1; read for every frame of the place.
 */
@Composable
fun Modifier.placeGlass(
    cornerRadius: Dp, body: GlassBody = GlassBody.Card, rimAngleDeg: Float = LocalRimAngle.current, strength: FloatSource = Whole,
): Modifier {
    val scene = LocalGlassScene.current
    val mode = LivingGlassTheme.surfaceMode
    val around = LocalGlassShare.current
    val shown = remember(strength, around) { FloatSource { strength.get() * around() } }
    if (scene != null && scene.isShaderRefracting && mode != SurfaceMode.SOLID) return glassPane(scene, cornerRadius, body, shown)
    return livingGlassSurface(LivingGlassTheme.colors, mode, rimAngleDeg, cornerRadius, body.density > GlassBody.Card.density)
}

private val Whole = FloatSource { 1f }

/**
 * Over a page, glass cut from the place is given a body and an edge of its own: what lies behind it
 * there is out of focus anyway. [share] is 0..1 and read while drawing, [density] what it comes to.
 */
@Composable
internal fun Modifier.standsOverAPage(cornerRadius: Dp, density: Float = 0.50f, share: () -> Float): Modifier {
    val colors = LivingGlassTheme.colors
    val rimAngleDeg = LocalRimAngle.current
    val scene = LocalGlassScene.current
    if (scene == null || !scene.isShaderRefracting || LivingGlassTheme.surfaceMode == SurfaceMode.SOLID) return this
    return drawWithCache {
        val round = CornerRadius(insetRadius(cornerRadius.toPx(), size, 0f))
        val line = EdgeLine(size, cornerRadius.toPx(), 1.dp.toPx())
        val rim = rimBrush(colors, rimAngleDeg, size)
        val body = mix(colors.plane, colors.void, 0.18f)
        onDrawBehind {
            val shown = share().coerceIn(0f, 1f)
            if (shown <= 0.01f) return@onDrawBehind
            drawRoundRect(body, cornerRadius = round, alpha = density * shown)
            line.draw(this, rim, shown)
        }
    }
}

/**
 * The glass of a pane that comes from below: it takes the place out of focus behind it, and keeps
 * enough of its colour that one reads on it without trouble.
 */
@Composable
internal fun Modifier.risingGlass(cornerRadius: Dp, strength: FloatSource = Whole): Modifier {
    val colors = LivingGlassTheme.colors
    val rimAngleDeg = LocalRimAngle.current
    val mode = LivingGlassTheme.surfaceMode
    val scene = LocalGlassScene.current
    val isCut = scene != null && scene.isShaderRefracting && mode != SurfaceMode.SOLID
    val body = mix(colors.depth, colors.plane, 0.82f)
    val fill = when {
        mode == SurfaceMode.SOLID -> colors.opaqueSheetColor()
        !isCut || Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> body.copy(alpha = 0.94f)
        mode == SurfaceMode.FROSTED -> body.copy(alpha = 0.80f)
        else -> body.copy(alpha = 0.66f)
    }
    val shape = RoundedCornerShape(cornerRadius)
    val around = LocalGlassShare.current
    val shown = remember(strength, around) { FloatSource { strength.get() * around() } }
    return then(if (isCut) Modifier.glassPane(scene, cornerRadius, GlassBody.Veil, shown) else Modifier)
        .clip(shape)
        .glassFill(colors, fill, rimAngleDeg)
        .then(if (isCut) Modifier.denserAtTheTop(body) else Modifier)
        .livingGlassRim(colors, rimAngleDeg, cornerRadius)
}

/** Makes up for the veil in the place, which is still thin there. */
private fun Modifier.denserAtTheTop(body: Color): Modifier = drawWithCache {
    val far = GlassBody.VeilEdge.toPx().coerceAtMost(size.height)
    val dense = Brush.verticalGradient(0f to body.copy(alpha = 0.62f), 0.4f to body.copy(alpha = 0.40f), 1f to body.copy(alpha = 0f), endY = far)
    onDrawBehind { drawRect(dense, size = Size(size.width, far)) }
}

/** The glass of a short message: dense enough to be read over anything. */
@Composable
internal fun Modifier.messageGlass(cornerRadius: Dp): Modifier {
    val colors = LivingGlassTheme.colors
    val rimAngleDeg = LocalRimAngle.current
    val fill = if (LivingGlassTheme.surfaceMode == SurfaceMode.SOLID) colors.opaqueSheetColor() else mix(colors.plane, colors.depth, 0.14f).copy(alpha = 0.90f)
    return clip(RoundedCornerShape(cornerRadius)).glassFill(colors, fill, rimAngleDeg).livingGlassRim(colors, rimAngleDeg, cornerRadius)
}
