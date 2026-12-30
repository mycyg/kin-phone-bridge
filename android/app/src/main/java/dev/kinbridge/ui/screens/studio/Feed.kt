package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Busy
import dev.kinbridge.ui.Quota
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.RoomEvent
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.fadesAtItsEnds
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What can be done with the things that stand in a room. */
@Stable
internal class FeedDeeds(
    val open: (WorkFile) -> Unit, val menuOfEvent: (RoomEvent) -> List<MenuItem>, val menuOfBusy: (Busy) -> List<MenuItem>, val menuOfEcho: (Echo.Said) -> List<MenuItem>,
    val unseal: (Ref) -> Unit, val explain: () -> Unit, val older: () -> Unit, val refresh: () -> Unit,
)

/** Lines make room for a new one. */
private val Settling = spring(0.9f, 273f, IntOffset.VisibilityThreshold)

/** How far a room has been read from the host. */
internal enum class Reading { COMING, LATE, THERE, NOT_FOR_HERE }

/** What was said and done, the newest at the bottom; it stays there while more comes, unless one is reading further up. */
@Composable
internal fun Feed(
    parts: List<Part>, reading: Reading, talk: RoomTalk, quotas: Map<String, Quota>, onTheWay: String?, isLoadingOlder: Boolean, hasOlder: Boolean, deeds: FeedDeeds, list: LazyListState,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val turned = remember(parts) { parts.asReversed() }
    val isAtEnd by remember(list) { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 60 } }
    // Answers one has just opened hold still, whatever comes in below them, until one moves on.
    var isHeld by remember(list) { mutableStateOf(false) }
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) isHeld = false } }
    StaysAtTheEnd(parts, isAtEnd && !isHeld, list, onOwn = { isHeld = false }) { arrival -> scope.launch { list.showsTheTopOf(arrival) } }
    // Let go close to the end, it comes to rest at the end.
    LaunchedEffect(list.isScrollInProgress) {
        if (!list.isScrollInProgress && isAtEnd && list.firstVisibleItemScrollOffset > 0) list.animateScrollBy(-list.firstVisibleItemScrollOffset.toFloat())
    }
    LoadsOlder(list, hasOlder && !isLoadingOlder, turned.size, deeds.older)
    val newest = remember(parts) { parts.maxOfOrNull { (it as? Part.Said)?.event?.seq ?: -1L } ?: -1L }
    LaunchedEffect(newest, isAtEnd) { if (isAtEnd && !isHeld && newest > talk.seen) talk.seen = newest }
    // Only a line that comes or goes moves the others softly: what grows by itself has them follow at once.
    val keys = remember(parts) { parts.map { it.key } }
    // What a room begins with stands where it belongs.
    val isFilled = remember { booleanArrayOf(false) }
    var isSettled by remember(keys) { mutableStateOf(!isFilled[0]) }
    SideEffect { isFilled[0] = keys.isNotEmpty() }
    LaunchedEffect(keys) {
        delay(700)
        isSettled = true
    }
    val moving = if (isSettled || isHeld) null else Settling
    Box(modifier) {
        LazyColumn(
            Modifier.fillMaxSize().clipToBounds().fadesAtItsEnds(list), list, PaddingValues(horizontal = 18.dp, vertical = 16.dp), reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.Top),
        ) {
            items(turned, { it.key }, { it::class }) { part ->
                PartLine(
                    part, talk, quotas, onTheWay, deeds,
                    onOpened = {
                        isHeld = true
                        scope.launch { list.showsTheTopOf(part.key) }
                    },
                    onBelow = { height -> if (list.layoutInfo.visibleItemsInfo.any { it.key == part.key }) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset + height) },
                    onHeard = { key ->
                        val at = turned.indexOfFirst { it.key == key }
                        if (at >= 0) scope.launch { list.animateScrollToItem(at) }
                    },
                    Modifier.animateItem(LivingMotion.hush(), moving, LivingMotion.hush()),
                )
            }
            if (isLoadingOlder) item("older") { Waiting(lines = 2) }
        }
        if (parts.isEmpty()) NothingSaid(reading, deeds.refresh)
        ToTheNewest(!isAtEnd && parts.isNotEmpty(), remember(parts, talk.seen) { parts.count { it is Part.Said && !it.event.byYou && it.event.seq > talk.seen } }, Modifier.align(Alignment.BottomEnd)) {
            isHeld = false
            scope.launch { list.animateScrollToItem(0) }
        }
    }
}

@Composable
private fun PartLine(
    part: Part, talk: RoomTalk, quotas: Map<String, Quota>, onTheWay: String?, deeds: FeedDeeds, onOpened: () -> Unit, onBelow: (Int) -> Unit, onHeard: (String) -> Unit, modifier: Modifier,
) {
    when (part) {
        is Part.Day -> DayLine(part.says, modifier)
        is Part.Said -> if (part.event.byYou) OwnLine(part.event.text.orEmpty(), part.event.to, part.event.at, modifier) { deeds.menuOfEvent(part.event) }
            else SpokenLine(part, part.event.by?.let { quotas[it.ref.raw]?.left }, deeds.open, { deeds.menuOfEvent(part.event) }, modifier, onHeard)
        is Part.Did -> StepsLine(part.steps, modifier)
        is Part.Decision -> DecisionLine(part.ok, part.says, modifier, "说说原因".takeIf { part.echo != null && part.echo == talk.lastNo }, deeds.explain)
        is Part.Apart -> ApartRound(part.round, quotas, deeds.menuOfEvent, { deeds.unseal(part.round.batch) }, onOpened, onBelow, modifier)
        is Part.Writing -> WritingRound(part, quotas, modifier)
        is Part.Outcome -> OutcomeLine(part.text, part.files, deeds.open, modifier)
        is Part.Counted -> CountedLine(part.count, part.share, modifier)
        is Part.Working -> WorkingLine(part.busy, quotas[part.busy.helper.ref.raw]?.left, { deeds.menuOfBusy(part.busy) }, modifier)
        is Part.Sent -> OwnLine(part.echo.text, part.echo.to, part.echo.at, modifier, onTheWay) { deeds.menuOfEcho(part.echo) }
    }
}

/** What has just come is read from its beginning, also where it is longer than the room is high. */
private suspend fun LazyListState.showsTheTopOf(key: String) = scroll {
    var since = 0L
    while (true) {
        val now = withFrameMillis { it }
        if (since == 0L) since = now
        val item = layoutInfo.visibleItemsInfo.find { it.key == key } ?: break
        val room = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
        val above = item.offset + item.size - room
        // Drawn, not jumped to: a jump makes the lines of a lazy list fade in anew.
        if (above > 0) scrollBy(above.toFloat())
        // By then it has grown to its full height.
        if (now - since > 700) break
    }
}

/** New lines move the others up while one stands at the end, and wait below while one reads further up. One's own are always seen. */
@Composable
private fun StaysAtTheEnd(parts: List<Part>, isAtEnd: Boolean, list: LazyListState, onOwn: () -> Unit, onArrival: (String) -> Unit) {
    val before = remember(list) { arrayOfNulls<List<Part>>(1) }
    SideEffect {
        val old = before[0]
        if (old === parts) return@SideEffect
        before[0] = parts
        if (old.isNullOrEmpty()) return@SideEffect
        val known = old.mapTo(HashSet()) { it.key }
        val arrived = parts.filter { it.key !in known }
        if (arrived.any { it is Part.Sent }) {
            onOwn()
            list.requestScrollToItem(0)
        } else if (isAtEnd) {
            if (parts.last().key != old.last().key) list.requestScrollToItem(0)
            arrived.lastOrNull { it is Part.Said && !it.event.byYou || it is Part.Outcome }?.let { onArrival(it.key) }
        }
    }
}

@Composable
private fun LoadsOlder(list: LazyListState, isWanted: Boolean, count: Int, onLoad: () -> Unit) {
    if (!isWanted) return
    LaunchedEffect(list, count) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (count > 0 && it >= count - 3) onLoad() }
    }
}

@Composable
private fun NothingSaid(reading: Reading, onAgain: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 20.dp)) {
        when (reading) {
            Reading.COMING -> Waiting(lines = 4)
            Reading.LATE -> Again(onAgain)
            Reading.THERE -> Empty("这里还没有人说话")
            Reading.NOT_FOR_HERE -> Unit
        }
    }
}

/** Reading further up, one gets back to the newest with one press; the number is how many lines have come since. */
@Composable
private fun ToTheNewest(isThere: Boolean, unread: Int, modifier: Modifier, onPress: () -> Unit) {
    val colors = glassColors
    val isReduced = LocalReducedMotion.current
    var isLate by remember { mutableStateOf(false) }
    // It does not flash up while a line that has just come is on its way in.
    LaunchedEffect(isThere) {
        if (isThere) delay(240)
        isLate = isThere
    }
    AnimatedVisibility(
        isLate && isThere, modifier.padding(end = 14.dp, bottom = 10.dp),
        enter = fadeIn(LivingMotion.hush()) + if (isReduced) fadeIn() else scaleIn(LivingMotion.springOf(273f, 26f), 0.8f),
        exit = fadeOut(LivingMotion.hush()) + if (isReduced) fadeOut() else scaleOut(targetScale = 0.8f),
    ) {
        Row(
            Modifier.panel(22.dp, floating = true).glassClickable(22.dp, onClick = onPress)
                .semantics(mergeDescendants = true) { contentDescription = if (unread > 0) "有 $unread 句没看过，回到最新" else "回到最新" }
                .heightIn(min = 44.dp).widthIn(min = 44.dp).padding(horizontal = 13.dp),
            Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) {
            GlassIcon(GlassIcons.ChevronDown, colors.ink, 17.dp)
            if (unread > 0) Words(unread.toString(), style = type.label.withNumerals(), lines = 1)
        }
    }
}
