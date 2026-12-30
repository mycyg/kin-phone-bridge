package dev.kinbridge.ui.screens.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewModelScope
import dev.kinbridge.ui.Approval
import dev.kinbridge.ui.Busy
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Question
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Tier
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.actions.NewTask
import dev.kinbridge.ui.everyone
import dev.kinbridge.ui.payload
import dev.kinbridge.ui.ref
import dev.kinbridge.ui.str
import dev.kinbridge.ui.glass.ToastHostState
import dev.kinbridge.ui.screens.Notices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What is said and decided in a room: it stands there at once, and is taken back when it did not arrive. */
@Stable
internal class RoomDesk(private val vm: KinViewModel, private val notices: ToastHostState, private val scope: CoroutineScope) {
    private val talks = mutableMapOf<Ref, RoomTalk>()

    fun talkIn(task: Ref): RoomTalk = talks.getOrPut(task) { RoomTalk() }
    private fun known(task: Ref): WorkTask? = vm.state.value.work.tasks.find { it.ref == task }

    fun write(task: Ref, text: String) {
        talkIn(task).text = text
        if (vm.state.value.studio.selectedTaskId == task.raw) vm.editRoomDraft(text)
    }

    /** Brings back what was half written, here or before this page was left. */
    fun takeUp(task: Ref) {
        val state = vm.state.value
        if (state.studio.selectedTaskId != task.raw || state.studio.roomTainted) return
        val talk = talkIn(task)
        val draft = talk.text.ifBlank { state.studio.roomDraft }
        state.dialogue.outboxFailures.find { it.clientRequestId == state.studio.conflictRequestId }?.let {
            val body = payload(it.payloadJson)
            if (body.str("text", "message") == draft.trim()) talk.address(body.ref("target"), writes = false)
        }
        write(task, draft)
    }

    /** 不行, 允许这一次, 这件事里都允许. */
    fun answer(approval: Approval, verdict: Verdict) {
        val talk = talkIn(approval.task)
        val echo = talk.decided(verdict != Verdict.NO, answeredSays(verdict != Verdict.NO, approval.text, verdict == Verdict.FOR_THE_TASK), approval.ref)
        val job = vm.tasks.answer(approval, verdict != Verdict.NO, verdict == Verdict.FOR_THE_TASK) ?: return talk.takeBack(echo)
        scope.launch {
            job.join()
            if (known(approval.task)?.approvals.orEmpty().any { it.ref == approval.ref }) talk.takeBack(echo)
        }
    }

    /** Answers what somebody wanted to know; a wider reach that was asked for is given along with it. */
    fun reply(question: Question, text: String, tier: Tier? = null) {
        val talk = talkIn(question.task)
        val echo = talk.said(text, question.by)
        val job = vm.tasks.reply(question, text) ?: return talk.takeBack(echo)
        write(question.task, "")
        scope.launch {
            job.join()
            val task = known(question.task) ?: return@launch
            if (task.questions.any { it.ref == question.ref }) {
                talk.takeBack(echo)
                if (talk.text.isBlank()) write(question.task, text)
            } else if (tier != null) task.seats.find { it.helper.ref == question.by.ref }?.let { vm.tasks.setTier(task, it, tier) }
        }
    }

    fun needsNod(task: WorkTask, to: Ref?) = vm.tasks.needsNod(task, to)

    fun say(task: WorkTask, text: String, to: Ref?, nod: Boolean) {
        val talk = talkIn(task.ref)
        val isForAll = to == everyone.ref
        val echo = talk.said(text, if (isForAll) everyone else task.seats.find { it.helper.ref == to }?.helper)
        val job = vm.tasks.tell(task, text, to, nod) ?: return talk.takeBack(echo)
        write(task.ref, "")
        scope.launch {
            job.join()
            // Somebody was faster: the words come back to the field.
            if (vm.state.value.studio.let { it.selectedTaskId == task.ref.raw && it.conflictRequestId != null }) {
                talk.takeBack(echo)
                if (talk.text.isBlank()) write(task.ref, text)
            }
        }
    }

    fun unseal(task: WorkTask, batch: Ref) { vm.tasks.unseal(task, batch) }
    fun older() = vm.loadOlderRoom()

    fun halt(task: WorkTask, busy: Busy) {
        val job = vm.tasks.stopRun(task, busy) ?: return
        scope.launch {
            job.join()
            if (known(task.ref)?.busy.orEmpty().none { it.run == busy.run }) notices.show(Words.beside(busy.helper.name, "停下了手上的事"))
        }
    }

    fun read(task: WorkTask, file: WorkFile): Job? = vm.openWorkFile(task.ref.raw, file.ref.raw)
    fun closeFile() { vm.closeWorkFile() }

    /** Hands a new task over. */
    val files get() = vm.studioFiles
    fun launch(new: NewTask, tier: Tier?, onDone: () -> Unit): Job? {
        val attached = files.ready
        return vm.tasks.launch(new.copy(tier = tier, seedReceipts = attached.map { it.id })) {
            attached.forEach(files::remove)
            onDone()
        }
    }
}

@Composable
internal fun rememberRoomDesk(vm: KinViewModel): RoomDesk {
    val notices = Notices.current
    // What was sent is seen through to its end, also when the page is left in the meantime.
    return remember(vm, notices) { RoomDesk(vm, notices, vm.viewModelScope) }
}
