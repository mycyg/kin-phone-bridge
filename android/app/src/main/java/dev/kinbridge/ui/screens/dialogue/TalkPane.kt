package dev.kinbridge.ui.screens.dialogue

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.kinbridge.ui.art.MovableLight
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.art.smooth
import dev.kinbridge.ui.glass.ShellSpace
import dev.kinbridge.ui.glass.paneFoot
import dev.kinbridge.ui.glass.placeGlass
import dev.kinbridge.ui.glass.risingGlass
import dev.kinbridge.ui.scene.GlassBody
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** The title line with its grip. */
internal val HeadHeight = 64.dp

/** The whole screen of a phone: the glass has no edge there, its rim lies just outside. */
private val Over = 18.dp

/** Wider than this the pane stays a pane. */
private val Slim = 600.dp
private val Widest = 640.dp

/** Where everything of the conversation lies, in px of the screen. All of it follows from [reach], the keyboard and the height of the field. */
@Stable
internal class Ground(private val reach: Reach, private val density: Density, private val keyboard: WindowInsets, private val shell: ShellSpace) {
    var screen by mutableStateOf(IntSize.Zero)
        private set

    /** The field as it stands now, with what goes along. */
    var written by mutableFloatStateOf(with(density) { 48.dp.toPx() })
        private set
    private fun px(value: Float) = value * density.density

    /** Somebody writes in another field, over the pane: then the keyboard comes up in front of it and moves nothing. */
    private var isElsewhere by mutableStateOf(false)

    private val isSlim get() = screen.width < px(Slim.value)
    private val keys: Float get() = if (isElsewhere) 0f else keyboard.getBottom(density).toFloat()
    private val head get() = with(density) { shell.head.toPx() }

    /** What the pane keeps free below itself: the keyboard while it is there, otherwise the keys of the phone. */
    private val foot get() = max(with(density) { paneFoot(shell).toPx() }, keys)

    /** How much of the way from the field to a pane it has come, for everything that is only there or not there. */
    val body: Float get() = smooth(reach.open * 1.9f)
    private val sides get() = max(0f, (screen.width - px(Widest.value)) / 2f)
    private val over get() = if (isSlim) reach.past else 0f

    val left: Float get() = sides + lerp(lerp(px(14f), px(8f), body), -px(Over.value), over)
    val right: Float get() = screen.width - left
    val top: Float get() = reach.top - (head + px(2f) + px(Over.value)) * over
    private val fieldFoot get() = screen.height - with(density) { shell.fieldFoot.toPx() }
    val bottom: Float get() = lerp(lerp(fieldFoot, screen.height - foot, body), screen.height + px(Over.value), over)

    /** The lower edge of the field. */
    val fieldBottom: Float get() = lerp(fieldFoot - px(6f), screen.height - foot - px(lerp(6f, 8f, over)), body)
    val fieldTop: Float get() = fieldBottom - written

    /** What is written is as wide at every height, so it is set only once. */
    val width: Float get() = screen.width - 2f * sides - px(16f)
    val headTop: Float get() = reach.top
    val talkTop: Float get() = headTop + with(density) { HeadHeight.toPx() }

    /** As high as it ever gets; at half the page its upper part lies under the head. */
    val talk: Float
        get() = with(density) { screen.height - (paneFoot(shell) + 56.dp + HeadHeight).toPx() - reach.stops.whole }.coerceAtLeast(1f)

    /** How much of the conversation is out of sight above. */
    val hidden: Float get() = (talk - (fieldTop - talkTop)).coerceAtLeast(0f)
    val pane: Rect get() = Rect(max(0f, left), max(0f, top), minOf(screen.width.toFloat(), right), minOf(screen.height.toFloat(), bottom))

    fun measure(size: IntSize) {
        if (size == screen || size == IntSize.Zero) return
        screen = size
        lay()
    }

    fun fieldIs(high: Float) {
        if (high == written) return
        written = high
        lay()
    }

    /** Until the keyboard of that other field has gone again. */
    suspend fun keepStill(isWrittenElsewhere: Boolean) {
        if (!isWrittenElsewhere && isElsewhere) snapshotFlow { keyboard.getBottom(density) }.first { it == 0 }
        isElsewhere = isWrittenElsewhere
    }

    fun isWrittenIn() {
        isElsewhere = false
    }

    private fun lay() {
        if (screen == IntSize.Zero) return
        val whole = head + px(2f)
        val low = fieldFoot - written - px(12f)
        reach.lay(Stops(low, (screen.height * 0.485f).coerceIn(whole + 1f, max(whole + 1f, low - px(120f))), whole))
    }
}

/** The one pane of the conversation: the field on the page, half of it, or all of it. The whole of it is its handle. */
@Composable
internal fun TalkPane(
    ground: Ground, reach: Reach, isThere: Boolean, isPulled: Boolean, strength: () -> Float,
    mist: @Composable () -> Unit, head: @Composable () -> Unit, talk: @Composable () -> Unit, field: @Composable () -> Unit, newest: @Composable () -> Unit,
    flight: @Composable () -> Unit, modifier: Modifier = Modifier,
) {
    val isUnderWay by remember(reach) { derivedStateOf { reach.isUnderWay } }
    Box(
        modifier
            .fillMaxSize()
            .layout { pane, screen ->
                ground.measure(IntSize(screen.maxWidth, screen.maxHeight))
                val wide = (ground.right - ground.left).roundToInt().coerceAtLeast(1)
                val high = (ground.bottom - ground.top).roundToInt().coerceAtLeast(1)
                val all = pane.measure(Constraints.fixed(wide, high))
                layout(screen.maxWidth, screen.maxHeight) { if (isThere) all.place(ground.left.roundToInt(), ground.top.roundToInt()) }
            }
            .then(if (isThere) Modifier else Modifier.clearAndSetSemantics { })
            .graphicsLayer { alpha = strength() }
            .then(if (!isPulled) Modifier else Modifier.nestedScroll(reach.nested))
            // While it moves a touch is enough to stop it.
            .draggable(
                rememberDraggableState { reach.follow(it) }, Orientation.Vertical, isPulled, startDragImmediately = isUnderWay,
                onDragStarted = { reach.take() }, onDragStopped = { reach.letGo(it) },
            )
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Glass(ground, reach, strength)
        Parts(ground, reach, mist, head, talk, field, newest, flight)
    }
}

/** On the page the field is cut from the place like the dock; as it opens, the glass turns into a pane one can read on. */
@Composable
private fun BoxScope.Glass(ground: Ground, reach: Reach, strength: () -> Float) {
    val colors = LivingGlassTheme.colors
    val body = remember(colors) { mix(colors.depth, colors.plane, 0.82f) }
    val veil = remember(ground) { { smooth(ground.body * 1.6f) } }
    Spacer(Modifier.matchParentSize().placeGlass(LivingGlassDimens.RadiusPill, GlassBody.Shell) { (1f - veil()) * strength() })
    Spacer(Modifier.matchParentSize().graphicsLayer { alpha = veil() }.risingGlass(32.dp) { veil() * strength() })
    // Over the whole screen one reads for longer, and more of the page lies behind it.
    Spacer(
        Modifier.matchParentSize().drawWithCache {
            val dense = Brush.verticalGradient(0f to body.copy(alpha = 0.90f), 0.55f to body.copy(alpha = 0.88f), 1f to body.copy(alpha = 0.42f), endY = 170.dp.toPx())
            onDrawBehind { if (reach.past > 0f) drawRect(dense, alpha = reach.past) }
        },
    )
}

@Composable
private fun Parts(
    ground: Ground, reach: Reach, mist: @Composable () -> Unit, head: @Composable () -> Unit, talk: @Composable () -> Unit, field: @Composable () -> Unit,
    newest: @Composable () -> Unit, flight: @Composable () -> Unit,
) {
    // Set and ready behind the closed field, but not there for anybody who listens.
    val isShut by remember(reach) { derivedStateOf { reach.open <= Ajar } }
    val told = if (isShut) Modifier.clearAndSetSemantics { } else Modifier
    Layout(listOf(mist, { Box(told) { head() } }, { Box(told) { talk() } }, field, newest, flight), Modifier.fillMaxSize()) { parts, pane ->
        val width = ground.width.roundToInt().coerceAtLeast(1)
        val clouds = parts[0].map { it.measure(pane) }
        val line = parts[1].map { it.measure(Constraints.fixed(width, HeadHeight.roundToPx())) }
        val said = parts[2].map { it.measure(Constraints.fixed(width, ground.talk.roundToInt())) }
        val slim = width - 12.dp.roundToPx()
        val letter = parts[3].map { it.measure(Constraints(minWidth = slim, maxWidth = slim)) }
        val back = parts[4].map { it.measure(Constraints()) }
        val above = parts[5].map { it.measure(pane) }
        letter.firstOrNull()?.let { ground.fieldIs(it.height.toFloat()) }
        layout(pane.maxWidth, pane.maxHeight) {
            val x = ((pane.maxWidth - width) / 2f).roundToInt()
            fun y(on: Float) = (on - ground.top).roundToInt()
            clouds.forEach { it.place(0, 0) }
            if (reach.open > Ajar) {
                said.forEach { it.placeWithLayer(x, y(ground.fieldTop - ground.talk)) { alpha = shownOf(reach) } }
                line.forEach { it.placeWithLayer(x, y(ground.headTop)) { alpha = shownOf(reach) } }
                back.forEach { it.placeWithLayer(x + width - it.width - 8.dp.roundToPx(), y(ground.fieldTop) - it.height - 10.dp.roundToPx()) { alpha = shownOf(reach) } }
            }
            letter.forEach { it.place(((pane.maxWidth - it.width) / 2f).roundToInt(), y(ground.fieldTop)) }
            above.forEach { it.place(0, 0) }
        }
    }
}

/** Less than this it is not open. */
private const val Ajar = 0.02f

private fun shownOf(reach: Reach) = ((reach.open - 0.12f) / 0.26f).coerceIn(0f, 1f)

/** What runs up under the head fades there. [hidden] tells how many px of the list lie above that line. */
internal fun Modifier.fadesUnderTheHead(hidden: () -> Float): Modifier = drawWithCache {
    val far = 34.dp.toPx()
    val whole = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
    val goes = MovableLight.straight(0f to Color.Black, 0.2f to Color.Black, 1f to Color.Transparent)
    onDrawWithContent {
        val from = hidden()
        whole.record {
            this@onDrawWithContent.drawContent()
            if (from > 0f) drawRect(Color.Black, size = Size(size.width, from), blendMode = BlendMode.Clear)
            drawRect(goes.along(0f, from, 0f, from + far), Offset(0f, from), Size(size.width, far), blendMode = BlendMode.DstOut)
        }
        drawLayer(whole)
    }
}
