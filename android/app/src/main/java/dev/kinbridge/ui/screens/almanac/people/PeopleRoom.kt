package dev.kinbridge.ui.screens.almanac.people

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Stranger
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.rubber
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What lies over the list of people: somebody, the way she reaches out to all of them, or somebody new. */
@Immutable
internal sealed interface Guest {
    data class Somebody(val ref: Ref) : Guest
    data object Manners : Guest
    data class New(val stranger: Stranger?) : Guest
}

/** Drawn this far aside, the page goes when it is let go. */
private const val FarEnough = 0.34f
private const val FastEnough = 520f

/** The list of people, and the one page that slides over it. The finger holds the page; let go, it springs. */
@Stable
internal class PeopleRoom(private val scope: CoroutineScope) {
    /** Who lies over the list. Stays until the page is out of sight. */
    var guest by mutableStateOf<Guest?>(null)
        private set
    var isOpen by mutableStateOf(false)
        private set
    /** 资料 is unfolded. */
    var showsDetails by mutableStateOf(false)
    /** How much of the page lies over the list, 0..1. */
    var share by mutableFloatStateOf(0f)
        private set
    internal var width = 1f
    internal var isReduced = false
    internal var density = 1f
    private var pulled = 0f
    private var move: Job? = null
    private val begun = HashMap<String, Any>()

    /** What was begun on a page and not finished stays here until one comes back to it. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> begun(name: String, make: () -> T): T = begun.getOrPut(name, make) as T
    fun finished(name: String) { begun.remove(name) }

    fun open(guest: Guest, details: Boolean = false) {
        this.guest = guest
        showsDetails = details
        isOpen = true
        go(1f, LivingMotion.Sheet)
    }

    fun close(speed: Float = 0f) {
        isOpen = false
        go(0f, LivingMotion.springOf(250f, 31f), speed) { guest = null }
    }

    /** The finger is [px] further to the right. To the left there is nothing, and it only gives a little. */
    internal fun follow(px: Float): Float {
        move?.cancel()
        pulled += px
        share = 1f - (if (pulled >= 0f) pulled else rubber(pulled, 90f * density)) / width
        return px
    }

    internal fun letGo(speed: Float) {
        val isFast = speed > FastEnough * density
        if (pulled > 0f && (isFast || pulled / width > FarEnough && speed > -FastEnough * density)) return close(-speed / width)
        isOpen = true
        go(1f, LivingMotion.Sheet, -speed / width)
    }

    /** The back gesture shows where it leads. */
    internal fun hint(progress: Float) {
        move?.cancel()
        share = 1f - progress * 0.14f
        pulled = (1f - share) * width
    }

    internal fun comeBack() = go(1f, LivingMotion.Sheet)

    private fun go(to: Float, spec: AnimationSpec<Float>, speed: Float = 0f, onThere: () -> Unit = {}) {
        move?.cancel()
        move = scope.launch {
            animate(share, to, speed, if (isReduced) LivingMotion.hush() else spec) { value, _ ->
                share = if (to == 0f) value.coerceAtLeast(0f) else value
                pulled = (1f - share) * width
            }
            onThere()
        }
    }
}

@Composable
internal fun rememberPeopleRoom(): PeopleRoom {
    val scope = rememberCoroutineScope()
    val room = remember { PeopleRoom(scope) }
    room.isReduced = LocalReducedMotion.current
    return room
}

/** The book makes way for the page that comes over it, and is not read out while it is covered. */
internal fun Modifier.stepsAside(room: PeopleRoom): Modifier = graphicsLayer {
    val there = room.share.coerceIn(0f, 1f)
    if (!room.isReduced) translationX = -there * size.width * 0.24f
    alpha = (1f - there * 1.3f).coerceAtLeast(0f)
}.then(if (room.isOpen) Modifier.clearAndSetSemantics { } else Modifier)

/** The page over the list. Drawn to the right it goes back, and so does the back gesture. */
@Composable
internal fun RoomPage(room: PeopleRoom, title: String, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    PredictiveBackHandler(room.isOpen) { progress ->
        try {
            progress.collect { room.hint(it.progress) }
            room.close()
        } catch (gone: CancellationException) {
            room.comeBack()
            throw gone
        }
    }
    val drag = rememberDraggableState { room.follow(it) }
    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { room.width = it.width.toFloat().coerceAtLeast(1f) }
            .graphicsLayer {
                room.density = density
                if (room.isReduced) alpha = room.share.coerceIn(0f, 1f) else translationX = (1f - room.share) * (size.width + 8.dp.toPx())
            }
            .draggable(drag, Orientation.Horizontal, onDragStopped = { room.letGo(it) })
            .semantics {
                paneTitle = title
                dismiss { room.close(); true }
            },
        content = content,
    )
}
