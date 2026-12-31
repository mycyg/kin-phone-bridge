package dev.kinbridge.ui.art

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.theme.LivingGlassTheme

internal const val KinWordmarkAspect = 524f / 346f
internal const val PerchX = 262f
internal const val PerchY = 121f
internal const val PerchScale = 0.46f
internal const val BirdBase = 438.85f
private const val BirdWidth = 330.9f

// The six strokes omit the dot. The colour and single-ink drawings share the contour,
// but the small colour artwork has larger eyes and a different beak.
internal val KinLetterPaths = listOf(
    "M41,34 C37,122 37,212 40,300",
    "M160,138 C130,164 98,192 42,214",
    "M99.5,185.5 C118,212 132,244 148,274 C157,291 171,299 187,294",
    "M262,138 C258,190 258,244 262,300",
    "M349,138 C346,190 346,246 349,300",
    "M347,236 C349,170 380,136 417,136 C461,136 478,168 478,210 C478,240 476,270 478,300",
)

internal const val KinBirdBodyPath =
    "M244,159 L253.5,159.1 L262.2,159.6 L270.3,160.4 L278.5,161.5 L286.4,163 L294.4,165 L301.9,167.2 L309.4,169.8 " +
    "L316.1,172.5 L322.7,175.5 L329,178.9 L335.1,182.5 L339.4,185.3 L343.7,188.2 L361.8,201.6 L367.2,205.7 " +
    "L367.4,206 L365.8,206.6 L364.2,205.6 L372.2,212.7 L376.1,216.3 L380.3,220.4 L384.4,224.8 L383.2,224.9 " +
    "L380.7,224.6 L379.4,224.3 L378.2,223.7 L381.2,228.4 L383.9,232.8 L386.4,237.4 L388.8,242.1 L391,246.9 " +
    "L393.1,251.8 L395,256.8 L396.6,261.6 L400.1,273.3 L405,288.2 L407.4,296.1 L406.8,296.2 L404.8,295 " +
    "L403.7,292.3 L408.3,312.5 L409.5,318.9 L410.4,324.6 L409.6,324.4 L408.5,323.6 L406.8,321.9 L405.1,319.8 " +
    "L404.4,318.3 L404.2,323.4 L403.9,328.7 L403.4,333.5 L402.7,338.5 L401.9,343.1 L400.8,347.9 L399.6,352.3 " +
    "L398.2,356.8 L396.9,360.5 L395.3,364.3 L393.7,367.8 L391.8,371.5 L389.4,375.9 L378.4,394.3 L375.1,399.3 " +
    "L371.5,404.2 L371.2,403 L371,401 L372.7,398 L365.3,406.8 L359.9,412.6 L354.2,418.1 L347.3,424.1 L347.2,423 " +
    "L347.4,421.8 L348,419.7 L348.6,418 L351.7,413.9 L340.7,422.2 L336.8,425 L332.1,428 L332,427.3 L332.5,425.3 " +
    "L333.1,423.9 L333.9,422.8 L328.8,424.9 L324.2,426.6 L319.2,428.4 L314.1,430 L308.8,431.5 L303.4,432.8 " +
    "L297.9,434 L292.6,435 L286.8,436 L281.3,436.7 L275.2,437.4 L269.4,438 L257.2,438.6 L244,438.9 L233.1,438.7 " +
    "L222.9,438.3 L213.2,437.5 L203.5,436.3 L194.3,434.8 L185.3,433 L176.7,430.8 L168.1,428.2 L162.5,426.2 " +
    "L157,424 L151.7,421.7 L146.5,419.2 L141.6,416.5 L136.8,413.7 L132.2,410.8 L127.8,407.7 L128.3,408.9 " +
    "L128.6,411.1 L128.7,413.2 L128.1,412.9 L124.1,408.8 L120.9,405.2 L112.5,394.8 L114.6,400 L114.8,401.8 " +
    "L114.7,403.8 L114.6,404.9 L114.2,405.9 L111.3,401.8 L109,398.2 L104.9,391.3 L101.1,383.9 L96.8,374.2 " +
    "L97.6,377.1 L96.5,379.8 L96.2,380.3 L95.8,380.1 L93,371.5 L90.9,363.6 L86.2,343.4 L84.9,335.7 L84,327.7 " +
    "L83.7,322.1 L83.6,316.6 L83.7,310.7 L84,302.9 L84.4,297.6 L84.9,292.4 L85.5,287.5 L86.3,282.4 L85.8,283.1 " +
    "L84.8,284.2 L82.4,286 L80.1,287.3 L79.5,287 L81.9,280.2 L84.7,273.4 L87.1,267.9 L92.4,256.9 L90.5,259.5 " +
    "L89.1,259.9 L87.8,260.1 L89.1,257.8 L92.9,251.3 L100.4,239.1 L105.9,229.7 L110.6,222.7 L114.4,217.5 " +
    "L118.4,212.4 L122.6,207.6 L127.3,202.6 L126.3,202.9 L124.5,202.9 L122.8,202.7 L121.8,202.5 L125.3,199.8 " +
    "L130.6,196.2 L143.8,188.1 L141.9,188.7 L140.7,188.1 L140.5,187.8 L146.2,184.9 L166.2,175.1 L171.9,172.5 " +
    "L176.7,170.5 L181.7,168.6 L186.8,166.9 L191.9,165.4 L197.9,163.9 L204,162.5 L210.2,161.4 L216.6,160.5 " +
    "L223.2,159.8 L229.7,159.4 L236.5,159.1 L244,159 Z "
internal const val KinBirdSilhouettePath = KinBirdBodyPath +
    "M147.7,256.4 a20.6,22.2 0 1 0 41.2,0 a20.6,22.2 0 1 0 -41.2,0 Z M154.7,248.4 a7.1,6.2 0 1 0 14.2,0 a7.1,6.2 0 1 0 -14.2,0 Z M269.1,243.6 a20.6,22.2 0 1 0 41.2,0 a20.6,22.2 0 1 0 -41.2,0 Z M276.1,235.6 a7.1,6.2 0 1 0 14.2,0 a7.1,6.2 0 1 0 -14.2,0 Z M230.3,262.7 C237.5,262.8 245,269.2 245.9,274.5 C244.3,278.9 238.2,291 233.7,294.3 C228.6,292 220,281.5 217.6,277.5 C217.3,272.1 223.4,264.3 230.3,262.7 Z"
internal const val KinBirdEyesPath = "M136.2,257.3 a23.5,25.3 0 1 0 47,0 a23.5,25.3 0 1 0 -47,0 Z M274.8,242.7 a23.5,25.3 0 1 0 47,0 a23.5,25.3 0 1 0 -47,0 Z"
internal const val KinBirdCatchlightsPath = "M143.8,248.6 a8.7,7.8 0 1 0 17.5,0 a8.7,7.8 0 1 0 -17.5,0 Z M282.4,234 a8.7,7.8 0 1 0 17.5,0 a8.7,7.8 0 1 0 -17.5,0 Z"
internal const val KinBirdBeakPath = "M230.5,264.5 C238.7,264.6 247.3,271.9 248.2,278 C246.5,283 239.5,296.8 234.3,300.6 C228.5,297.9 218.8,285.9 216,281.3 C215.7,275.2 222.6,266.3 230.5,264.5 Z"

private fun parse(data: String) = PathParser().parsePathString(data).toPath()
private val letters by lazy { KinLetterPaths.map(::parse) }
private val silhouette by lazy { parse(KinBirdSilhouettePath).apply { fillType = PathFillType.EvenOdd } }
private val body by lazy { parse(KinBirdBodyPath) }
private val eyes by lazy { parse(KinBirdEyesPath) }
private val catchlights by lazy { parse(KinBirdCatchlightsPath) }
private val beak by lazy { parse(KinBirdBeakPath) }

private fun rounded(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val edge = rounded(58.4f)
private val letter = rounded(55f)
private val sheen = rounded(32f)

@Composable
fun KinWordmark(
    modifier: Modifier = Modifier,
    height: Dp = 28.dp,
    ink: Color = LivingGlassTheme.colors.ink,
    isHeading: Boolean = false,
    contentDescription: String? = "Kin",
) {
    val colors = LivingGlassTheme.colors
    val isLightSurface = ink.luminance() < 0.45f
    Canvas(modifier.size(height * KinWordmarkAspect, height).clearAndSetSemantics {
        if (contentDescription != null) this.contentDescription = contentDescription
        if (isHeading) heading()
    }) {
        val unit = minOf(size.width / 524f, size.height / 346f)
        withTransform({
            translate(center.x, center.y)
            scale(unit, unit, Offset.Zero)
            translate(-262f, -159f)
        }) {
            val top = if (isLightSurface) lerp(ink, colors.lum, 0.22f) else lerp(ink, colors.spec, 0.55f)
            val bottom = lerp(ink, if (isLightSurface) colors.void else colors.depth, 0.28f)
            val fill = Brush.verticalGradient(listOf(top, ink, bottom), 6f, 328f)
            val outline = lerp(ink, colors.void, 0.38f)
            letters.forEach { drawPath(it, outline, alpha = 0.66f, style = edge) }
            letters.forEach { drawPath(it, fill, style = letter) }
            translate(-6f, -7f) {
                letters.forEach { drawPath(it, Color.White, alpha = if (isLightSurface) 0.09f else 0.24f, style = sheen) }
            }
            withTransform({
                translate(PerchX, PerchY)
                scale(PerchScale, PerchScale, Offset.Zero)
                translate(-244f, -BirdBase)
            }) {
                if (isLightSurface) drawPath(body, ink.copy(alpha = 0.28f), style = rounded(10f))
                drawPath(body, Brush.verticalGradient(listOf(Color.White, lerp(Color.White, colors.depth, 0.14f)), 270f, BirdBase))
                val pink = Color(0xFFFF9A96).copy(alpha = 0.62f)
                val cheek = Size(55f, 35.6f)
                drawOval(pink, Offset(124.2f - 27.5f, 306.6f - 17.8f), cheek)
                drawOval(pink, Offset(343.3f - 27.5f, 283.6f - 17.8f), cheek)
                drawPath(eyes, Color(0xFF1C2850))
                drawPath(catchlights, Color.White)
                drawPath(beak, Color(0xFF4C5574))
            }
        }
    }
}

internal fun DrawScope.drawKinBirdMark(cx: Float, cy: Float, width: Float, colour: Color, alpha: Float = 1f) {
    val factor = width / BirdWidth
    withTransform({
        translate(cx, cy)
        scale(factor, factor, Offset.Zero)
        translate(-244.95f, -299f)
    }) {
        drawPath(silhouette, colour, alpha)
    }
}

@Composable
fun KinBirdMark(modifier: Modifier = Modifier, width: Dp = 24.dp, colour: Color = LivingGlassTheme.colors.ink) {
    Canvas(modifier.size(width, width * (280f / BirdWidth))) {
        drawKinBirdMark(center.x, center.y, minOf(size.width, size.height * BirdWidth / 280f), colour)
    }
}
