package dev.kinbridge.ui.art

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/** How the inner edge of the lit part runs: half its width in radii, and whether it bulges to the right. */
internal data class MoonEdge(val halfWidth: Float, val bulgesRight: Boolean)

internal fun moonEdge(phase: Float): MoonEdge {
    val k = cos(2f * PI.toFloat() * phase)
    return MoonEdge(abs(k), (k > 0f) == (phase < 0.5f))
}

/** The moon as it stands that day. [phase] runs 0..1: 0 is new, 0.5 full. Say its name beside it, it has none of its own. */
@Composable
fun MoonSign(phase: Float, modifier: Modifier = Modifier, size: Dp = 14.dp, colour: Color = LivingGlassTheme.colors.spec) {
    val lit = remember(phase) { litMoon(phase) }
    Spacer(
        modifier.size(size).drawBehind {
            scale(this.size.minDimension / 12f, Offset.Zero) {
                drawCircle(colour.copy(alpha = colour.alpha * 0.18f), 5f, Offset(6f, 6f))
                drawPath(lit, colour)
            }
        },
    )
}

internal fun litMoon(phase: Float): Path = Path().apply {
    val edge = moonEdge(phase)
    val side = if (phase < 0.5f) 180f else -180f
    arcTo(Rect(1f, 1f, 11f, 11f), -90f, side, true)
    val half = 5f * edge.halfWidth
    if (half > 0.05f) arcTo(Rect(6f - half, 1f, 6f + half, 11f), 90f, if (edge.bulgesRight) -180f else 180f, false)
    close()
}
