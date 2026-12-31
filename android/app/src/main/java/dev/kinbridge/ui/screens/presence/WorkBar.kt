package dev.kinbridge.ui.screens.presence

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.TaskGroup
import dev.kinbridge.ui.TaskTone
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkState
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.art.WaveBar
import dev.kinbridge.ui.art.WaveMood
import dev.kinbridge.ui.glass.Fades
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.placeGlass

/** What waits for you, then what is being done. */
internal fun WorkState.underWay(): List<WorkTask> = of(TaskGroup.NEEDS_YOU) + of(TaskGroup.UNDER_WAY)

/** The one place where the work of the studio shows here, and only while there is some. Without any its place stays empty: nothing moves up into it. */
@Composable
internal fun WorkBar(
    task: WorkTask?, others: List<WorkTask>, now: Long, onOpen: (WorkTask) -> Unit, onChoose: (WorkTask) -> Unit, modifier: Modifier = Modifier,
) {
    var last by remember { mutableStateOf(task) }
    if (task != null) last = task
    val there = animateFloatAsState(if (task != null) 1f else 0f, movesBy(tween(260)), label = "work")
    val isThere by remember { derivedStateOf { there.value > 0f } }
    Box(modifier.fillMaxWidth().padding(horizontal = 14.dp).heightIn(min = 56.dp)) {
        val shown = last?.takeIf { isThere } ?: return@Box
        Fades({ there.value }) { Bar(shown, others, now, onOpen, onChoose) }
    }
}

@Composable
private fun Bar(task: WorkTask, others: List<WorkTask>, now: Long, onOpen: (WorkTask) -> Unit, onChoose: (WorkTask) -> Unit) {
    val waits = task.tone == TaskTone.WARM
    val part = task.measure.takeUnless { waits }
    val glass = Modifier.placeGlass(28.dp).holdsMenu(task.title) { menu(task, others, onOpen, onChoose) }.glassClickable(28.dp) { onOpen(task) }
    WaveBar(
        task.title, glass, note = task.line, value = part, mood = if (waits) WaveMood.WAITING else WaveMood.BUSY,
        time = if (part == null) Words.taskLasts(task, now) else null,
    )
}

private fun menu(task: WorkTask, others: List<WorkTask>, onOpen: (WorkTask) -> Unit, onChoose: (WorkTask) -> Unit): List<MenuItem> {
    val go = MenuItem("查看任务", GlassIcons.Studio) { onOpen(task) }
    if (others.size < 2) return listOf(go)
    return listOf(go) + others.mapIndexed { i, one -> MenuItem(one.title, detail = one.line, isChosen = one.ref == task.ref, opensGroup = i == 0) { onChoose(one) } }
}
