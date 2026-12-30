package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import dev.kinbridge.ui.FileKind
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme

private const val SheetWide = 140f
private const val SheetHigh = 196f

/** A thing she made, before one has opened it: a page with a picture, a written sheet, a table, something with a sound. */
@Composable
internal fun MadeThing(kind: FileKind, id: String, modifier: Modifier = Modifier) {
    val colors = LivingGlassTheme.colors
    Spacer(
        modifier.aspectRatio(SheetWide / SheetHigh).drawWithCache {
            val thing = Thing(colors, kind, Dice(id))
            onDrawBehind {
                scale(size.width / SheetWide, Offset.Zero) {
                    // A soft shade below it: the sheet lies on the glass, it is not printed on it.
                    for (i in 1..4) drawPath(sheet, colors.void, alpha = 0.055f, style = Stroke(i * 5f))
                    drawPath(sheet, thing.paper)
                    drawPath(corner, thing.back)
                    thing.fills.forEach { (path, colour) -> drawPath(path, colour) }
                    drawPath(thing.lines, thing.pen, style = Stroke(3.4f, cap = StrokeCap.Round))
                }
            }
        },
    )
}

private val sheet by lazy { drawn("M14 6h92l28 28v148a8 8 0 0 1-8 8H14a8 8 0 0 1-8-8V14a8 8 0 0 1 8-8z") }
private val corner by lazy { drawn("M106 6v22a6 6 0 0 0 6 6h22z") }
private fun drawn(data: String): Path = PathParser().parsePathString(data).toPath()

private class Thing(colors: LivingGlassColors, kind: FileKind, dice: Dice) {
    val paper = mix(colors.depth, mix(colors.lum, colors.spec, 0.74f), 0.86f)
    val back = mix(colors.spec, colors.depth, 0.38f)
    val pen = mix(colors.spec, colors.depth, 0.62f)
    val fills: List<Pair<Path, Color>> = if (kind != FileKind.PAGE && kind != FileKind.SLIDES) emptyList() else listOf(
        drawn("M22 46h96a4 4 0 0 1 4 4v42a4 4 0 0 1-4 4H22a4 4 0 0 1-4-4V50a4 4 0 0 1 4-4z") to mix(colors.spec, colors.depth, 0.44f),
        drawn("M18 90l26-24 18 14 24-26 36 36v2a4 4 0 0 1-4 4H22a4 4 0 0 1-4-4z") to mix(colors.plane, colors.depth, 0.82f),
    )
    val lines: Path = when (kind) {
        FileKind.PAGE, FileKind.SLIDES -> written(dice, 112, 126, 140, 154)
        FileKind.SHEET, FileKind.DATA -> drawn("M20 46h100M20 68h100M20 90h100M20 112h100M20 134h100M20 156h100M52 46v110M86 46v110")
        FileKind.SOUND, FileKind.VIDEO -> Path().apply {
            repeat(15) { i ->
                val high = 10f + dice.roll() * 62f
                moveTo(26f + i * 6.4f, 104f - high / 2f)
                relativeLineTo(0f, high)
            }
        }
        else -> written(dice, 46, 62, 78, 94, 118, 134, 150)
    }

    private fun written(dice: Dice, vararg rows: Int) = Path().apply {
        rows.forEach { y ->
            moveTo(20f, y.toFloat())
            relativeLineTo(98f * (0.62f + dice.roll() * 0.38f), 0f)
        }
    }
}
