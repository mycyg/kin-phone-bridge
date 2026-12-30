package dev.kinbridge.ui.art

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/** What the light in a tube is doing: flowing, holding still for an answer, or lying low. */
enum class WaveMood(internal val pace: Float, internal val light: Float) {
    BUSY(1f, 1f),
    WAITING(0f, 1f),
    QUIET(0f, 0.55f),
}

/** The one large bar for the work that is running, or one of the small ones that stand together. */
enum class WaveKind(internal val scale: Float, internal val framesPerSecond: Int) {
    BAR(1f, 24),
    METER(0.62f, 20),
}

/** Where words stand on the light. The crest gives way behind them, so that they can always be read. */
@Stable
class WordsOnLight {
    private val lefts = FloatArray(Slots)
    private val widths = FloatArray(Slots)
    private var changes by mutableIntStateOf(0)

    /** For an element that is a direct child of the tube. [slot] is 0 or 1. */
    fun stand(slot: Int): Modifier = Modifier.onPlaced {
        val left = it.positionInParent().x
        val width = it.size.width.toFloat()
        if (lefts[slot] != left || widths[slot] != width) {
            lefts[slot] = left
            widths[slot] = width
            changes++
        }
    }

    internal fun left(slot: Int): Float = lefts[slot]

    internal fun width(slot: Int): Float = if (changes == 0) 0f else widths[slot]

    internal companion object {
        const val Slots = 2
    }
}

/**
 * Light in a tube of glass. With a [value] (0..1) it ends there in a crest. Without one it is a long
 * soft light that flows by and has no edge anywhere, so that nobody reads a number into it. It fills
 * the space it is given; the tube around it clips.
 *
 * @param phase 0, 1, 2 for tubes that stand together, so that they do not swing alike.
 */
@Composable
fun WaveFill(
    value: Float?,
    modifier: Modifier = Modifier,
    mood: WaveMood = WaveMood.BUSY,
    kind: WaveKind = WaveKind.BAR,
    phase: Int = 0,
    words: WordsOnLight? = null,
) {
    val colors = LivingGlassTheme.colors
    val reduced = LocalReducedMotion.current
    val time = rememberArtTime(kind.framesPerSecond, mood.pace)
    val level = remember { Animatable(value?.coerceIn(0f, 1f) ?: 0f, 0.0006f) }
    val measured = remember { Animatable(if (value == null) 0f else 1f, 0.004f) }
    val light = animateFloatAsState(
        if (value == null && mood == WaveMood.QUIET) 0f else mood.light,
        if (reduced) LivingMotion.hush() else Fade,
        label = "light",
    )
    LaunchedEffect(value == null, reduced) {
        measured.animateTo(if (value == null) 0f else 1f, if (reduced) LivingMotion.hush() else Fade)
    }
    LaunchedEffect(value, reduced) {
        val goal = value?.coerceIn(0f, 1f) ?: return@LaunchedEffect
        // Where nothing was before, it rises from the ground instead of sliding over from an old value.
        if (measured.value < 0.02f) level.snapTo(0f)
        level.animateTo(goal, if (reduced) LivingMotion.hush() else Level)
    }
    val painter = remember(colors, kind) { WavePainter(colors, kind) }
    Spacer(
        modifier
            .keepsTime(time)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawBehind {
                painter.paint(
                    this, level.value, level.velocity, measured.value, light.value,
                    time.seconds + phase * 7f, phase * 2.1f, words,
                )
            },
    )
}

private val Level = LivingMotion.springOf(64f, 14f, 0.0006f)
private val Fade = LivingMotion.springOf(40f, 13f, 0.004f)
private const val Turn = 2f * PI.toFloat()

/** How far the edge of the light stands before or behind its value at height [y], in dp. */
internal fun crestOffset(y: Float, time: Float, scale: Float, turn: Float): Float =
    sin(y * 0.1f / scale + time * 0.9f + turn) * 8f + sin(y * 0.048f / scale - time * 0.6f + 1.3f + turn * 1.7f) * 12f

internal class WavePainter(colors: LivingGlassColors, kind: WaveKind) {
    private val scale = kind.scale
    private val isSmall = scale < 1f
    private val depth = colors.depth
    private val lum = colors.lum
    private val spec = colors.spec
    private val body = Path()
    private val line = Path()
    private val fill = MovableLight.straight(
        0.00f to depth.copy(alpha = if (isSmall) 0.22f else 0.30f),
        // Quiet where the words stand.
        0.44f to mix(depth, lum, 0.26f).copy(alpha = if (isSmall) 0.23f else 0.26f),
        0.62f to mix(depth, lum, 0.55f).copy(alpha = if (isSmall) 0.28f else 0.31f),
        0.90f to lum.copy(alpha = 0.72f),
        1.00f to spec.copy(alpha = 0.95f),
    )
    private val fineLine = Stroke(if (isSmall) 0.8f else 1f)
    private val fineLines = if (isSmall) 3 else 5
    private val halo = Stroke(18f * scale)
    private val shine = Stroke(8f * scale)
    private val edge = Stroke(2f)

    private val ground = mix(depth, lum, 0.26f)
    private val swells = arrayOf(swell(mix(depth, lum, 0.7f)), swell(mix(lum, spec, 0.35f)))
    private val ribbonWidths = floatArrayOf(26f, 15f, 7f, 1.2f)
    private val ribbonLights = floatArrayOf(0.07f, 0.08f, 0.10f, 0.34f)
    private val ribbonStrokes = Array(ribbonWidths.size) {
        Stroke(ribbonWidths[it] * maxOf(0.7f, scale), cap = StrokeCap.Round)
    }
    private val rising = MovableLight.straight(0f to Color.Transparent, 1f to Color.Black)

    fun paint(
        scope: DrawScope, level: Float, velocity: Float, measured: Float, light: Float,
        time: Float, turn: Float, words: WordsOnLight?,
    ) = with(scope) {
        if (light <= 0.003f) return@with
        val screen = density
        inDp { width, height ->
            if (measured < 0.997f) flow(width, height, time, light * (1f - measured))
            if (measured > 0.003f) {
                crest(width * level, height, velocity, time, turn, light * measured)
                if (words != null) for (slot in 0 until WordsOnLight.Slots) {
                    val wide = words.width(slot) / screen
                    if (wide > 0f) giveWay(width * level, words.left(slot) / screen, wide, height, measured)
                }
            }
        }
    }

    private fun DrawScope.crest(at: Float, height: Float, velocity: Float, time: Float, turn: Float, light: Float) {
        // Pushed along, it swings a little more.
        val swing = scale * (1f + min(0.5f, abs(velocity) * 0.6f))
        line.rewind()
        body.rewind()
        body.moveTo(0f, 0f)
        var y = -2f
        while (y <= height + 2f) {
            val x = at + crestOffset(y, time, scale, turn) * swing
            if (y < 0f) line.moveTo(x, y) else {
                line.lineTo(x, y)
                body.lineTo(x, y)
            }
            y += 2f
        }
        body.lineTo(0f, height)
        body.close()
        drawPath(body, fill.along(0f, 0f, maxOf(1f, at + 18f * scale), 0f), light)
        for (i in fineLines downTo 1) {
            translate(left = -i * 12f * scale) {
                drawPath(line, spec.copy(alpha = (0.36f - i * 0.055f) * light), style = fineLine)
            }
        }
        drawPath(line, spec.copy(alpha = 0.10f * light), style = halo, blendMode = BlendMode.Plus)
        drawPath(line, spec.copy(alpha = 0.22f * light), style = shine, blendMode = BlendMode.Plus)
        drawPath(line, spec.copy(alpha = 0.95f * light), style = edge, blendMode = BlendMode.Plus)
    }

    /** Brighter and darker stretches longer than the tube pass at two speeds: never an end, never a middle. */
    private fun DrawScope.flow(width: Float, height: Float, time: Float, light: Float) {
        val tube = Size(width, height)
        drawRect(ground.copy(alpha = 0.22f * light), size = tube)
        val slow = width / 0.62f
        val quick = width / 1.13f
        val slowStart = (time * 0.055f % 1f) * slow
        val quickStart = -((time * 0.031f + 0.27f) % 1f) * quick
        drawRect(swells[0].along(slowStart, 0f, slowStart + slow, 0f), size = tube, alpha = 0.30f * light)
        drawRect(
            swells[0].along(quickStart, 0f, quickStart + quick, 0f), size = tube, alpha = 0.17f * light,
            blendMode = BlendMode.Plus,
        )
        ribbon(width, height, 0.64f, 0.20f, time * 0.42f, time, slowStart, slow, light)
        ribbon(width, height, 0.38f, 0.16f, time * -0.31f + 2.4f, time, slowStart + slow * 0.4f, slow, light)
    }

    private fun DrawScope.ribbon(
        width: Float, height: Float, rise: Float, amount: Float, turn: Float, time: Float,
        start: Float, period: Float, light: Float,
    ) {
        line.rewind()
        for (i in 0..40) {
            val u = i / 40f
            val y = height * (rise + amount * sin(u * 4.1f + turn) * (0.7f + 0.3f * sin(u * 2.3f - time * 0.21f + turn)))
            if (i == 0) line.moveTo(0f, y) else line.lineTo(u * width, y)
        }
        val along = swells[1].along(start, 0f, start + period, 0f)
        for (i in ribbonWidths.indices) {
            drawPath(line, along, ribbonLights[i] * light, ribbonStrokes[i], blendMode = BlendMode.Plus)
        }
    }

    private fun DrawScope.giveWay(at: Float, left: Float, wide: Float, height: Float, measured: Float) {
        val reach = 34f * scale
        val inside = min(at - (left - reach), left + wide + reach - at)
        val share = 0.62f * measured * (inside / reach).coerceIn(0f, 1f)
        if (share <= 0.003f) return
        val soft = Size(reach, height)
        val end = left + wide
        drawRect(rising.along(left - reach, 0f, left, 0f), Offset(left - reach, 0f), soft, share, blendMode = BlendMode.DstOut)
        drawRect(Color.Black, Offset(left, 0f), Size(wide, height), share, blendMode = BlendMode.DstOut)
        drawRect(rising.along(end + reach, 0f, end, 0f), Offset(end, 0f), soft, share, blendMode = BlendMode.DstOut)
    }

    private companion object {
        /** One wave of brightness that joins up with the next. */
        fun swell(colour: Color): MovableLight = MovableLight.straight(
            stops = Array(13) {
                val share = 0.5f + 0.5f * sin(Turn * it / 12f)
                it / 12f to colour.copy(alpha = share * share)
            },
            tileMode = TileMode.Repeated,
        )
    }
}
