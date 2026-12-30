package dev.kinbridge.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.screens.almanac.pages.excuse
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.StudioState
import dev.kinbridge.ui.WorkState
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.glass.LocalShellState
import dev.kinbridge.ui.screens.studio.LeavesByBack
import dev.kinbridge.ui.screens.studio.NewTaskPage
import dev.kinbridge.ui.screens.studio.Plan
import dev.kinbridge.ui.screens.studio.RoomPane
import dev.kinbridge.ui.screens.studio.TaskList
import dev.kinbridge.ui.screens.studio.hushed
import dev.kinbridge.ui.screens.studio.liesUnder
import dev.kinbridge.ui.screens.studio.reachesOut
import dev.kinbridge.ui.screens.studio.rememberRoomDesk
import dev.kinbridge.ui.screens.studio.rememberRoomSlide
import dev.kinbridge.ui.screens.studio.rememberTaskDeeds
import dev.kinbridge.ui.screens.studio.slidesOver
import kotlinx.coroutines.delay

/** 工作室: what they are busy with, and over it the room of one task, which slides in from the right and goes with the finger. */
@Composable
internal fun StudioScreen(s: StudioState, work: WorkState, link: LinkState, vm: KinViewModel) {
    val now by rememberMinute()
    val deeds = rememberTaskDeeds(vm)
    val desk = rememberRoomDesk(vm)
    val slide = rememberRoomSlide()

    // While a room slides away it is still there to be seen.
    var shown by remember { mutableStateOf<WorkTask?>(null) }
    val open = work.tasks.find { it.ref.raw == s.selectedTaskId }?.let { if (s.roomTainted) it.hushed() else it }
    val isOpen = open != null
    LaunchedEffect(open) { if (open != null) shown = open }
    var wasThere by remember { mutableStateOf(isOpen) }
    LaunchedEffect(open?.ref) {
        if (open == null) {
            if (shown != null && !slide.isLeaving) slide.leave()
        } else if (wasThere) slide.stand() else slide.come()
        wasThere = false
    }
    slide.onLeft = {
        shown = null
        vm.selectTask(null)
    }

    val ask = rememberRoomSlide()
    val shell = LocalShellState.current
    val plan = remember { Plan(s.launchDraft) }
    var isAsking by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isAsking) { if (isAsking) ask.come() }
    ask.onLeft = { isAsking = false }
    // The room of the new task comes over the page it was written on.
    LaunchedEffect(open?.ref) {
        if (open == null || !isAsking) return@LaunchedEffect
        delay(700)
        isAsking = false
        ask.hide()
        plan.forget()
    }
    LaunchedEffect(shell.wantsNewTask) {
        if (shell.wantsNewTask) {
            isAsking = true
            shell.wantsNewTask = false
        }
    }

    // A room and the page of a new task end above the dock by themselves.
    LaunchedEffect(slide, ask) { snapshotFlow { maxOf(slide.open, ask.open) }.collect { shell.pane = it } }
    DisposableEffect(shell) { onDispose { shell.pane = 0f } }

    Box(Modifier.fillMaxSize()) {
        TaskList(
            work, now, deeds, s.watchServiceActive,
            // Touched while its room is still on the way out, it comes back.
            { if (it.ref.raw == s.selectedTaskId) slide.come() else vm.selectTask(it.ref.raw) }, { isAsking = true }, vm::olderTasks,
            Modifier.liesUnder(slide).liesUnder(ask).then(if (isOpen && !slide.isLeaving || isAsking && !ask.isLeaving) Modifier.clearAndSetSemantics { } else Modifier),
            excuse = link.excuse(),
        )
        if (isAsking) {
            if (!ask.isLeaving) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
            LeavesByBack(!ask.isLeaving && !isOpen, ask)
            NewTaskPage(work, plan, desk, vm::editLaunchDraft, { vm.tasks.readCrew() }, { ask.leave() }, { }, Modifier.reachesOut(6.dp).liesUnder(slide).slidesOver(ask))
        }
        (open ?: shown)?.let { task ->
            // Beside the glass of a room nothing of the list below can be touched.
            if (!slide.isLeaving) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
            LeavesByBack(isOpen && !slide.isLeaving, slide)
            key(task.ref) {
                RoomPane(
                    task, work.room?.takeIf { it.task == task.ref }, link, s.conflictRequestId, s.filePreview, s.loadingOlderRoom, s.watchServiceActive, now, vm, desk, deeds, { slide.leave() },
                    Modifier.reachesOut(6.dp).slidesOver(slide),
                )
            }
        }
    }
}

/** The time, as exact as people say it. */
@Composable
private fun rememberMinute() = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(60_000 - System.currentTimeMillis() % 60_000)
        value = System.currentTimeMillis()
    }
}
