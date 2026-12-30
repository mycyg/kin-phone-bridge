package dev.kinbridge.ui.art

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** One in, one out, in seconds. */
private const val Breath = 2.8f

/**
 * A helper: a small ball of dark glass with its sign in it, in a fine ring. The ring is what is left
 * of the allowance. While [isBusy] the light inside is on, and it breathes. Its name has to stand
 * beside it, a sign says nothing to a listener.
 *
 * @param left what is left, 0..1; a full ring when nobody has measured it.
 * @param isOff switched off: hardly more than the glass.
 * @param rimAngleDeg the side the light comes from, as everywhere.
 */
@Composable
fun Face(
    sign: HelperSign, modifier: Modifier = Modifier, size: Dp = 28.dp,
    left: Float? = null, isBusy: Boolean = false, isOff: Boolean = false, rimAngleDeg: Float = LocalRimAngle.current,
) {
    val colors = LivingGlassTheme.colors
    val time = rememberArtTime(framesPerSecond = 24, pace = if (isBusy) 1f else 0f)
    val light = animateFloatAsState(if (isBusy) 1f else 0f, movesBy(LivingMotion.Lens), label = "light")
    val painter = remember(colors, sign, size, rimAngleDeg) { FacePainter(colors, sign, size.value, rimAngleDeg) }
    Box(modifier.size(size).clearAndSetSemantics { }, Alignment.Center) {
        Spacer(
            Modifier.matchParentSize().keepsTime(time).drawBehind {
                inDp { _, _ ->
                    val on = light.value.coerceIn(0f, 1f)
                    if (on > 0f) painter.halo(this, breathAt(time.seconds), on)
                    painter.glass(this)
                    painter.light(this, on)
                    painter.ring(this, left ?: 1f, if (isOff) 0.4f else 1f)
                    if (sign.brand != null) painter.sign(this, sign.brand, on, isOff)
                }
            },
        )
        if (sign.brand == null) Letter(sign.letter, size, if (isBusy) painter.dark else if (isOff) colors.ink3 else colors.ink)
    }
}

/** Someone she knows, or a group: the same letter in glass of that person's own colour. */
@Composable
fun PersonFace(letter: String, hue: Color, modifier: Modifier = Modifier, size: Dp = 34.dp, isGroup: Boolean = false) {
    val colors = LivingGlassTheme.colors
    Box(
        modifier.size(size).clearAndSetSemantics { }.drawWithCache {
            val painter = PersonPainter(colors, hue, size.value, isGroup)
            onDrawBehind { inDp { _, _ -> painter.paint(this) } }
        },
        Alignment.Center,
    ) { Letter(letter, size, colors.spec) }
}

@Composable
internal fun Letter(letter: String, size: Dp, colour: Color) {
    val density = LocalDensity.current
    val shade = LivingGlassTheme.colors.void.copy(alpha = 0.6f)
    val type = LivingGlassTheme.typography
    // The letter belongs to the glass it is cut in: it does not grow with the text around it.
    val height = with(density) { (size * 0.52f).toSp() }
    Text(
        letter, color = colour, maxLines = 1, softWrap = false,
        style = TextStyle(
            fontFamily = type.displayFamily, fontSize = height, lineHeight = height,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            shadow = Shadow(shade, Offset(0f, density.density), 3f * density.density),
        ),
    )
}

/** 0 breathed out, 1 breathed in. */
internal fun breathAt(seconds: Float): Float = 0.5f - 0.5f * cos(seconds / Breath * 2f * PI.toFloat())

internal class FacePainter(private val colors: LivingGlassColors, private val sign: HelperSign, private val side: Float, rimAngleDeg: Float) {
    private val radius = side / 2f
    private val middle = Offset(radius, radius)
    private val body = MovableLight.straight(0f to colors.lum.copy(alpha = 0.30f), 1f to colors.depth.copy(alpha = 0.24f)).also {
        val way = lightWay(rimAngleDeg)
        it.along(radius - way.x * radius, radius - way.y * radius, radius + way.x * radius, radius + way.y * radius)
    }
    private val well = MovableLight.round(
        0f to colors.void.copy(alpha = 0.60f), 0.34f to colors.void.copy(alpha = 0.60f),
        0.72f to colors.void.copy(alpha = 0f), 1f to colors.void.copy(alpha = 0f),
    ).around(side * 0.5f, side * 0.54f, side * 0.735f)
    private val shine = MovableLight.round(
        0f to colors.spec.copy(alpha = 0.34f), 0.40f to colors.spec.copy(alpha = 0f), 1f to colors.spec.copy(alpha = 0f),
    ).around(side * 0.32f, side * 0.22f, side * 1.035f)
    private val inside = insideOf(sign.light, colors)
    private val glint = MovableLight.round(0f to Color.White.copy(alpha = 0.80f), 0.70f to Color.White.copy(alpha = 0.10f), 1f to Color.White.copy(alpha = 0f))
    private val around = Glow(sign.light)
    private val line = Stroke(RingWidth)

    /** The sign in front of the light. */
    val dark: Color = mix(colors.void, sign.light, 0.14f)

    fun glass(scope: DrawScope) = with(scope) {
        drawCircle(body, radius, middle)
        drawCircle(well, radius, middle)
        drawCircle(shine, radius, middle)
    }

    /** The light inside, [on] of it: it grows from the middle and fills the ball. */
    fun light(scope: DrawScope, on: Float) = with(scope) {
        if (on <= 0f) return
        val reach = radius * (0.3f + 0.7f * on)
        drawCircle(inside.around(radius, radius + reach * 0.28f, reach * 1.62f), reach, middle, on)
        drawCircle(glint.around(side * 0.37f, side * 0.17f, side * 0.45f, side * 0.27f), radius, middle, on)
    }

    /** The fine ring: [left] of it in the helper's own colour, from the top and clockwise. */
    fun ring(scope: DrawScope, left: Float, strength: Float = 1f) = with(scope) {
        val inset = RingWidth / 2f
        val corner = Offset(inset, inset)
        val square = Size(side - RingWidth, side - RingWidth)
        drawArc(colors.spec.copy(alpha = 0.20f), -90f + left * 360f, (1f - left) * 360f, false, corner, square, strength, line)
        drawArc(sign.line, -90f, left * 360f, false, corner, square, strength, line)
    }

    fun sign(scope: DrawScope, brand: Brand, on: Float, isOff: Boolean) =
        scope.drawSign(brand, radius, radius, side * 0.54f, mix(if (isOff) colors.ink3 else colors.ink, dark, on))

    /** What gets out of the glass, more and less with each breath. It stays close: a lamp that is on, and no alarm. */
    fun halo(scope: DrawScope, breath: Float, on: Float) =
        scope.drawGlow(around, radius, radius, radius + 4f + 2f * breath, (0.30f + 0.30f * breath) * on)

    private companion object {
        const val RingWidth = 1.75f
    }
}

/** A light in glass: nearly white where it burns, darker towards the edge. */
internal fun insideOf(light: Color, colors: LivingGlassColors): MovableLight =
    MovableLight.round(0f to mix(Color.White, light, 0.66f), 0.45f to light, 1f to mix(colors.void, light, 0.75f))

/** The way the light goes, for an angle written as a style sheet writes it: 180 is straight down. */
internal fun lightWay(rimAngleDeg: Float): Offset {
    val angle = rimAngleDeg / 180f * PI.toFloat()
    return Offset(sin(angle), -cos(angle))
}

internal class PersonPainter(private val colors: LivingGlassColors, hue: Color, private val side: Float, isGroup: Boolean) {
    private val corner = if (isGroup) side * 11f / 34f else side / 2f
    private val shape = Path().apply {
        addRoundRect(RoundRect(0f, 0f, side, side, CornerRadius(corner)))
    }
    private val body = mix(colors.plane, hue, 0.54f)
    private val well = MovableLight.round(
        0f to colors.void.copy(alpha = 0.46f), 0.26f to colors.void.copy(alpha = 0.46f),
        0.68f to colors.void.copy(alpha = 0f), 1f to colors.void.copy(alpha = 0f),
    ).around(side / 2f, side / 2f, side * 0.707f)
    private val floor = fading(mix(colors.spec, hue, 0.60f)).around(side * 0.56f, side, side * 0.62f, side * 0.30f)
    private val shine = fading(colors.spec.copy(alpha = 0.62f)).around(side * 0.37f, side * 0.15f, side * 0.40f, side * 0.22f)
    private val shade = Glow(colors.void)
    private val rim = Stroke(1f)

    fun paint(scope: DrawScope) = with(scope) {
        drawGlow(shade, side / 2f, side / 2f + 3f, side * 0.62f, 0.45f)
        clipPath(shape) {
            val area = Size(side, side)
            drawRect(body, size = area)
            drawRect(well, size = area)
            drawRect(floor, size = area)
            drawRect(shine, size = area)
        }
        drawRoundRect(
            colors.spec.copy(alpha = 0.38f), Offset(0.5f, 0.5f), Size(side - 1f, side - 1f), CornerRadius(corner - 0.5f), rim,
        )
    }

    private fun fading(colour: Color) = MovableLight.round(0f to colour, 1f to colour.copy(alpha = 0f))
}
