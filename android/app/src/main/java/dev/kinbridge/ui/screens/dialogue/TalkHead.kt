package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.DialogueDetent
import dev.kinbridge.ui.art.smooth
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.KinSign
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.roundToInt

/**
 * The grip in the middle, her name, and what the conversation can do. On the whole screen her bead stands beside the name, since the large one is
 * out of sight then. [says] only stands there when it matters.
 */
@Composable
internal fun TalkHead(
    reach: Reach, says: String?, isWhisper: Boolean, onGrip: (DialogueDetent) -> Unit, onClear: () -> Unit, onMore: () -> Unit, onDown: () -> Unit,
) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val tap by rememberUpdatedState(onGrip)
    fun other() = if (reach.detent == DialogueDetent.HALF) DialogueDetent.FULL else DialogueDetent.HALF
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { tap(other()) } }) {
        Spacer(Modifier.align(Alignment.TopCenter).padding(top = 8.dp).size(38.dp, 4.dp).background(colors.ink.copy(alpha = 0.34f), CircleShape))
        Row(Modifier.fillMaxSize().padding(start = 20.dp, top = 14.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .layout { sign, constraints ->
                        val all = sign.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val share = smooth(reach.past)
                        layout(((all.width + 11.dp.toPx()) * share).roundToInt(), all.height) { all.place(0, 0) }
                    }
                    .graphicsLayer {
                        val share = smooth(reach.past)
                        alpha = share
                        scaleX = 0.5f + 0.5f * share
                        scaleY = scaleX
                    },
            ) { KinSign(size = 34.dp) }
            Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                BasicText("Kin", Modifier.semantics { heading() }, type.title3.copy(color = colors.ink, fontSize = 22.sp, lineHeight = 30.sp))
                Crossfade(says, Modifier.weight(1f, fill = false), tween(220), label = "says") { words ->
                    if (words != null) BasicText(
                        words, Modifier.offset(y = 2.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        type.small.copy(color = colors.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            AnimatedVisibility(isWhisper, enter = fadeIn(tween(220, 80)) + scaleIn(tween(260, 60), 0.9f), exit = fadeOut(tween(170))) { ClearKey(onClear) }
            RoundKey(GlassIcons.More, "这段对话，更多", onMore)
            RoundKey(GlassIcons.ChevronDown, "收起对话", onDown)
        }
    }
}

/** 散雾: the brightest thing on the pale glass is the one to press. */
@Composable
private fun ClearKey(onClear: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val isPale = LocalIsPale.current
    Row(
        Modifier
            .padding(end = 4.dp)
            .heightIn(min = 40.dp)
            .drawWithCache {
                val line = 1.dp.toPx()
                val round = CornerRadius(20.dp.toPx())
                val body = Brush.verticalGradient(listOf(colors.spec.copy(alpha = if (isPale) 0.86f else 0.15f), colors.spec.copy(alpha = if (isPale) 0.58f else 0.07f)))
                val edge = colors.ink.copy(alpha = 0.10f)
                val hair = Stroke(line)
                onDrawBehind {
                    drawRoundRect(body, cornerRadius = round)
                    drawRoundRect(edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), round, hair)
                }
            }
            .glassClickable(20.dp, onClick = onClear)
            .padding(horizontal = 15.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        GlassIcon(GlassIcons.Mist, colors.ink, 17.dp)
        BasicText("退出悄悄话", style = LivingGlassTheme.typography.label.copy(color = colors.ink), maxLines = 1)
    }
}
