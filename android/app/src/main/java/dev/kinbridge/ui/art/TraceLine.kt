package dev.kinbridge.ui.art

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.withNumerals

/** A line as thin as a hair that ends in a light. [usual] is a small tick where it mostly is. Both 0..1. */
@Composable
fun TraceLine(value: Float, modifier: Modifier = Modifier, usual: Float? = null) {
    val colors = LivingGlassTheme.colors
    val end = animateFloatAsState(value.coerceIn(0f, 1f), movesBy(LivingMotion.Sheet), label = "value")
    val painter = remember(colors) { TracePainter(colors) }
    Spacer(modifier.fillMaxWidth().height(10.dp).drawBehind { painter.paint(this, end.value, usual) })
}

/** One reading: its short name, the line, the number. Values are 0..100. */
@Composable
fun TraceRow(name: String, value: Int, modifier: Modifier = Modifier, usual: Int? = null) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val said = if (usual == null) "$name $value" else "$name $value，平时 $usual"
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = said },
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Text(name, Modifier.widthIn(min = 48.dp), colors.ink2, style = type.label, maxLines = 1)
        TraceLine(value / 100f, Modifier.weight(1f), usual?.let { it / 100f })
        Text(
            value.toString(), Modifier.widthIn(min = 24.dp), colors.ink,
            style = type.label.withNumerals(), textAlign = TextAlign.End, maxLines = 1,
        )
    }
}

internal class TracePainter(private val colors: LivingGlassColors) {
    private val light = MovableLight.straight(0f to colors.depth, 1f to colors.lum)
    private val glow = Glow(colors.lum)
    private val round = CornerRadius(2f)

    fun paint(scope: DrawScope, value: Float, usual: Float?) = with(scope) {
        inDp { width, height ->
            val middle = height / 2f
            val end = width * value
            drawRoundRect(colors.ink.copy(alpha = 0.09f), Offset(0f, middle - 1f), Size(width, 2f), round)
            drawRoundRect(light.along(0f, 0f, maxOf(end, 1f), 0f), Offset(0f, middle - 1f), Size(end, 2f), round)
            if (usual != null) {
                drawRect(colors.ink3.copy(alpha = 0.5f), Offset(width * usual.coerceIn(0f, 1f), middle - 4f), Size(1f, 8f))
            }
            drawGlow(glow, end, middle, 11f, 0.62f)
            drawRoundRect(colors.spec, Offset(end - 1.25f, middle - 4f), Size(2.5f, 8f), round)
        }
    }
}
