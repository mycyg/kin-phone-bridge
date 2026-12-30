package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.GlassSheet
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.fadesAtItsEnds
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** From the edge of a pane to its words. The pages themselves run from edge to edge, so that they leave over the edge. */
internal val PaneSide = 22.dp

/** So little is on some pages that the pane would be a strip. */
private val LeastPage = 220.dp

/**
 * The paper itself, opened. It grows out of its place on the shelf and folds back into it; drawn
 * sideways the next one comes, and the pane takes that one's height on the way.
 *
 * @param leaves what one can leaf through, in the order of the shelf.
 * @param first the one that was touched.
 * @param doubted the page of which somebody says that she is not like that.
 * @param onTurn another one lies open now.
 * @param from the place of the open one on the shelf.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Reader(
    leaves: ImmutableList<Leaf>, first: Int, now: Long, vm: KinViewModel, takesReplies: Boolean, doubted: String?, from: Unfold?,
    menu: (Leaf) -> List<MenuItem>, onTurn: (Leaf) -> Unit, onTalk: (Leaf) -> Unit, close: () -> Unit,
) {
    val pages by rememberUpdatedState(leaves)
    val pager = rememberPagerState(first) { pages.size }
    val haptics = rememberLivingGlassHaptics()
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { at ->
            haptics.tick()
            pages.getOrNull(at)?.let(onTurn)
        }
    }
    val open = leaves[pager.currentPage.coerceIn(leaves.indices)]
    val heights = remember { mutableStateMapOf<String, Int>() }
    // The pane is shown elsewhere and knows nothing of the shelf's nights.
    val nights = LocalNights.current
    GlassSheet(open.headSays(now), close, scrolls = false, menu = if (menu(open).isEmpty()) null else ({ menu(open) }), from = from) {
        HorizontalPager(
            pager, Modifier.weight(1f, fill = false).bleeds(PaneSide).asHighAsItsPage(pager) { pages.getOrNull(it)?.key?.let(heights::get) },
            key = { pages.getOrNull(it)?.key ?: it }, verticalAlignment = Alignment.Top,
        ) { at ->
            pages.getOrNull(at)?.let { leaf ->
                CompositionLocalProvider(LocalNights provides nights) {
                    ReaderPage(leaf, { heights[leaf.key] = it }) { Inside(leaf, now, vm, takesReplies, leaf.key == doubted, close) }
                }
            }
        }
        // While one writes, the keys below wait.
        if (!WindowInsets.isImeVisible) Foot(open, pager) { onTalk(open) }
    }
}

/** One page: it scrolls by itself and tells how high it would like to be. */
@Composable
private fun ReaderPage(leaf: Leaf, onHeight: (Int) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val margin = if (leaf is Leaf.FromDiary) Modifier.marginOfTheDiary() else Modifier
    val grows = if (LocalReducedMotion.current) snap() else LivingMotion.sizes(170f, 24f)
    Column(
        margin.fillMaxWidth().fadesAtItsEnds(scroll).verticalScroll(scroll).onSizeChanged { onHeight(it.height) }.animateContentSize(grows).padding(bottom = 14.dp),
        content = content,
    )
}

/** Talk about it, or go on to the one beside it: where the thumb is. */
@Composable
private fun Foot(leaf: Leaf, pager: PagerState, onTalk: () -> Unit) {
    val scope = rememberCoroutineScope()
    val isReduced = LocalReducedMotion.current
    fun turnTo(page: Int) = scope.launch { if (isReduced) pager.scrollToPage(page) else pager.animateScrollToPage(page, animationSpec = LivingMotion.Sheet) }
    val isSealed = leaf is Leaf.Posted && leaf.isSealed
    if (isSealed && pager.pageCount < 2) return
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        if (!isSealed) LivingGlassButton("和她聊聊", onTalk, icon = GlassIcons.Presence)
        Spacer(Modifier.weight(1f))
        if (pager.pageCount > 1) {
            RoundKey(GlassIcons.Back, "前一页", { turnTo(pager.currentPage - 1) }, isEnabled = pager.currentPage > 0)
            RoundKey(GlassIcons.ChevronRight, "后一页", { turnTo(pager.currentPage + 1) }, isEnabled = pager.currentPage < pager.pageCount - 1)
        }
    }
}

/** Reaches [by] over both sides of the room it was given. */
internal fun Modifier.bleeds(by: Dp): Modifier = layout { measurable, room ->
    val side = by.roundToPx()
    val placed = measurable.measure(room.copy(minWidth = room.minWidth + 2 * side, maxWidth = room.maxWidth + 2 * side))
    layout(placed.width - 2 * side, placed.height) { placed.place(-side, 0) }
}

/** The height goes over from one page to the next exactly as far as the finger has drawn them. */
private fun Modifier.asHighAsItsPage(pager: PagerState, heightOf: (Int) -> Int?): Modifier = layout { measurable, room ->
    val drawn = pager.currentPageOffsetFraction
    val here = heightOf(pager.currentPage) ?: (room.maxHeight * 0.6f).roundToInt()
    val beside = if (drawn == 0f) here else heightOf(pager.currentPage + if (drawn > 0) 1 else -1) ?: here
    val high = lerp(here.toFloat(), beside.toFloat(), abs(drawn)).roundToInt().coerceAtLeast(LeastPage.roundToPx()).coerceIn(room.minHeight, room.maxHeight)
    val placed = measurable.measure(room.copy(minHeight = high, maxHeight = high))
    layout(placed.width, high) { placed.place(0, 0) }
}

/** What each kind can do beyond being read and talked about. Going to its day comes first, what takes something away last. */
internal class LeafWays(
    private val vm: KinViewModel, private val today: LocalDate, private val open: (Leaf) -> Unit, private val talk: (Leaf) -> Unit,
    private val doubt: (Leaf) -> Unit, private val fold: () -> Unit,
) {
    /** On the shelf, held. */
    fun onShelf(leaf: Leaf): List<MenuItem> = buildList {
        val isSealed = leaf is Leaf.Posted && leaf.isSealed
        add(MenuItem(if (isSealed) "看一眼" else "打开", signOf(leaf.kind)) { open(leaf) })
        if (!isSealed && !leaf.isCollection) add(MenuItem("和她聊聊", GlassIcons.Presence) { talk(leaf) })
        addAll(ofBoth(leaf))
        if (leaf is Leaf.OfHer) add(notLikeHer { vm.shelf.takeBackTrait(leaf.trait) })
    }

    /** In the open page, behind its "···". There is room there to say why. */
    fun ofPage(leaf: Leaf): List<MenuItem> = ofBoth(leaf) + if (leaf is Leaf.OfHer) listOf(notLikeHer { doubt(leaf) }) else emptyList()

    private fun notLikeHer(act: () -> Unit) = MenuItem("不像她", GlassIcons.Undo, isDanger = true, opensGroup = true, act = act)

    private fun ofBoth(leaf: Leaf): List<MenuItem> = buildList {
        leaf.day()?.let { day ->
            add(MenuItem("去${Words.sayDay(day, today)}", GlassIcons.Earlier) {
                fold()
                vm.selectDate(day)
                vm.selectAlmanacTab(AlmanacTab.DAYS)
            })
        }
        when (leaf) {
            is Leaf.Wished -> add(MenuItem("放下", GlassIcons.Trash, isDanger = true, opensGroup = true) { fold(); vm.days.letGo(leaf.wish.ref) })
            is Leaf.OneSticker -> add(MenuItem("丢掉这张", GlassIcons.Trash, isDanger = true, opensGroup = true) { fold(); vm.shelf.removeSticker(leaf.sticker) })
            else -> Unit
        }
    }
}

internal fun signOf(kind: PageKind?) = when (kind) {
    null -> GlassIcons.Almanac
    PageKind.CREATION -> GlassIcons.Photo
    PageKind.OUTING -> GlassIcons.Wander
    PageKind.STICKER -> GlassIcons.Sticker
    PageKind.DIARY -> GlassIcons.Diary
    PageKind.LETTER -> GlassIcons.Letter
    PageKind.DREAM -> GlassIcons.Moon
    PageKind.NOTE -> GlassIcons.Moment
    PageKind.TRAIT -> GlassIcons.Heart
}
