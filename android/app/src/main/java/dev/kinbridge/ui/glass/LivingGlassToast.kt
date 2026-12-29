package dev.kinbridge.ui.glass

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LocalLivingGlassColors
import dev.kinbridge.ui.theme.LocalLivingGlassTypography
import dev.kinbridge.ui.theme.LocalSurfaceMode
import dev.kinbridge.ui.theme.SurfaceMode
import kotlinx.coroutines.delay

enum class ToastTone { NEUTRAL, OK, INFO, WARN, DANGER }

/** One short message. [id] tells two messages with the same words apart. */
@Immutable
data class ToastMessage(
    val id: Long,
    val text: String,
    val tone: ToastTone = ToastTone.NEUTRAL,
    val durationMs: Long = 3_200L,
)

/** The messages waiting to be shown, one at a time and in order. Call it from the main thread. */
@Stable
class ToastHostState {
    private val queue = mutableStateListOf<ToastMessage>()
    private var lastId = 0L

    val current: ToastMessage?
        get() = queue.firstOrNull()

    /** Returns the message's id. The same words twice in a row are said once. */
    fun show(text: String, tone: ToastTone = ToastTone.NEUTRAL, durationMs: Long = 3_200L): Long {
        val waiting = queue.lastOrNull()
        if (waiting != null && waiting.text == text && waiting.tone == tone) return waiting.id
        lastId += 1
        queue.add(ToastMessage(lastId, text, tone, durationMs))
        return lastId
    }

    fun dismiss(id: Long) {
        queue.removeAll { it.id == id }
    }

    fun clear() = queue.clear()
}

@Composable
fun rememberToastHostState(): ToastHostState = remember { ToastHostState() }

@Composable
fun LivingGlassToastHost(
    state: ToastHostState,
    modifier: Modifier = Modifier,
    rimAngleDeg: Float = DefaultRimAngleDeg,
    surfaceMode: SurfaceMode = LocalSurfaceMode.current,
) {
    val current = state.current
    LaunchedEffect(current?.id) {
        if (current != null) {
            delay(current.durationMs)
            state.dismiss(current.id)
        }
    }
    AnimatedContent(
        targetState = current,
        contentKey = { it?.id },
        contentAlignment = Alignment.BottomCenter,
        transitionSpec = {
            val arrive = slideInVertically(spring(dampingRatio = 0.78f, stiffness = 340f)) { it / 2 } +
                scaleIn(spring(dampingRatio = 0.78f, stiffness = 340f), initialScale = 0.94f) +
                fadeIn(tween(130))
            val leave = slideOutVertically(spring(dampingRatio = 1f, stiffness = 520f)) { it / 3 } +
                scaleOut(spring(dampingRatio = 1f, stiffness = 520f), targetScale = 0.97f) +
                fadeOut(tween(170))
            (arrive togetherWith leave).using(SizeTransform(clip = false))
        },
        modifier = modifier.fillMaxWidth(),
        label = "toast",
    ) { message ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            if (message != null) Toast(message, rimAngleDeg, surfaceMode)
        }
    }
}

@Composable
private fun Toast(message: ToastMessage, rimAngleDeg: Float, surfaceMode: SurfaceMode) {
    val colors = LocalLivingGlassColors.current
    val type = LocalLivingGlassTypography.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(LivingGlassDimens.Space12),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .widthIn(max = 420.dp)
            .heightIn(min = LivingGlassDimens.MinTouchTarget)
            .livingGlassSurface(
                colors = colors,
                surfaceMode = surfaceMode,
                rimAngleDeg = rimAngleDeg,
                cornerRadius = LivingGlassDimens.RadiusMenu,
                isFloating = true,
            )
            .semantics(mergeDescendants = true) {
                liveRegion = if (message.tone == ToastTone.DANGER) {
                    LiveRegionMode.Assertive
                } else {
                    LiveRegionMode.Polite
                }
            }
            .padding(horizontal = LivingGlassDimens.Space16, vertical = LivingGlassDimens.Space12),
    ) {
        ToneMark(message.tone, colors)
        BasicText(text = message.text, style = type.body.copy(color = colors.ink))
    }
}

/** Colour never stands alone: a good or a bad outcome also has its own shape. */
@Composable
private fun ToneMark(tone: ToastTone, colors: LivingGlassColors) {
    when (tone) {
        ToastTone.OK -> GlassIcon(GlassIcons.Check, colors.ok, Modifier.size(20.dp).glow(colors.ok))
        ToastTone.WARN -> GlassIcon(GlassIcons.Warning, colors.warn, Modifier.size(20.dp).glow(colors.warn))
        ToastTone.DANGER ->
            GlassIcon(GlassIcons.Warning, colors.danger, Modifier.size(20.dp).glow(colors.danger))
        ToastTone.INFO -> Box(Modifier.size(8.dp).glow(colors.info).background(colors.info, CircleShape))
        ToastTone.NEUTRAL -> Box(Modifier.size(8.dp).glow(colors.lum).background(colors.lum, CircleShape))
    }
}

private fun Modifier.glow(light: Color): Modifier = drawBehind {
    drawCircle(light, radius = size.minDimension * 0.80f, alpha = 0.14f)
}
