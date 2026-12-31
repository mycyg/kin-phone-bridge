package dev.kinbridge.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.MovableLight
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.drawKinBirdMark
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.scene.GlassBody
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LivingGlassTheme

/** How large her bead is inside its dark ring, by the width of the whole. */
internal const val BeadInRing = 17.5f / 60f

/**
 * Her, beside the dock: a small bead in a ring of glass that shows the place outside, upside down as a
 * glass ball does. A touch opens the conversation, a long press the voice.
 *
 * @param isHere false while she is still on her way: then only the ring is there.
 */
@Composable
fun SmallBead(onTap: () -> Unit, onHold: () -> Unit, modifier: Modifier = Modifier, isHere: () -> Boolean = { true }) {
    val colors = LivingGlassTheme.colors
    val haptics = rememberLivingGlassHaptics()
    val picture = LocalGlassScene.current?.portrait
    val painter = remember(colors) { SmallBeadPainter(colors) }
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    var isPressed by remember { mutableStateOf(false) }
    val size = animateFloatAsState(if (isPressed) 0.93f else 1f, movesBy(LivingMotion.Lens), label = "bead")
    Box(
        modifier
            .size(LivingGlassDimens.DockHeight)
            .graphicsLayer {
                scaleX = size.value
                scaleY = size.value
            }
            .placeGlass(LivingGlassDimens.RadiusPill, GlassBody.Shell)
            .standsOverAPage(LivingGlassDimens.RadiusPill) { 1f }
            .drawBehind {
                inDp { width, _ ->
                    painter.halo(this, width / 2f, width * BeadInRing)
                    if (isHere()) painter.bead(this, width / 2f, width / 2f, width * BeadInRing, picture)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                    },
                    onLongPress = {
                        haptics.heavyClick()
                        hold()
                    },
                    onTap = {
                        haptics.click()
                        tap()
                    },
                )
            }
            .clearAndSetSemantics {
                contentDescription = "Kin"
                role = Role.Button
                onClick("写给她") { tap(); true }
                onLongClick("说出来") { hold(); true }
            },
    )
}

@Composable
fun KinSign(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val colors = LivingGlassTheme.colors
    Box(modifier.size(size).drawBehind {
        val hair = 0.8.dp.toPx()
        val radius = (this.size.minDimension - hair) / 2f
        val glass = Brush.radialGradient(
            listOf(mix(colors.depth, colors.lum, 0.38f), colors.depth, mix(colors.depth, colors.void, 0.72f)),
            center + Offset(0.24f, 0.76f) * radius, radius * 1.84f,
        )
        drawCircle(glass, radius)
        val glint = Brush.radialGradient(
            listOf(colors.spec.copy(alpha = 0.52f), Color.Transparent),
            center - Offset(0.38f, 0.84f) * radius, radius * 0.68f,
        )
        drawCircle(glint, radius)
        val rim = Brush.linearGradient(listOf(colors.spec, colors.spec.copy(alpha = 0.14f), colors.lum))
        drawCircle(rim, radius, style = Stroke(hair))
        drawKinBirdMark(center.x, center.y, radius * 1.46f, mix(Color.White, colors.spec, 0.12f))
    })
}

internal class SmallBeadPainter(private val colors: LivingGlassColors) {
    private val glow = Glow(colors.lum)
    private val shape = Path()
    private var shaped = Rect.Zero
    private val hair = Stroke(1f)
    private val vivid = ColorFilter.colorMatrix(vividOnGlass())

    /** Shown until the place has been photographed once: its own colours, light above and dark below, turned over. */
    private val plain = MovableLight.straight(
        0f to mix(colors.depth, colors.void, 0.35f), 0.52f to mix(colors.depth, colors.lum, 0.30f), 1f to mix(colors.lum, colors.spec, 0.30f),
    )
    private val shade = MovableLight.round(
        0.30f to colors.void.copy(alpha = 0f), 0.72f to colors.void.copy(alpha = 0.18f), 0.93f to colors.void.copy(alpha = 0.40f), 1f to colors.spec.copy(alpha = 0.60f),
    )
    private val glint = MovableLight.round(0f to colors.spec.copy(alpha = 0.90f), 0.42f to colors.spec.copy(alpha = 0.33f), 1f to colors.spec.copy(alpha = 0f))
    private val foot = MovableLight.round(0f to colors.lum.copy(alpha = 0.80f), 1f to colors.lum.copy(alpha = 0f))

    fun halo(scope: DrawScope, middle: Float, radius: Float) = scope.drawGlow(glow, middle, middle, radius * 1.72f, 0.62f)

    fun bead(scope: DrawScope, x: Float, y: Float, radius: Float, picture: ImageBitmap?, alpha: Float = 1f) = with(scope) {
        val bounds = Rect(x - radius, y - radius, x + radius, y + radius)
        if (bounds != shaped) {
            shaped = bounds
            shape.rewind()
            shape.addOval(bounds)
        }
        val middle = Offset(x, y)
        clipPath(shape) {
            if (picture == null) {
                drawCircle(plain.along(x, y - radius, x, y + radius), radius, middle, alpha)
            } else {
                // A little larger than the bead: at its edge glass shows nothing clearly.
                val side = (radius * 2f * 1.12f * Fine).toInt()
                scale(1f / Fine, 1f / Fine, Offset.Zero) {
                    drawImage(
                        picture, dstOffset = IntOffset((x * Fine - side / 2f).toInt(), (y * Fine - side / 2f).toInt()), dstSize = IntSize(side, side),
                        alpha = alpha, colorFilter = vivid, filterQuality = FilterQuality.Low,
                    )
                }
            }
            drawCircle(shade.around(x, y, radius), radius, middle, alpha)
            drawCircle(foot.around(x + radius * 0.24f, y + radius * 0.80f, radius * 0.68f), radius, middle, blendMode = BlendMode.Plus, alpha = 0.55f * alpha)
            drawCircle(glint.around(x - radius * 0.32f, y - radius * 0.60f, radius * 0.60f, radius * 0.40f), radius, middle, alpha)
        }
        drawCircle(colors.spec.copy(alpha = 0.62f * alpha), radius - 0.5f, middle, style = hair)
    }

    private companion object {
        /** A picture is placed in whole units; eighths of a dp are fine enough. */
        const val Fine = 8f
    }
}

private inline fun DrawScope.scale(x: Float, y: Float, pivot: Offset, paint: DrawScope.() -> Unit) {
    drawContext.canvas.save()
    drawContext.transform.scale(x, y, pivot)
    paint()
    drawContext.canvas.restore()
}

/** What glass does to a small picture: more colour, a little more light, a little more contrast. */
private fun vividOnGlass(): ColorMatrix {
    val matrix = ColorMatrix().apply { setToSaturation(1.25f) }
    val gain = 1.12f * 1.06f
    val lift = -0.03f * 255f
    return ColorMatrix(FloatArray(20) { i -> if (i >= 15) matrix.values[i] else if (i % 5 == 4) lift else matrix.values[i] * gain })
}
