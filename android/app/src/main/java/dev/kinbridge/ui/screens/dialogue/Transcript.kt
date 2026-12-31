package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.toToolSteps
import dev.kinbridge.ui.overallStatus
import dev.kinbridge.ui.art.keepsTime
import dev.kinbridge.ui.art.rememberArtTime
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.messageGlass
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.keepLastLine
import dev.kinbridge.ui.theme.withNumerals
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** What lies before the first thing on the phone. */
internal enum class Before { NOTHING, READS, MORE, FAILED, ASLEEP }

/** 今天, what you say, and that she thinks about it. */
private const val FirstWords = 3

/** What has come since one last looked, and which rows have not been set yet. */
@Stable
internal class Seen {
    private val known = HashSet<String>()
    private val fresh = HashSet<String>()
    private val read = HashSet<String>()
    private var answers = emptyList<String>()
    private var last: String? = null
    private var isBegun = false
    var unseen by mutableIntStateOf(0)
        private set

    /** Whether this row has only just come in at the newest end. True once. */
    fun isNew(key: String): Boolean = fresh.remove(key)

    /** [isWatched]: the newest end is in sight. What is there from the beginning counts as read. */
    fun look(rows: List<TalkRow>, isWatched: Boolean) {
        // After a rest the words come back as they were. Only a conversation that has just begun starts with something new.
        val isMore = last != null || rows.size <= FirstWords && rows.none { it.key in known }
        if (isBegun && isMore) rows.takeLastWhile { it.key != last }.forEach { if (it.key !in known) fresh += it.key }
        rows.forEach { known += it.key }
        answers = rows.filter { it is TalkRow.Hers && it.words.isNotEmpty() }.map { it.key }
        if (isWatched || last == null) saw() else unseen = answers.takeLastWhile { it !in read }.size
        last = rows.lastOrNull()?.key
        isBegun = true
    }

    fun saw() {
        read += answers
        unseen = 0
    }
}

/** What was said, hanging from its newest line, so nothing jumps while the glass moves or she writes. */
@Composable
internal fun Transcript(
    rows: ImmutableList<TalkRow>, list: LazyListState, ground: Ground, reach: Reach, before: Before, today: LocalDate, sideOf: (TalkRow.Said) -> HerSide, flight: Flight,
    mist: Mist, deeds: TurnDeeds, seen: Seen, whispers: Whispers, isOpen: Boolean, onOlder: () -> Unit, live: kotlinx.coroutines.flow.StateFlow<dev.kinbridge.network.Writing?>,
) {
    val density = LocalDensity.current
    // The room above the words is only set anew when the pane stands still: while it moves nothing in here is measured.
    var above by remember { mutableStateOf<Dp?>(null) }
    LaunchedEffect(ground, reach) {
        snapshotFlow { if (reach.isResting) ground.hidden else -1f }.distinctUntilChanged().collectLatest {
            if (it < 0f) return@collectLatest
            if (above != null) delay(60)
            above = with(density) { it.toDp() }
        }
    }
    val newest = rows.lastOrNull()?.key
    val stood = remember { arrayOf(newest) }
    val isFollowed = !list.canScrollBackward || rows.lastOrNull() is TalkRow.Mine || !isOpen
    SideEffect {
        if (stood[0] != newest && isFollowed) list.requestScrollToItem(0)
        stood[0] = newest
        seen.look(rows, isOpen && isFollowed)
    }
    LaunchedEffect(list) { snapshotFlow { list.canScrollBackward }.collect { if (!it) seen.saw() } }
    val older by rememberUpdatedState(onOlder)
    LaunchedEffect(list, isOpen, rows.size) {
        if (isOpen) snapshotFlow { list.isNearItsBeginning }.distinctUntilChanged().collect { if (it) older() }
    }
    val isElsewhere = remember(list) { { list.canScrollBackward } }
    val fades = remember(ground) { Modifier.fadesUnderTheHead { ground.hidden } }
    LazyColumn(
        Modifier.fillMaxSize().then(fades).semantics { contentDescription = "说过的话" },
        list, PaddingValues(start = 20.dp, top = (above ?: 0.dp) + 26.dp, end = 20.dp, bottom = 4.dp), reverseLayout = true,
    ) {
        items(rows.size, { rows[rows.lastIndex - it].key }, { rows[rows.lastIndex - it]::class }) { i ->
            val row = rows[rows.lastIndex - i]
            // Only what comes at the newest end makes room for itself; what was read from before simply stands there.
            val isNew = remember(row.key) { seen.isNew(row.key) }
            InkFor(mist, Modifier.fillMaxWidth().then(if (row is TalkRow.Said && row.isWhisper) whispers.air else Modifier)) {
                when (row) {
                    is TalkRow.Day -> DayLine(row.date, today, isNew)
                    is TalkRow.Did -> DidLine(row.says, row.steps, row.status, isNew)
                    is TalkRow.Cleared -> ClearedLine(row.minutes)
                    is TalkRow.Mine -> MyTurn(row, isNew, sideOf(row).isKept, flight, deeds)
                    is TalkRow.Hers -> androidx.compose.foundation.layout.Column {
                        val writing = if (row.isLive && !row.isWhisper) live.collectAsState().value
                            ?.takeIf { it.requestId == row.turn?.requestId } else null
                        val current = row.withReply(writing)
                        if (writing != null) {
                            val steps = remember(writing.toolSteps) { writing.toolSteps.toToolSteps() }
                            Words.toolHeadline(steps, writing.toolSummary)?.let { DidLine(it, steps, steps.overallStatus(), isNew) }
                        }
                        // Keep the handwriting animation mounted when Room confirms the reply.
                        HerTurn(current, isNew, isOpen, sideOf(current), isElsewhere, deeds)
                    }
                }
            }
        }
        item("before", "before") { InkFor(mist, Modifier.fillMaxWidth()) { BeforeLine(before, isEmpty = rows.isEmpty(), onOlder) } }
    }
}

/** Only a few rows before the first one on the phone: time to read on. */
private val LazyListState.isNearItsBeginning: Boolean
    get() = layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 3 }

@Composable
private fun BeforeLine(before: Before, isEmpty: Boolean, onOlder: () -> Unit) {
    when (before) {
        Before.READS -> Waiting(Modifier.padding(bottom = 26.dp), lines = 2)
        Before.FAILED -> Box(Modifier.fillMaxWidth(), Alignment.Center) { Again(onOlder) }
        Before.ASLEEP -> Quiet("电脑上线后可查看更早的对话")
        else -> if (isEmpty) Quiet("还没说过话，从哪儿说起都行。")
    }
}

/** It waits a moment: what is only just being read is not missing. */
@Composable
private fun Quiet(words: String) {
    val there = remember { Animatable(0f) }
    LaunchedEffect(Unit) { there.animateTo(1f, tween(320, 420)) }
    BasicText(
        keepLastLine(words), Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 22.dp).graphicsLayer { alpha = there.value },
        LivingGlassTheme.typography.body.copy(color = LivingGlassTheme.colors.ink2, textAlign = TextAlign.Center),
    )
}

/** Back to the newest line, with the number of those one has not seen. It breathes while she is still writing. */
@Composable
internal fun ToNewest(list: LazyListState, unseen: Int, isWriting: Boolean, onPress: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val far = with(LocalDensity.current) { 180.dp.toPx() }
    val isFar by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 1 || abs(list.firstVisibleItemScrollOffset) > far } }
    val there = animateFloatAsState(if (isFar) 1f else 0f, if (isFar) LivingMotion.Lens else tween(LivingMotion.LeaveMs), label = "newest")
    if (!isFar && there.value <= 0.01f) return
    val time = rememberArtTime(24, if (isWriting) 1f else 0f)
    Box(
        Modifier
            .graphicsLayer {
                alpha = there.value.coerceIn(0f, 1f)
                translationY = (1f - there.value) * 14.dp.toPx()
                scaleX = 0.9f + 0.1f * there.value
                scaleY = scaleX
            }
            .padding(top = 5.dp, end = 2.dp),
        Alignment.TopEnd,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .messageGlass(22.dp)
                .keepsTime(time)
                .drawWithCache {
                    val band = Stroke(1.5.dp.toPx())
                    onDrawBehind {
                        if (isWriting) drawCircle(colors.lum, size.width / 2 - 1.dp.toPx(), style = band, alpha = 0.575f + 0.225f * sin(time.seconds * 2.2f))
                    }
                }
                .glassClickable(22.dp, onClick = onPress)
                .semantics { contentDescription = (if (isWriting) "她在写，" else if (unseen > 0) "有 $unseen 句没看过，" else "") + "回到最新" },
            Alignment.Center,
        ) { GlassIcon(GlassIcons.ChevronDown, colors.ink, 20.dp) }
        if (unseen > 0) Box(
            Modifier.offset(4.dp, (-4).dp).defaultMinSize(18.dp, 18.dp).background(colors.lum, CircleShape).padding(horizontal = 5.dp), Alignment.Center,
        ) {
            BasicText("$unseen", style = LivingGlassTheme.typography.small.withNumerals().copy(color = colors.void, fontSize = 11.sp, lineHeight = 16.sp))
        }
    }
}
