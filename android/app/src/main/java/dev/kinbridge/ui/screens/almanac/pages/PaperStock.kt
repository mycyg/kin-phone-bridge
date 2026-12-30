package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.glass.hair
import dev.kinbridge.ui.glass.livingGlassRim
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.withNumerals

/** The corner of a paper on the shelf, and that of a strip which hangs on a thread. */
internal val PaperCorner = 22.dp
internal val StripCorner = 12.dp

/** What stands under a name and is only there to be glanced at. */
internal val quiet: TextStyle @Composable get() = type.body.copy(fontSize = 13.sp, lineHeight = 20.sp)

/** A line of it. */
@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) {
    if (text.isNotEmpty()) Words(text, modifier, quiet.withNumerals(), glassColors.ink2, lines)
}

/** Written on lines: the words stand in the middle between two of them. */
internal fun TextStyle.onLines(line: TextUnit): TextStyle = copy(lineHeight = line, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))

internal val DiaryLine = 28.sp
internal val ReadingLine = 32.sp

/** How high a line of [style] stands. Where words are set larger it grows with its letters, not as a size of its own. */
internal fun Density.lineOf(style: TextStyle): Float = style.fontSize.toPx() * style.lineHeight.value / style.fontSize.value

/** Glass with the light on its edge, and [painted] in place of its tint. */
@Composable
internal fun Modifier.paintedPaper(corner: Dp = PaperCorner): Modifier =
    clip(RoundedCornerShape(corner)).livingGlassRim(glassColors, LocalRimAngle.current, corner)

/**
 * Ruled paper for words in [style], which begin [head] below the top. A sheet from an exercise book is
 * ruled above them too, and has its [margin] so far from the left.
 */
internal fun Modifier.ruled(colors: LivingGlassColors, style: TextStyle, margin: Dp? = null, head: Density.() -> Float = { 0f }): Modifier = drawBehind {
    val step = lineOf(style).coerceAtLeast(1f)
    val thin = 1.dp.toPx()
    var y = if (margin == null) head() + step else head() % step
    while (y <= size.height + thin) {
        drawRect(colors.hair, Offset(0f, y - thin), Size(size.width, thin))
        y += step
    }
    if (margin != null) drawRect(colors.lum.copy(alpha = 0.42f), Offset(margin.toPx(), 0f), Size(thin, size.height))
}

/** Something not decided yet: fine slanting lines over the glass. */
internal fun Modifier.hatched(colors: LivingGlassColors): Modifier = drawBehind {
    val step = 11.dp.toPx()
    val lean = size.height * 0.53f
    val ink = colors.spec.copy(alpha = 0.045f)
    var x = -lean
    while (x < size.width) {
        drawLine(ink, Offset(x + lean, 0f), Offset(x, size.height), 1.dp.toPx())
        x += step
    }
}

/** The body of an envelope: paler than glass one reads on. */
@Composable
internal fun Modifier.envelope(corner: Dp = PaperCorner): Modifier {
    val colors = glassColors
    return panel(corner).drawWithCache {
        val body = Brush.verticalGradient(listOf(mix(colors.lum, colors.spec, 0.62f).copy(alpha = 0.17f), mix(colors.lum, colors.spec, 0.50f).copy(alpha = 0.08f)))
        onDrawBehind { drawRect(body) }
    }
}

/** The flap of an envelope. [open] turns it up from its upper edge, 0 shut and 1 standing. */
@Composable
internal fun Flap(modifier: Modifier = Modifier, open: () -> Float = { 0f }) {
    val colors = glassColors
    Spacer(
        modifier
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 0f)
                cameraDistance = 16f * density
                rotationX = 172f * open()
            }
            .drawWithCache {
                val high = size.height
                val tip = Path().apply {
                    lineTo(size.width, 0f)
                    lineTo(size.width * 0.53f, high * 0.96f)
                    quadraticTo(size.width * 0.5f, high, size.width * 0.47f, high * 0.96f)
                    close()
                }
                val paper = Brush.verticalGradient(
                    listOf(mix(colors.lum, colors.spec, 0.60f).copy(alpha = 0.24f), mix(colors.lum, colors.spec, 0.40f).copy(alpha = 0.12f)),
                )
                val edge = colors.spec.copy(alpha = 0.32f)
                val body = colors.raised.copy(alpha = 0.34f)
                onDrawBehind {
                    // Its shade falls on the envelope only: the flap itself lets the light through.
                    clipPath(tip, ClipOp.Difference) {
                        for (i in 1..5) translate(top = i * 1.7.dp.toPx()) { drawPath(tip, colors.void, 0.075f) }
                        translate(top = 1.dp.toPx()) { drawPath(tip, edge) }
                    }
                    drawPath(tip, body)
                    drawPath(tip, paper)
                }
            },
    )
}

/** Where a strip of paper hangs from: the hole, and the thread that runs up through it. */
@Composable
internal fun ThreadHole(modifier: Modifier = Modifier, thread: Dp = 40.dp) {
    val colors = glassColors
    Spacer(
        modifier.size(10.dp).drawWithCache {
            val up = thread.toPx()
            val line = Brush.verticalGradient(listOf(colors.spec.copy(alpha = 0.10f), colors.spec.copy(alpha = 0.80f)), startY = size.height / 2f - up, endY = size.height / 2f)
            onDrawBehind {
                drawCircle(colors.void.copy(alpha = 0.42f))
                drawCircle(colors.hair, size.minDimension / 2f - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
                drawRect(line, Offset(size.width / 2f - 0.5.dp.toPx(), size.height / 2f - up), Size(1.dp.toPx(), up))
            }
        },
    )
}

/** A picture that loses itself in the paper towards its foot, beginning at the share [from] of its height, and with [head] also at its upper edge. */
internal fun Modifier.fadesIntoPaper(from: Float = 0.68f, head: Dp = 0.dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val foot = Brush.verticalGradient(from to Color.Black, 1f to Color.Transparent)
        val top = if (head > 0.dp) Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = head.toPx()) else null
        onDrawWithContent {
            drawContent()
            drawRect(foot, blendMode = BlendMode.DstIn)
            if (top != null) drawRect(top, blendMode = BlendMode.DstIn)
        }
    }
