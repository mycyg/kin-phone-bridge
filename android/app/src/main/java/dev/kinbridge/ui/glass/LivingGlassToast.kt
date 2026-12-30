package dev.kinbridge.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.WaitingDot
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class ToastTone { NEUTRAL, OK, INFO, WARN, DANGER }

/** One short message. [id] tells two messages with the same words apart. [action] is a word one can press, such as 撤销. */
@Immutable
data class ToastMessage(
    val id: Long, val text: String, val tone: ToastTone = ToastTone.NEUTRAL, val durationMs: Long = BriefMs,
    val action: String? = null, val onAction: () -> Unit = {}, val onGone: () -> Unit = {},
)

private const val BriefMs = 3_200L

/** With something to press, a message stays long enough to be pressed. */
private const val ChanceMs = 6_000L
private const val MostAtOnce = 2

/** The messages on screen, at most two. Call it from the main thread. */
@Stable
class ToastHostState {
    internal val messages = mutableStateListOf<ToastMessage>()
    private var lastId = 0L

    val current: ToastMessage? get() = messages.lastOrNull()

    /** Returns the message's id. The same words twice in a row are said once. */
    fun show(text: String, tone: ToastTone = ToastTone.NEUTRAL, durationMs: Long = BriefMs): Long {
        val last = messages.lastOrNull()
        if (last != null && last.text == text && last.action == null) return last.id
        return add(ToastMessage(++lastId, text, tone, durationMs))
    }

    /**
     * Says what was done and offers a way back for six seconds.
     *
     * @param onAction the way back was taken.
     * @param onGone it was not: the time is over, or the message was sent away. For what can only be done once.
     */
    fun offer(text: String, action: String = "撤销", onGone: () -> Unit = {}, onAction: () -> Unit): Long =
        add(ToastMessage(++lastId, text, ToastTone.NEUTRAL, ChanceMs, action, onAction, onGone))

    fun dismiss(id: Long) {
        val message = messages.firstOrNull { it.id == id } ?: return
        messages.remove(message)
        message.onGone()
    }

    fun clear() {
        val all = messages.toList()
        messages.clear()
        all.forEach { it.onGone() }
    }

    internal fun act(message: ToastMessage) {
        if (messages.remove(message)) message.onAction()
    }

    private fun add(message: ToastMessage): Long {
        while (messages.size >= MostAtOnce) dismiss(messages.first().id)
        messages.add(message)
        return message.id
    }
}

@Composable
fun rememberToastHostState(): ToastHostState = remember { ToastHostState() }

/** Shows what [state] has to say. Stands at the root, below the head of the page. */
@Composable
fun LivingGlassToastHost(state: ToastHostState, modifier: Modifier = Modifier) {
    // A message stays in the picture until it has left it.
    val shown = remember { mutableStateListOf<ToastMessage>() }
    LaunchedEffect(state.messages.toList()) { state.messages.forEach { if (it !in shown) shown.add(it) } }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        shown.forEach { message ->
            key(message.id) { Toast(message, isLeaving = message !in state.messages, state) { shown.remove(message) } }
        }
    }
}

@Composable
private fun Toast(message: ToastMessage, isLeaving: Boolean, state: ToastHostState, gone: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val scope = rememberCoroutineScope()
    val isReduced = LocalReducedMotion.current
    val presence = remember { Animatable(0f) }
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var isHeld by remember { mutableStateOf(false) }
    LaunchedEffect(isLeaving) {
        if (!isLeaving) {
            presence.animateTo(1f, if (isReduced) LivingMotion.hush() else LivingMotion.Lens)
        } else {
            presence.animateTo(0f, tween(LivingMotion.LeaveMs))
            gone()
        }
    }
    LaunchedEffect(message.id, isHeld) {
        if (!isHeld) {
            delay(message.durationMs)
            state.dismiss(message.id)
        }
    }
    Row(
        Modifier
            .padding(horizontal = 14.dp)
            .offset { IntOffset(pull.value.x.roundToInt(), pull.value.y.roundToInt()) }
            .graphicsLayer {
                val there = presence.value
                alpha = there.coerceIn(0f, 1f) * (1f - (abs(pull.value.x) / (size.width * 0.8f)).coerceIn(0f, 1f))
                if (!isReduced) {
                    translationY = -(1f - there) * 24.dp.toPx()
                    scaleX = 0.92f + 0.08f * there
                    scaleY = scaleX
                }
            }
            .widthIn(max = 420.dp)
            .heightIn(min = 48.dp)
            .messageGlass(24.dp)
            .pointerInput(message.id) {
                val speed = VelocityTracker()
                detectDragGestures(
                    onDragStart = {
                        speed.resetTracking()
                        isHeld = true
                    },
                    onDragCancel = {
                        isHeld = false
                        scope.launch { pull.animateTo(Offset.Zero) }
                    },
                    onDragEnd = {
                        isHeld = false
                        val v = speed.calculateVelocity()
                        val at = pull.value
                        val leaves = abs(at.x) > 70.dp.toPx() || abs(v.x) > 420.dp.toPx() || at.y < -18.dp.toPx() || v.y < -340.dp.toPx()
                        if (leaves) state.dismiss(message.id) else scope.launch { pull.animateTo(Offset.Zero) }
                    },
                ) { change, by ->
                    speed.addPointerInputChange(change)
                    change.consume()
                    val down = pull.value.y + by.y
                    scope.launch { pull.snapTo(Offset(pull.value.x + by.x, if (down > 0f) rubber(down, 60.dp.toPx()) else down)) }
                }
            }
            .semantics(mergeDescendants = message.action == null) {
                liveRegion = if (message.tone == ToastTone.DANGER) LiveRegionMode.Assertive else LiveRegionMode.Polite
                dismiss { state.dismiss(message.id); true }
            }
            .padding(start = 18.dp, end = if (message.action == null) 20.dp else 6.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        ToneMark(message.tone)
        BasicText(
            message.text, Modifier.weight(1f, fill = false).padding(vertical = 12.dp), type.body.copy(color = colors.ink), maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        if (message.action != null) LivingGlassButton(message.action, { state.act(message) }, style = GlassButtonStyle.BARE)
    }
}

/** Colour never stands alone: what waits or went wrong has its own shape too. */
@Composable
private fun ToneMark(tone: ToastTone) {
    val colors = LivingGlassTheme.colors
    when (tone) {
        ToastTone.OK -> GlassIcon(GlassIcons.Check, colors.lum, 17.dp)
        ToastTone.WARN -> WaitingDot()
        ToastTone.DANGER -> GlassIcon(GlassIcons.Warning, colors.danger, 17.dp)
        ToastTone.INFO, ToastTone.NEUTRAL -> Box { ChosenDot() }
    }
}
