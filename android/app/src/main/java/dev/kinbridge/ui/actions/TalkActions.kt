package dev.kinbridge.ui.actions

import dev.kinbridge.ui.*
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job

/** What the conversation needs of the view model beyond the [Desk]. */
interface TalkDesk : Desk {
    /** Where the host keeps this turn, read back once more if the phone does not know. Null while it has not arrived there. */
    suspend fun locate(turn: ChatTurnUi): TurnAddress?
    fun launch(doing: Words.Doing, block: suspend () -> Unit): Job
}
/** Something said, by its address. */
data class TurnAddress(val session: Ref, val message: Ref)

/** 对话: what she had in mind, and what she keeps of what was said. */
class TalkActions internal constructor(private val desk: TalkDesk) {
    private fun about(turn: ChatTurnUi, doing: Words.Doing = Words.Doing.ACT, then: (TurnAddress) -> Unit): Job = desk.launch(doing) {
        desk.locate(turn)?.let(then) ?: desk.refuse(Words.notArrived)
    }
    /** What came to her mind before she wrote this: [DialogueState.recalled]. */
    fun recalled(turn: ChatTurnUi): Job = about(turn, Words.Doing.READ) { said ->
        desk.read(TalkRequests.recalled(said.session, said.message, turn.sessionSeq))
    }
    /** What was said in other places and what lies on the shelf: something of it may go along with the next words. */
    fun readAround() = listOf(TalkRequests.elsewhere, ShelfRequests.diary, reads("creations")).forEach { desk.read(it) }
    /** 这次聊别带这条, or do again. */
    fun leaveOut(one: RecalledMemory, out: Boolean = !one.leftOut): Job? {
        val session = desk.state.dialogue.recalled?.session ?: return null.also { desk.outdated() }
        return desk.act(Deed("recalled/${one.memory.ref.raw}", TalkRequests.leaveOut(session, one.memory.ref, out)) { state ->
            state.copy(dialogue = state.dialogue.copy(recalled = state.dialogue.recalled?.let { seen ->
                seen.copy(memories = seen.memories.map { if (it.memory.ref == one.memory.ref) it.copy(leftOut = out) else it }.toImmutableList())
            }))
        })
    }
    /** 好好记着, 先别提, 可以再提 what this turn has left in her memory. [onDone] once she really does. */
    fun remember(turn: ChatTurnUi, act: SaidAct, onDone: () -> Unit = {}) = if (act == SaidAct.FORGET) forget(turn) else about(turn) { said ->
        desk.act(Deed("said/${said.message.raw}", TalkRequests.remember(said.session, said.message, act), said = when (act) {
            SaidAct.TREASURE -> Words.treasured
            SaidAct.HUSH -> Words.hushed
            else -> Words.unhushed
        }, done = { onDone() }))
    }
    /** What was said stays; what she remembers of it goes. */
    fun forget(turn: ChatTurnUi): Job = about(turn) { said ->
        desk.later(Deed("said/${said.message.raw}", TalkRequests.remember(said.session, said.message, SaidAct.FORGET)) { it }, Words.forgotten)
    }
    /** She understood it wrong: this is how it was. */
    fun correct(turn: ChatTurnUi, text: String, onDone: () -> Unit = {}): Job? = text.trim().ifEmpty { null }?.let { right ->
        about(turn, Words.Doing.SAVE) { said ->
            desk.act(Deed("said/${said.message.raw}", TalkRequests.correct(said.session, said.message, right), doing = Words.Doing.SAVE, said = Words.corrected, done = { onDone() }))
        }
    }
}
