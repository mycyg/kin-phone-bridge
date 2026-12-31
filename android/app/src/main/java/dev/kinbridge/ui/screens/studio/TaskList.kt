package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.TaskGroup
import dev.kinbridge.ui.WorkState
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.arrives
import dev.kinbridge.ui.glass.fadesAtItsEnds
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import dev.kinbridge.ui.word
import kotlinx.coroutines.delay

/** So many are read before anybody has scrolled, where most of them are put away. */
private const val MOST_UNASKED = 120

private val shownGroups = listOf(TaskGroup.NEEDS_YOU, TaskGroup.UNDER_WAY, TaskGroup.DONE)

/**
 * What they are busy with: what waits for you first, then what is under way, then what is done.
 *
 * @param excuse why nothing can be known just now.
 * @param onOlder reads further back.
 */
@Composable
internal fun TaskList(
    work: WorkState, now: Long, deeds: TaskDeeds, isWatching: Boolean, onOpen: (WorkTask) -> Unit, onNew: () -> Unit, onOlder: () -> Unit, modifier: Modifier = Modifier,
    excuse: String? = null,
) {
    val list = rememberLazyListState()
    var showsAway by rememberSaveable { mutableStateOf(false) }
    val groups = remember(work.tasks) { work.tasks.distinctBy { it.ref }.groupBy { it.group } }
    val away = groups[TaskGroup.AWAY].orEmpty()
    val foot = LocalShellSpace.current.foot
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    // A name that is changed stays in sight above the keyboard.
    val isWriting = deeds.renaming != null && keyboard > foot
    Column(modifier.fillMaxSize().padding(bottom = if (isWriting) keyboard + 14.dp else 0.dp).reachesOut(6.dp)) {
        ListHead(onNew) { deeds.ofTheStudio(isWatching) }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().fadesAtItsEnds(list, below = false), list,
            PaddingValues(bottom = if (isWriting) 12.dp else foot),
        ) {
            var order = 1
            shownGroups.forEach { group ->
                val tasks = groups[group].orEmpty()
                if (tasks.isEmpty()) return@forEach
                val first = order
                item(group.name) { GroupName(group.word, Modifier.arrives(first).animateItem()) }
                tasks(tasks, first + 1, now, deeds, onOpen)
                order += tasks.size + 1
            }
            if (work.tasks.isEmpty()) item("empty") { NothingYet(isRead = work.crew != null, excuse, onNew, deeds::refresh) }
            if (away.isNotEmpty()) {
                val last = order
                item("away") { AwayLine(away.size.takeUnless { work.hasMore }, showsAway, Modifier.arrives(last).animateItem()) { showsAway = !showsAway } }
                if (showsAway) tasks(away, last + 1, now, deeds, onOpen)
            }
        }
    }
    // At its end the list goes on by itself; one that is all put away would do so without end.
    if (work.hasMore) LaunchedEffect(list, work.upTo) {
        snapshotFlow { !list.canScrollForward && (list.canScrollBackward || work.upTo < MOST_UNASKED) }.collect { if (it) onOlder() }
    }
    // What was opened below the edge of the screen comes into sight.
    val awayAt = shownGroups.sumOf { group -> groups[group]?.let { it.size + 1 } ?: 0 }
    LaunchedEffect(showsAway) {
        if (showsAway && list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it <= awayAt + 1 } == true) {
            delay(60)
            list.animateScrollToItem((awayAt - 3).coerceAtLeast(0))
        }
    }
}

private fun LazyListScope.tasks(tasks: List<WorkTask>, first: Int, now: Long, deeds: TaskDeeds, onOpen: (WorkTask) -> Unit) =
    itemsIndexed(tasks, { _, task -> task.ref.raw }) { index, task -> TaskItem(task, first + index, now, deeds, onOpen) }

@Composable
private fun LazyItemScope.TaskItem(task: WorkTask, order: Int, now: Long, deeds: TaskDeeds, onOpen: (WorkTask) -> Unit) {
    val row = @Composable {
        TaskRow(
            task, now, { deeds.of(task) }, { onOpen(task) },
            renaming = deeds.renaming == task.ref,
            onRenamed = { name ->
                deeds.renaming = null
                if (name != null) deeds.rename(task, name)
            },
        )
    }
    val place = Modifier.arrives(order).animateItem()
    when {
        task.away -> MovesAside("取消归档", GlassIcons.Undo, { deeds.putAway(task, false) }, place, row)
        !task.running && !task.needsYou -> MovesAside("归档", GlassIcons.Away, { deeds.putAway(task) }, place, row)
        else -> Column(place) { row() }
    }
}

@Composable
private fun ListHead(onNew: () -> Unit, menu: () -> List<MenuItem>) {
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, top = 8.dp, end = 2.dp, bottom = 4.dp).arrives(0),
        Arrangement.spacedBy(2.dp), Alignment.CenterVertically,
    ) {
        Words("工作室", Modifier.weight(1f).semantics { heading() }, type.title1.onLight(), lines = 1)
        LivingGlassButton("新任务", onNew, icon = GlassIcons.Plus)
        More("工作室", items = menu)
    }
}

@Composable
private fun GroupName(name: String, modifier: Modifier) =
    Words(name, modifier.padding(start = 14.dp, top = 18.dp, end = 14.dp, bottom = 6.dp).semantics { heading() }, type.label.onLight(), glassColors.ink, 1)

/** 收起来的 2: they unfold where they are. */
@Composable
private fun AwayLine(count: Int?, isOpen: Boolean, modifier: Modifier, onPress: () -> Unit) {
    val colors = glassColors
    val turn = animateFloatAsState(if (isOpen) 90f else 0f, movesBy(LivingMotion.Lens), label = "away")
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .glassClickable(RowCorner, onClick = onPress)
            .semantics { stateDescription = if (isOpen) "已展开" else "已收起" }
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp),
        Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
    ) {
        GlassIcon(GlassIcons.Away, colors.ink2, 17.dp)
        Words(TaskGroup.AWAY.word, style = type.label.onLight(), color = colors.ink2, lines = 1)
        Words(count?.toString().orEmpty(), Modifier.weight(1f), type.label.withNumerals().onLight(), colors.ink2, 1)
        GlassIcon(GlassIcons.ChevronRight, colors.ink3, Modifier.padding(end = 2.dp).graphicsLayer { rotationZ = turn.value })
    }
}

/** Nothing is there: because it has not been read yet, could not be read, or because there really is nothing. */
@Composable
private fun NothingYet(isRead: Boolean, excuse: String?, onNew: () -> Unit, onAgain: () -> Unit) {
    var isLate by remember { mutableStateOf(false) }
    LaunchedEffect(isRead, excuse) {
        delay(if (isRead) 700 else if (excuse != null) 1_600 else 6_000)
        isLate = true
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 24.dp)) {
        when {
            !isLate -> Waiting(lines = 4)
            isRead -> Empty("暂无进行中的任务", action = "新建任务", onAction = onNew)
            excuse != null -> Empty(excuse)
            else -> Again(onAgain)
        }
    }
}

/** Grows where it stands and closes again. */
@Composable
internal fun Grows(isThere: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val isReduced = LocalReducedMotion.current
    AnimatedVisibility(
        isThere, modifier,
        enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 60)),
        exit = if (isReduced) fadeOut(LivingMotion.hush()) else shrinkVertically(tween(210)) + fadeOut(tween(LivingMotion.LeaveMs)),
    ) { content() }
}
