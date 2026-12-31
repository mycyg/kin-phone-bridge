package dev.kinbridge.ui.screens.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.viewModelScope
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Seat
import dev.kinbridge.ui.TaskState
import dev.kinbridge.ui.Tier
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.ToastHostState
import dev.kinbridge.ui.screens.Notices
import dev.kinbridge.ui.word
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What one can do with a task: the same behind its ··· and on a long press, in the list and in the room. */
@Stable
internal class TaskDeeds(private val vm: KinViewModel, private val notices: ToastHostState, private val mayNotify: () -> Boolean) {
    /** Whose name is a field right now. */
    var renaming: Ref? by mutableStateOf(null)
    private val stopping = mutableMapOf<Ref, Job>()

    private fun known(task: WorkTask) = vm.state.value.work.tasks.find { it.ref == task.ref }

    /** Who may do what is only said once it [holds]: a no from the computer comes later than the press. */
    private fun sayOnce(job: Job, holds: () -> Boolean, say: () -> Unit) {
        vm.viewModelScope.launch {
            job.join()
            if (holds()) say()
        }
    }

    fun refresh() { vm.refresh() }
    fun rename(task: WorkTask, name: String) {
        val before = task.title
        vm.tasks.rename(known(task) ?: return, name) ?: return
        notices.offer("已重命名") { known(task)?.let { vm.tasks.rename(it, before) } }
    }

    /** They may need a while to put down what they hold. Once they have, one word sets them going again. */
    fun stop(task: WorkTask) {
        val job = known(task)?.let(vm.tasks::stop) ?: return
        stopping.put(task.ref, vm.viewModelScope.launch {
            job.join()
            // 正在停下来 has gone again by then.
            delay(3_600)
            withTimeoutOrNull(30_000) { vm.state.first { known(task)?.running != true } }
            if (known(task)?.state != TaskState.STOPPED || task.confidential) return@launch
            notices.offer("任务已停止，已保留现有结果", "继续执行") { known(task)?.let { vm.tasks.tell(it, "继续执行") } }
        })?.cancel()
    }

    fun putAway(task: WorkTask, away: Boolean = true) {
        vm.tasks.putAway(known(task) ?: return, away)
        notices.offer(if (away) "已归档" else "已取消归档") { known(task)?.let { vm.tasks.putAway(it, !away) } }
    }

    fun setTier(task: WorkTask, seat: Seat, tier: Tier) {
        val before = seat.tier
        fun now() = known(task)?.seats?.find { it.helper.ref == seat.helper.ref }
        sayOnce(vm.tasks.setTier(task, seat, tier) ?: return, { now()?.tier == tier }) {
            notices.offer(Words.beside(seat.helper.name, "以后", tier.word)) {
                val same = now()
                if (before != null && same != null) known(task)?.let { vm.tasks.setTier(it, same, before) }
            }
        }
    }

    fun forgetRules(task: WorkTask) {
        sayOnce(vm.tasks.clearRules(known(task) ?: return), { known(task)?.rules?.isEmpty() == true }) { notices.show("已撤销，下次执行前需审批") }
    }

    /** The lines for [task]. What only the room can do comes first, as [more]; put away, the room closes by [onAway]. */
    fun of(task: WorkTask, more: List<MenuItem> = emptyList(), onAway: () -> Unit = {}): List<MenuItem> = buildList {
        addAll(more)
        if (!task.away && !task.confidential && task.state in setOf(dev.kinbridge.ui.TaskState.STOPPED, dev.kinbridge.ui.TaskState.CUT_OFF))
            add(MenuItem("继续执行", GlassIcons.Refresh) { vm.resumeWork(task) })
        val hasMore = more.isNotEmpty()
        if (!task.confidential) add(MenuItem("重命名", GlassIcons.Pencil, opensGroup = hasMore) { renaming = task.ref })
        if (task.away) add(MenuItem("取消归档", GlassIcons.Undo) { putAway(task, false) })
        else if (!task.running) add(MenuItem("归档", GlassIcons.Away) { putAway(task); onAway() })
        if (task.running) add(MenuItem("停止任务", GlassIcons.Stop, isDanger = true) { stop(task) })
    }

    /** The lines for the whole page. */
    fun ofTheStudio(isWatching: Boolean): List<MenuItem> = listOf(watch(isWatching), MenuItem("刷新", GlassIcons.Refresh) { refresh() })

    fun watch(isWatching: Boolean) = MenuItem("任务提醒", GlassIcons.Bell, isChosen = isWatching) {
        vm.watchTask(!isWatching)
        vm.viewModelScope.launch {
            val isDone = withTimeoutOrNull(3_000) { vm.state.first { it.studio.watchServiceActive != isWatching } } != null
            if (isDone && !isWatching && !mayNotify()) notices.offer("请先开启通知权限", "前往设置") { vm.openHouse(HousePage.PHONE) }
            else notices.show(if (!isDone) "操作失败，请重试" else if (isWatching) "已关闭任务提醒" else "已开启任务提醒")
        }
    }
}

@Composable
internal fun rememberTaskDeeds(vm: KinViewModel): TaskDeeds {
    val notices = Notices.current
    val context = LocalContext.current
    return remember(vm, notices, context) { TaskDeeds(vm, notices) { NotificationManagerCompat.from(context).areNotificationsEnabled() } }
}
