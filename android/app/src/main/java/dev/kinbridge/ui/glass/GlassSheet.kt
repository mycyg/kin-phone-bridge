package dev.kinbridge.ui.glass

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.kinbridge.ui.art.smoothBetween
import dev.kinbridge.ui.scene.FloatSource
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What a pane from below keeps free under itself: the [keyboard] while it is there, otherwise the [foot] of the screen. */
internal fun sheetInsets(keyboard: WindowInsets, foot: WindowInsets): WindowInsets = keyboard.union(foot.only(WindowInsetsSides.Bottom))

internal fun paneFoot(shell: ShellSpace): Dp = (shell.dockFoot - 8.dp).coerceAtLeast(8.dp)

/** How a pane from below is laid out. */
enum class SheetSize {
    /** As high as what it holds, at most nearly the whole screen. */
    FITS,

    /** Two thirds of the screen: what one changes in it shows in the place above. */
    LEAVES_THE_PLACE,

    /** The whole way up. */
    TALL,
}

/** Where a pane grows from, and goes back to: the card that was touched. */
@Stable
class Unfold {
    internal var bounds: Rect? = null

    /** 0 while the card lies folded in its place, 1 while its pane is open. */
    var share by mutableFloatStateOf(0f)
        internal set
}

@Composable
fun rememberUnfold(): Unfold = remember { Unfold() }

/** Marks the card that [unfold] grows from. While its pane is open, the card itself is not there. */
fun Modifier.unfolds(unfold: Unfold): Modifier = onGloballyPositioned { if (unfold.share == 0f) unfold.bounds = it.boundsInRoot() }
    .graphicsLayer { alpha = 1f - smoothBetween(0f, 0.12f, unfold.share) }

/** One open pane, as its owner last described it. */
@Stable
internal class OpenSheet {
    var title by mutableStateOf("")
    var size by mutableStateOf(SheetSize.FITS)
    var scrolls by mutableStateOf(true)
    var menu by mutableStateOf<(() -> List<MenuItem>)?>(null)
    var close by mutableStateOf({})
    var content by mutableStateOf<@Composable ColumnScope.() -> Unit>({})
    var unfold: Unfold? = null

    /** Its owner has taken it back; it is on its way out. */
    var isLeaving by mutableStateOf(false)
    var open by mutableFloatStateOf(0f)

    /** Its upper edge once it has arrived, in px of the root. */
    var top by mutableFloatStateOf(Float.MAX_VALUE)
}

/** The panes that lie over the page, the last one on top. */
@Stable
class SheetStack {
    internal val sheets = mutableStateListOf<OpenSheet>()

    /** How much of a pane lies over the page, 0..1. */
    val depth: Float get() = sheets.maxOfOrNull { it.open } ?: 0f

    /** The upper edge of the pane that lies on top, in px of the root; far below when there is none. */
    val top: Float get() = sheets.lastOrNull { !it.isLeaving }?.top ?: Float.MAX_VALUE

    /** Whether something is open that wants all the attention. */
    val isOpen: Boolean get() = sheets.any { !it.isLeaving }
}

val LocalSheets: ProvidableCompositionLocal<SheetStack> = staticCompositionLocalOf { SheetStack() }

/**
 * A pane from below, wherever it is called from: it is shown by [SheetHost] over everything. It is
 * there as long as this is in the composition, and leaves in its own time when it is not any more.
 *
 * The whole pane is its handle: it can be pulled down from any line once the list stands at its top.
 *
 * @param close take the pane out of the composition. A pane whose owner does not comes back up.
 * @param scrolls false when [content] scrolls by itself, for example a lazy list.
 * @param menu what stands behind the "···" beside the title. Left out, there is none.
 * @param from the card it grows from and folds back into, instead of coming from below.
 */
@Composable
fun GlassSheet(
    title: String, close: () -> Unit, size: SheetSize = SheetSize.FITS, scrolls: Boolean = true,
    menu: (() -> List<MenuItem>)? = null, from: Unfold? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val stack = LocalSheets.current
    val sheet = remember { OpenSheet() }
    SideEffect {
        sheet.title = title
        sheet.close = close
        sheet.size = size
        sheet.scrolls = scrolls
        sheet.menu = menu
        sheet.unfold = from
        sheet.content = content
    }
    DisposableEffect(stack) {
        sheet.isLeaving = false
        stack.sheets.add(sheet)
        onDispose { sheet.isLeaving = true }
    }
}

/**
 * Shows the open panes. Stands once, at the root, under the menu.
 *
 * @param coveredBy how much lies over the topmost pane, 0..1: an open menu.
 */
@Composable
fun SheetHost(stack: SheetStack, modifier: Modifier = Modifier, coveredBy: () -> Float = { 0f }) {
    Box(modifier.fillMaxSize()) {
        val top = stack.sheets.lastOrNull { !it.isLeaving }
        stack.sheets.forEachIndexed { index, sheet ->
            key(sheet) {
                val above = { max(coveredBy(), stack.sheets.drop(index + 1).maxOfOrNull { it.open } ?: 0f) }
                SheetPane(sheet, isOnTop = sheet === top, above) { stack.sheets.remove(sheet) }
            }
        }
    }
}

@Composable
private fun SheetPane(sheet: OpenSheet, isOnTop: Boolean, above: () -> Float, gone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val rise = remember { Rise(scope) }
    val shell = LocalShellSpace.current
    rise.isReduced = LocalReducedMotion.current
    rise.density = LocalDensity.current.density
    val unfold = sheet.unfold?.takeIf { it.bounds != null && !rise.isReduced }
    rise.foldsBack = unfold != null
    LaunchedEffect(sheet.isLeaving) { if (sheet.isLeaving) rise.leave(gone) else rise.come() }
    LaunchedEffect(rise) {
        snapshotFlow { rise.open }.collect {
            sheet.open = it
            sheet.unfold?.share = it
        }
    }
    DisposableEffect(sheet) { onDispose { sheet.unfold?.share = 0f } }
    var asksToLeave by remember { mutableIntStateOf(0) }
    fun leave() {
        asksToLeave++
        sheet.close()
    }
    // Whoever does not take it away gets it back.
    LaunchedEffect(asksToLeave) {
        if (asksToLeave > 0) {
            delay(160)
            if (!sheet.isLeaving) rise.come()
        }
    }
    rise.onLetGo = { velocity -> if (rise.letGo(velocity)) leave() }
    LeavesByBack(isOnTop && !sheet.isLeaving, rise) { leave() }

    Scrim(rise, isOpen = !sheet.isLeaving, close = ::leave)
    val place = remember { PanePlace(sheet, rise) }
    val uncovered = remember(place) { FloatSource { 1f - place.above() } }
    place.card = unfold?.bounds
    place.above = above
    val foot = sheetInsets(WindowInsets.ime, WindowInsets(bottom = paneFoot(shell))).union(shellSides())
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = shell.head + 10.dp).windowInsetsPadding(foot), Alignment.BottomCenter) {
        val most = maxHeight
        val height = when (sheet.size) {
            SheetSize.FITS -> Modifier.heightIn(max = most)
            SheetSize.LEAVES_THE_PLACE -> Modifier.heightIn(max = most * 0.66f)
            SheetSize.TALL -> Modifier.heightIn(min = most, max = most)
        }
        Column(
            Modifier
                .padding(horizontal = 8.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .then(height)
                .comesToItsPlace(place)
                .graphicsLayer { if (rise.isReduced) alpha = rise.open }
                .stepsBack(above)
                .risingGlass(32.dp, uncovered)
                .growsInItsPlace(place)
                .pointerInput(Unit) { detectTapGestures { } }
                .nestedScroll(rise.nested)
                .draggable(rememberDraggableState { rise.follow(it) }, Orientation.Vertical, onDragStopped = { rise.onLetGo(it) })
                .then(if (isOnTop) Modifier else Modifier.clearAndSetSemantics { })
                .semantics {
                    paneTitle = sheet.title
                    dismiss { leave(); true }
                }
                .graphicsLayer { if (place.card != null) alpha = smoothBetween(0.15f, 0.65f, rise.open) },
        ) {
            Grip(Modifier.align(Alignment.CenterHorizontally))
            SheetHead(sheet, ::leave)
            SheetBody(sheet)
        }
    }
}

/** What the two halves of a pane's motion tell each other: the glass moves and changes its size, what it holds is measured once. */
@Stable
private class PanePlace(val sheet: OpenSheet, val rise: Rise) {
    var card: Rect? = null
    var above: () -> Float = { 0f }

    /** How the pane will lie when it has arrived. */
    var constraints by mutableStateOf(Constraints())
    var whole = IntSize.Zero
}

/** Up from below, or out of the card and back into it. Moves in the layout, so that the glass cut from the place comes along. */
private fun Modifier.comesToItsPlace(place: PanePlace): Modifier = layout { measurable, constraints ->
    place.constraints = constraints
    val glass = measurable.measure(Constraints())
    val whole = place.whole
    val rise = place.rise
    layout(whole.width, whole.height) {
        val card = place.card
        val here = coordinates?.positionInRoot()
        if (here != null) place.sheet.top = here.y
        val sides = (whole.width - glass.width) / 2
        if (card == null || here == null) {
            rise.way = ((coordinates?.findRootCoordinates()?.size?.height ?: whole.height) - (here?.y ?: 0f)).coerceAtLeast(1f)
            glass.place(sides, if (rise.isReduced) 0 else (rise.away * rise.way).roundToInt())
        } else {
            // The upper edge is what the finger holds.
            rise.way = (card.top - here.y).coerceAtLeast(160.dp.toPx())
            glass.place(((card.left - here.x) * rise.away).roundToInt() + if (rise.away <= 0f) sides else 0, ((card.top - here.y) * rise.away).roundToInt())
        }
    }
}

private fun Modifier.growsInItsPlace(place: PanePlace): Modifier = layout { measurable, _ ->
    val whole = measurable.measure(place.constraints)
    place.whole = IntSize(whole.width, whole.height)
    val card = place.card
    val away = place.rise.away
    val behind = (place.above() * 10.dp.toPx()).roundToInt()
    val width = if (card == null) whole.width else lerp(whole.width.toFloat(), card.width, away).roundToInt()
    val height = if (card == null) whole.height else lerp(whole.height.toFloat(), card.height, away).roundToInt()
    layout((width - 2 * behind).coerceAtLeast(1), height.coerceAtLeast(1)) { whole.place(-behind, 0) }
}

@Composable
private fun SheetHead(sheet: OpenSheet, leave: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val menus = LocalMenus.current
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Title(sheet.title, type.title3.copy(fontSize = 22.sp, lineHeight = 30.sp), Modifier.weight(1f).padding(vertical = 6.dp).semantics { heading() }, lines = 2)
        sheet.menu?.let { lines -> RoundKey(GlassIcons.More, "更多", { menus.open(sheet.title, items = lines) }) }
        RoundKey(GlassIcons.ChevronDown, "收起", leave)
    }
}

@Composable
private fun ColumnScope.SheetBody(sheet: OpenSheet) {
    if (!sheet.scrolls) {
        Column(Modifier.weight(1f, fill = sheet.size == SheetSize.TALL).padding(start = 22.dp, end = 22.dp, bottom = 18.dp), Arrangement.spacedBy(12.dp), content = sheet.content)
        return
    }
    val scroll = rememberScrollState()
    Column(
        Modifier
            .weight(1f, fill = false)
            .fadesAtItsEnds(scroll)
            .verticalScroll(scroll)
            .padding(start = 22.dp, top = 4.dp, end = 22.dp, bottom = 22.dp),
        Arrangement.spacedBy(12.dp), content = sheet.content,
    )
}
