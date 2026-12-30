package dev.kinbridge.ui.glass

import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/** How far above and below the upper edge of the dock words lose themselves. */
private val DissolveAbove = 34.dp
private val DissolveWithin = 12.dp

/**
 * Words that run towards the dock go out of focus and are gone before they pass under it.
 *
 * @param top the upper edge of the dock from below.
 * @param held 0..1, read while drawing: how far a pane lies over the page that ends above the dock by itself. Then nothing has to go.
 */
fun Modifier.dissolvesUnder(top: Dp, held: () -> Float = { 0f }): Modifier =
    drawWithCache { dissolve(size.height - top.toPx() - DissolveAbove.toPx(), size.height - top.toPx() + DissolveWithin.toPx(), held) }

private fun CacheDrawScope.dissolve(from: Float, to: Float, held: () -> Float): DrawResult {
    val words = obtainGraphicsLayer()
    val sharp = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
    val goes = Brush.verticalGradient(0f to Color.Black, 0.36f to Color.Black.copy(alpha = 0.72f), 1f to Color.Transparent, startY = from, endY = from + (to - from) * 0.72f)
    val strip = IntSize(size.width.roundToInt().coerceAtLeast(1), max(1f, to - from).roundToInt())
    val canSoften = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val blurred = if (canSoften) obtainGraphicsLayer().apply { renderEffect = BlurEffect(5.dp.toPx(), 5.dp.toPx(), TileMode.Decal) } else null
    val soft = if (canSoften) obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen } else null
    val passes = Brush.verticalGradient(
        0f to Color.Transparent, 0.42f to Color.Black.copy(alpha = 0.62f), 1f to Color.Transparent, startY = 0f, endY = strip.height.toFloat(),
    )
    val whole = obtainGraphicsLayer()
    return onDrawWithContent {
        val stays = held().coerceIn(0f, 1f)
        if (stays > 0.99f) return@onDrawWithContent drawContent()
        words.record { this@onDrawWithContent.drawContent() }
        sharp.record {
            drawLayer(words)
            drawRect(goes, blendMode = BlendMode.DstIn)
        }
        drawLayer(sharp)
        if (stays > 0.01f) {
            whole.record { drawLayer(words) }
            whole.alpha = stays
            clipRect(top = from) { drawLayer(whole) }
        }
        if (blurred != null && soft != null && stays < 0.5f) {
            blurred.record(size = strip) { translate(top = -from) { drawLayer(words) } }
            soft.record(size = strip) {
                drawLayer(blurred)
                drawRect(passes, size = Size(strip.width.toFloat(), strip.height.toFloat()), blendMode = BlendMode.DstIn)
            }
            translate(top = from) { drawLayer(soft) }
        }
    }
}

/**
 * Whatever lies behind an open sheet goes out of focus and steps back a little. [depth] is 0..1 and read
 * while drawing. With glass in it that is cut from the place, leave [shrinks] false: that glass stays
 * where it is.
 */
fun Modifier.stepsBack(depth: () -> Float, shrinks: Boolean = false): Modifier = graphicsLayer {
    val far = depth().coerceIn(0f, 1f)
    val scale = if (shrinks) 1f - 0.04f * far else 1f
    scaleX = scale
    scaleY = scale
    alpha = 1f - 0.40f * far
    renderEffect = if (far > 0.02f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        BlurEffect(14.dp.toPx() * far, 14.dp.toPx() * far, TileMode.Decal)
    } else {
        null
    }
}

/** How far from its end what scrolls begins to fade. */
private val EdgeFade = 24.dp

/** Lines that run towards the end of what scrolls fade there, the more the further there is to go. [below]: at the lower end too. */
fun Modifier.fadesAtItsEnds(scroll: ScrollState, reach: Dp = EdgeFade, below: Boolean = true): Modifier =
    fades(reach, isUpright = true, before = { scroll.value.toFloat() }, after = { if (below) (scroll.maxValue - scroll.value).toFloat() else 0f })

/** The same for a list, also for one that begins at the bottom. */
fun Modifier.fadesAtItsEnds(list: LazyListState, reach: Dp = EdgeFade, below: Boolean = true): Modifier {
    val towardsFirst = { if (list.firstVisibleItemIndex > 0) FarAway else list.firstVisibleItemScrollOffset.toFloat() }
    val towardsLast = { if (list.canScrollForward) FarAway else 0f }
    return fades(
        reach, isUpright = true,
        before = { if (list.layoutInfo.reverseLayout) towardsLast() else towardsFirst() },
        after = { if (!below) 0f else if (list.layoutInfo.reverseLayout) towardsFirst() else towardsLast() },
    )
}

/** The same for a row that can be drawn sideways. */
fun Modifier.fadesAtItsSides(scroll: ScrollState, reach: Dp = EdgeFade): Modifier =
    fades(reach, isUpright = false, before = { scroll.value.toFloat() }, after = { (scroll.maxValue - scroll.value).toFloat() })

private const val FarAway = 1e6f

/** [before] and [after] tell how many px there are still to go in each direction. */
private fun Modifier.fades(reach: Dp, isUpright: Boolean, before: () -> Float, after: () -> Float): Modifier = drawWithCache {
    val far = reach.toPx()
    val goes = listOf(Color.Black, Color.Transparent)
    val end = if (isUpright) size.height else size.width
    val strip = if (isUpright) Size(size.width, far) else Size(far, size.height)
    val last = if (isUpright) Offset(0f, end - far) else Offset(end - far, 0f)
    val first = if (isUpright) Brush.verticalGradient(goes, startY = 0f, endY = far) else Brush.horizontalGradient(goes, startX = 0f, endX = far)
    val final = if (isUpright) Brush.verticalGradient(goes, startY = end, endY = end - far) else Brush.horizontalGradient(goes, startX = end, endX = end - far)
    val whole = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
    onDrawWithContent {
        val hiddenBefore = (before() / far).coerceIn(0f, 1f)
        val hiddenAfter = (after() / far).coerceIn(0f, 1f)
        if (hiddenBefore == 0f && hiddenAfter == 0f) {
            drawContent()
            return@onDrawWithContent
        }
        whole.record {
            this@onDrawWithContent.drawContent()
            if (hiddenBefore > 0f) drawRect(first, Offset.Zero, strip, hiddenBefore, blendMode = BlendMode.DstOut)
            if (hiddenAfter > 0f) drawRect(final, last, strip, hiddenAfter, blendMode = BlendMode.DstOut)
        }
        drawLayer(whole)
    }
}
