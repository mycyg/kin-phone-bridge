package dev.kinbridge.ui.art

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * What is still to go until something begins, as a ring that empties, with the number and its one unit
 * in the middle.
 *
 * @param left the share of the hour (or of the day) that is left, 0..1.
 */
@Composable
fun CountDial(left: Float, figure: String, unit: String, modifier: Modifier = Modifier, size: Dp = 126.dp) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val part by animateFloatAsState(left.coerceIn(0f, 1f), movesBy(LivingMotion.Sheet), label = "left")
    val painter = remember(colors) { DialPainter(colors) }
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = "还有 $figure $unit" }, Alignment.Center) {
        Spacer(
            Modifier
                .matchParentSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawBehind { painter.paint(this, part) },
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(figure, style = type.numeralL.copy(fontSize = 38.sp, lineHeight = 38.sp), color = colors.spec, maxLines = 1)
            Text(unit, style = type.small, color = mix(colors.void, colors.spec, 0.86f), maxLines = 1)
        }
    }
}

internal class DialPainter(private val colors: LivingGlassColors) {
    private val spec = colors.spec
    private val light = MovableLight.straight(0f to spec, 0.5f to colors.lum, 1f to colors.depth)
    private val glow = Glow(spec)
    private val track = Stroke(2f)
    private val widths = arrayOf(Stroke(14f, cap = StrokeCap.Round), Stroke(7f, cap = StrokeCap.Round), Stroke(2.4f, cap = StrokeCap.Round))
    private val lights = floatArrayOf(0.1f, 0.2f, 1f)

    fun paint(scope: DrawScope, part: Float) = with(scope) {
        inDp { side, _ ->
            val middle = side / 2f
            val radius = side * 0.37f
            for (i in 0 until 60) {
                val angle = (i / 60f * 2f - 0.5f) * PI.toFloat()
                val reach = side * if (i % 5 == 0) 0.468f else 0.452f
                drawLine(
                    spec.copy(alpha = if (i / 60f <= part) 0.62f else 0.2f),
                    Offset(middle + cos(angle) * side * 0.435f, middle + sin(angle) * side * 0.435f),
                    Offset(middle + cos(angle) * reach, middle + sin(angle) * reach),
                    1f, StrokeCap.Round,
                )
            }
            drawCircle(spec.copy(alpha = 0.1f), radius, Offset(middle, middle), style = track)
            val corner = Offset(middle - radius, middle - radius)
            val square = Size(radius * 2f, radius * 2f)
            val fall = light.along(0f, middle - radius, 0f, middle + radius)
            for (i in widths.indices) {
                drawArc(fall, -90f, part * 360f, false, corner, square, lights[i], widths[i], blendMode = BlendMode.Plus)
            }
            val end = (part * 2f - 0.5f) * PI.toFloat()
            val x = middle + cos(end) * radius
            val y = middle + sin(end) * radius
            drawGlow(glow, x, y, 17f, 0.8f, BlendMode.Plus)
            drawCircle(Color.White, 3.6f, Offset(x, y))
        }
    }
}
