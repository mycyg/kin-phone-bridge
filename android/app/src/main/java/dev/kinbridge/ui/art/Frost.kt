package dev.kinbridge.ui.art

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.Season
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ThawMs = 1650

/** Wiped this far, the rest goes by itself. */
private const val EnoughWiped = 0.34f

/**
 * How much of a sealed answer has thawed. One of these can drive several panes that lie side by side:
 * then the light passes over them as over one sheet of glass.
 */
@Stable
class FrostState internal constructor(private val scope: CoroutineScope, isOpen: Boolean) {
    /** 0 sealed, 1 clear. */
    var thawed: Float by mutableFloatStateOf(if (isOpen) 1f else 0f)
        private set
    private val heat = Chase(0f, scope, near = 0.01f) { }
    internal val warmth: Float get() = heat.value
    internal var finger by mutableStateOf(Offset.Zero)
        private set
    internal var isStill = false
    private var melting: Job? = null
    private var cooling: Job? = null

    val isOpen: Boolean get() = thawed >= 1f

    /** Lets the sun do it, from its own side. */
    fun thaw() {
        melting?.cancel()
        if (isStill) {
            thawed = 1f
            return
        }
        melting = scope.launch {
            animate(thawed, 1f, animationSpec = tween(((1f - thawed) * ThawMs).toInt(), easing = LinearEasing)) { value, _ -> thawed = value }
        }
    }

    /** A finger wipes it: [share] of the width since it began. */
    fun wipe(share: Float) {
        melting?.cancel()
        thawed = (abs(share) / 0.9f).coerceIn(0f, 0.985f)
    }

    /** The finger let go. Far enough, or quickly enough (dp in a second), the rest goes too; otherwise it freezes over again. */
    fun letGo(speed: Float) {
        if (thawed > EnoughWiped || abs(speed) > 520f) return thaw()
        melting?.cancel()
        melting = scope.launch { animate(thawed, 0f, animationSpec = LivingMotion.springOf(120f, 20f)) { value, _ -> thawed = value.coerceAtLeast(0f) } }
    }

    fun seal() {
        melting?.cancel()
        thawed = 0f
    }

    /** A warm finger near the glass: the frost thins under it and closes again. [at] in dp; call it while the finger moves. */
    fun warm(at: Offset) {
        if (isStill || isOpen) return
        finger = at
        heat.to(0.9f, Pull(90f, 19f))
        cooling?.cancel()
        cooling = scope.launch {
            delay(170)
            heat.to(0f, Pull(24f, 9.8f))
        }
    }
}

@Composable
fun rememberFrostState(isOpen: Boolean = false): FrostState {
    val scope = rememberCoroutineScope()
    val state = remember { FrostState(scope, isOpen) }
    state.isStill = LocalReducedMotion.current
    return state
}

/**
 * Frost on the inside of a pane: milk with the light of the place in it, and the shadow of writing
 * behind it. As it thaws, [content] comes through where the glass is clear. While it is sealed the
 * content is neither drawn nor told to a listener.
 *
 * @param season in winter real ice ferns grow in from the edges.
 * @param written how much of the answer is there yet, 0..1: so much writing shows through.
 * @param crown what stands above the frost, such as the name: the frost begins softly below it.
 * @param seed another number for every pane, so that no two freeze alike.
 * @param from how far from the left of its row this pane begins, and [across] how wide the row is, when
 *   several panes share one [state].
 */
@Composable
fun Frost(
    state: FrostState, season: Season, modifier: Modifier = Modifier, written: Float = 1f, crown: Dp = 0.dp,
    seed: Int = 1, from: Dp = 0.dp, across: Dp = Dp.Unspecified, rimAngleDeg: Float = LocalRimAngle.current,
    sealedWords: String = "封着的回答", content: @Composable BoxScope.() -> Unit,
) {
    val colors = LivingGlassTheme.colors
    val isSealed = state.thawed <= 0f
    Box(
        modifier
            .drawWithCache {
                val width = size.width / density
                val height = size.height / density
                val row = PaneInRow(from.value, if (across.isSpecified) across.value else width)
                val painter = FrostPainter(colors, season, width, height, row, crown.value, seed, rimAngleDeg, written, density)
                val whole = Rect(Offset.Zero, size)
                val plain = Paint()
                onDrawWithContent {
                    val thawed = state.thawed
                    if (thawed >= 1f) {
                        drawContent()
                        return@onDrawWithContent
                    }
                    val isMoving = thawed > 0f || state.warmth > 0.01f
                    if (isMoving) painter.melt(thawed, state.finger, state.warmth)
                    if (thawed > 0f) {
                        // The words come through where the glass is clear, and shine while it is still wet.
                        drawContext.canvas.saveLayer(whole, plain)
                        drawContent()
                        inDp { _, _ -> painter.reveal(this) }
                        drawContext.canvas.restore()
                    }
                    drawContext.canvas.saveLayer(whole, plain)
                    inDp { _, _ -> painter.frost(this, isMoving) }
                    drawContext.canvas.restore()
                }
            }
            .then(if (isSealed) Modifier.clearAndSetSemantics { contentDescription = sealedWords } else Modifier),
        content = content,
    )
}

/** The black and white grain of frozen glass, made once. */
private val grain: ImageBitmap by lazy {
    val dice = Dice(11)
    val pixels = IntArray(GrainSide * GrainSide) {
        val value = dice.next()
        ((abs(value - 0.5f) * 34f).toInt() shl 24) or if (value > 0.5f) 0xFFFFFF else 0
    }
    Bitmap.createBitmap(pixels, GrainSide, GrainSide, Bitmap.Config.ARGB_8888).asImageBitmap()
}
private const val GrainSide = 160

internal class FrostPainter(
    private val colors: LivingGlassColors, season: Season, private val width: Float, private val height: Float,
    private val row: PaneInRow, private val crown: Float, private val seed: Int, rimAngleDeg: Float, written: Float, density: Float,
) {
    private val way = lightWay(rimAngleDeg)
    private val field = ThawField(width, height, seed, way.x, way.y, row)
    private val clearPixels = IntArray(field.columns * field.rows)
    private val waterPixels = IntArray(field.columns * field.rows)
    private val clear = Bitmap.createBitmap(field.columns, field.rows, Bitmap.Config.ARGB_8888)
    private val water = Bitmap.createBitmap(field.columns, field.rows, Bitmap.Config.ARGB_8888)
    private val clearImage = clear.asImageBitmap()
    private val waterImage = water.asImageBitmap()
    private val spec = colors.spec.toArgb()

    /** Everything that stands still, in one picture. Twice as fine as a dp is fine enough for milk. */
    private val fineness = density.coerceAtMost(2f)
    private val milk = picture(width * fineness, height * fineness) { scale(fineness, Offset.Zero) { milk(season, written) } }

    fun melt(progress: Float, finger: Offset, warmth: Float) {
        // The frost is gone a little before the last words have settled.
        field.melt((progress * ThawMs / (ThawMs - 420f)).coerceAtMost(1f), finger.x, finger.y, warmth, spec, clearPixels, waterPixels)
        clear.setPixels(clearPixels, 0, field.columns, 0, 0, field.columns, field.rows)
        water.setPixels(waterPixels, 0, field.columns, 0, 0, field.columns, field.rows)
    }

    fun reveal(scope: DrawScope) = with(scope) {
        cells(clearImage, BlendMode.DstIn)
        cells(waterImage, BlendMode.SrcAtop, 4f)
    }

    fun frost(scope: DrawScope, isMoving: Boolean) = with(scope) {
        withTransform({ scale(1f / fineness, 1f / fineness, Offset.Zero) }) { drawImage(milk) }
        if (isMoving) {
            cells(clearImage, BlendMode.DstOut)
            cells(waterImage, BlendMode.Plus)
        }
    }

    private fun DrawScope.cells(image: ImageBitmap, mode: BlendMode, times: Float = 1f) = scale(FrostCell, Offset.Zero) {
        repeat(times.roundToInt()) { drawImage(image, blendMode = mode, filterQuality = FilterQuality.Low) }
    }

    private fun DrawScope.milk(season: Season, written: Float) {
        val middle = Offset(row.across / 2f - row.from, height / 2f)
        val reach = (abs(row.across * way.x) + abs(height * way.y)) / 2f
        val light = MovableLight.straight(
            0.00f to mix(colors.spec, colors.lum, 0.12f).copy(alpha = 0.78f),
            0.22f to mix(colors.spec, colors.lum, 0.34f).copy(alpha = 0.56f),
            0.62f to mix(colors.spec, colors.lum, 0.62f).copy(alpha = 0.36f),
            1.00f to mix(colors.lum, colors.depth, 0.50f).copy(alpha = 0.30f),
        ).along(middle.x - way.x * reach, middle.y - way.y * reach, middle.x + way.x * reach, middle.y + way.y * reach)
        val pane = Size(width, height)
        drawRect(light, size = pane)
        drawRect(ShaderBrush(ImageShader(grain, TileMode.Repeated, TileMode.Repeated)), size = pane, alpha = 0.55f)
        if (season == Season.WINTER) growFerns(width, height, seed) { x0, y0, x1, y1, wide, alpha ->
            drawLine(Color.White.copy(alpha = alpha * 0.62f), Offset(x0, y0), Offset(x1, y1), wide, StrokeCap.Round)
        }
        scale(Blur, Offset.Zero) { drawImage(writing(written), filterQuality = FilterQuality.Low) }
        val thin = MovableLight.straight(0f to Color.Transparent, 0.5f to Color.Black.copy(alpha = 0.72f), 1f to Color.Black)
            .along(0f, crown - 8f, 0f, crown + 46f)
        drawRect(thin, size = pane, blendMode = BlendMode.DstIn)
    }

    /** Lines of words as they look through frozen glass: painted small, so that they come out blurred. */
    private fun writing(written: Float): ImageBitmap = picture(width / Blur, height / Blur) {
        scale(1f / Blur, Offset.Zero) {
            val dice = Dice(seed + 40)
            val all = ceil((height - crown - 14f) / LineHeight).toInt()
            val lines = ceil(all * written.coerceIn(0f, 1f)).toInt()
            for (i in 0 until lines) {
                var x = Margin
                val short = if (i == lines - 1 && lines < all) 0.5f else 0.24f
                val end = width - Margin - dice.next() * width * short
                while (x < end - 8f) {
                    val word = (14f + dice.next() * 44f).coerceAtMost(end - x)
                    val dark = colors.void.copy(alpha = 0.50f + dice.next() * 0.16f)
                    drawRoundRect(dark, Offset(x, crown + 18f + i * LineHeight), Size(word, 10f), CornerRadius(4f))
                    x += word + 4.5f
                }
            }
        }
    }

    private fun picture(width: Float, height: Float, paint: DrawScope.() -> Unit): ImageBitmap {
        val image = ImageBitmap(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1))
        val area = Size(image.width.toFloat(), image.height.toFloat())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), area, paint)
        return image
    }

    private companion object {
        const val Blur = 6.5f
        const val LineHeight = 22f
        const val Margin = 12f
    }
}
