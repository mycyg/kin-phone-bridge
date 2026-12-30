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
        notices.offer("改好了") { known(task)?.let { vm.tasks.rename(it, before) } }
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
            notices.offer("停下了，做到的都留着", "接着做") { known(task)?.let { vm.tasks.tell(it, "接着做") } }
        })?.cancel()
    }

    fun putAway(task: WorkTask, away: Boolean = true) {
        vm.tasks.putAway(known(task) ?: return, away)
        notices.offer(if (away) "收起来了" else "拿出来了") { known(task)?.let { vm.tasks.putAway(it, !away) } }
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

    /** This setting applies to Claude across tasks, so it says what holds from now on, and can be taken back. */
    fun veil(on: Boolean) {
        sayOnce(vm.tasks.veil(on), { vm.state.value.work.crew?.veiled == on }) {
            notices.offer(if (on) "发给 Claude 之前，先遮掉私密的内容" else "Claude 的隐私设置已更新") { vm.tasks.veil(!on) }
        }
    }

    fun forgetRules(task: WorkTask) {
        sayOnce(vm.tasks.clearRules(known(task) ?: return), { known(task)?.rules?.isEmpty() == true }) { notices.show("收回了，下次再碰到会先问你") }
    }

    /** The lines for [task]. What only the room can do comes first, as [more]; put away, the room closes by [onAway]. */
    fun of(task: WorkTask, more: List<MenuItem> = emptyList(), onAway: () -> Unit = {}): List<MenuItem> = buildList {
        addAll(more)
        if (!task.away && !task.confidential && task.state in setOf(dev.kinbridge.ui.TaskState.STOPPED, dev.kinbridge.ui.TaskState.CUT_OFF))
            add(MenuItem("接着做", GlassIcons.Refresh) { vm.resumeWork(task) })
        val hasMore = more.isNotEmpty()
        if (!task.confidential) add(MenuItem("改名", GlassIcons.Pencil, opensGroup = hasMore) { renaming = task.ref })
        if (task.away) add(MenuItem("拿出来", GlassIcons.Undo, "回到列表里") { putAway(task, false) })
        else if (!task.running) add(MenuItem("收起来", GlassIcons.Away, "还在列表最下面") { putAway(task); onAway() })
        if (task.running) add(MenuItem("停下", GlassIcons.Stop, "做到的都留着", isDanger = true) { stop(task) })
    }

    /** The lines for the whole page. */
    fun ofTheStudio(isWatching: Boolean): List<MenuItem> = listOf(watch(isWatching), MenuItem("再看一眼", GlassIcons.Refresh) { refresh() })

    fun watch(isWatching: Boolean) = MenuItem("盯着，有事就告诉我", GlassIcons.Bell, isChosen = isWatching) {
        vm.watchTask(!isWatching)
        vm.viewModelScope.launch {
            val isDone = withTimeoutOrNull(3_000) { vm.state.first { it.studio.watchServiceActive != isWatching } } != null
            if (isDone && !isWatching && !mayNotify()) notices.offer("通知关着，叫不到你", "去打开") { vm.openHouse(HousePage.PHONE) }
            else notices.show(if (!isDone) "没成，再试一次" else if (isWatching) "不盯着了" else "好，有事就告诉你")
        }
    }
}

@Composable
internal fun rememberTaskDeeds(vm: KinViewModel): TaskDeeds {
    val notices = Notices.current
    val context = LocalContext.current
    return remember(vm, notices, context) { TaskDeeds(vm, notices) { NotificationManagerCompat.from(context).areNotificationsEnabled() } }
}
