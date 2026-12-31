package dev.kinbridge.ui.actions

import dev.kinbridge.ui.*
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/** What the studio needs of the view model beyond the [Desk]. */
interface StudioDesk : Desk {
    fun openTask(id: String?)
    /** Reads the room again at once instead of in a moment. */
    fun lookAgain(id: String)
    /** Words into the room: they wait in the outbox while there is no network, and come back to the field when somebody was faster. */
    fun tell(id: String, text: String, to: Ref?, nod: Boolean): Job?
}

/** 工作室. */
class StudioActions internal constructor(private val desk: StudioDesk) {
    private fun act(task: WorkTask, ask: Ask, then: List<Ask> = listOf(StudioRequests.list), doing: Words.Doing = Words.Doing.ACT, said: String? = null,
        learn: (KinUiState, JsonObject) -> KinUiState = { state, _ -> state }, onDone: () -> Unit = {}, change: (WorkTask) -> WorkTask = { it }) =
        desk.act(Deed("task/${task.ref.raw}", ask, then, doing, said, learn = learn, done = {
            onDone()
            desk.lookAgain(task.ref.raw)
        }) { it.withTask(task.ref, change) })

    /** The same thing tried once more goes under the same number: the host does it once, even if only its answer was lost. */
    private val tried = mutableMapOf<Ask, String>()
    private fun numbered(ask: (request: String) -> Ask): Ask = ask(tried.getOrPut(ask("")) { UUID.randomUUID().toString() })
    private fun arrived(ask: (request: String) -> Ask) { tried -= ask("") }

    /** How far a helper may go in this task: four steps, from asking you each time to a free hand. */
    fun setTier(task: WorkTask, seat: Seat, tier: Tier): Job? {
        val version = task.configVersion ?: desk.state.work.crew?.version
        if (seat.leads || task.confidential || !task.running) return null
        if (version == null) return null.also { desk.outdated(); desk.read(StudioRequests.crew) }
        fun WorkTask.seated(rev: Int) = copy(seats = seats.map { if (it.helper.ref == seat.helper.ref) it.copy(tier = tier, rev = rev) else it }.toImmutableList())
        return act(task, numbered { StudioRequests.seat(task, seat, tier, version, it) },
            learn = { state, answer -> state.withTask(task.ref) { it.seated(answer.int("seatRev") ?: (seat.rev + 1)) } }) { it.seated(seat.rev) }
    }
    /** Only the Claude setting changes. Read the current configuration before writing it back. */
    fun veil(on: Boolean): Job = desk.act(Deed("crew", StudioRequests.veil(JsonObject(emptyMap()), on), listOf(StudioRequests.crew), Words.Doing.SAVE,
        anew = { StudioRequests.veil(desk.ask(StudioRequests.crew).also { require(it.int("configVersion") != null) }, on) }) { it.copy(work = it.work.copy(crew = it.work.crew?.copy(veiled = on))) })
    fun stop(task: WorkTask) = act(task, StudioRequests.stop(task), said = Words.stopping)
    /** One helper's run; the others go on. */
    fun stopRun(task: WorkTask, one: Busy): Job? = one.run?.let { run ->
        act(task, StudioRequests.stopRun(task, run)) { known -> known.copy(busy = known.busy.filterNot { it.run == run }.toImmutableList()) }
    }
    /** 收起来, or 拿出来. */
    fun putAway(task: WorkTask, away: Boolean = true) = act(task, StudioRequests.away(task, away)) { it.copy(away = away) }
    fun rename(task: WorkTask, name: String): Job? = name.trim().takeIf { it.isNotEmpty() && !task.confidential && it != task.title }?.let { said ->
        act(task, StudioRequests.rename(task, said), doing = Words.Doing.SAVE) { it.copy(title = said) }
    }
    /** From now on it asks again for everything. */
    fun clearRules(task: WorkTask) = act(task, StudioRequests.clearRules(task)) { it.copy(rules = persistentListOf()) }

    /** [forTask]: 这件事里都允许, only where [Approval.mayAllowForTask] says so. */
    fun answer(one: Approval, allow: Boolean, forTask: Boolean = false): Job? {
        val task = desk.state.work.tasks.find { it.ref == one.task }
        val live = task?.approvals?.find { it.ref == one.ref }
        if (task == null || live == null || forTask && !live.mayAllowForTask) return null.also { desk.outdated() }
        return act(task, StudioRequests.answer(live, task.generation, allow, forTask)) { it.answered(one.ref) }
    }
    /** [onDone] runs once the answer has arrived. */
    fun reply(one: Question, text: String, tier: Tier? = null, onDone: () -> Unit = {}): Job? {
        val task = desk.state.work.tasks.find { it.ref == one.task } ?: return null.also { desk.outdated() }
        val said = text.trim().ifEmpty { null } ?: return null
        val version = task.configVersion ?: desk.state.work.crew?.version
        val seat = tier?.let {
            val target = task.seats.find { !it.leads && it.helper.ref == one.by.ref }
            if (version == null || target == null || !task.running || task.confidential) return null.also { desk.outdated() }
            target to it
        }
        val ask = { request: String -> StudioRequests.reply(one, task.generation, said, request, seat, version) }
        return act(task, numbered(ask), doing = Words.Doing.SEND, onDone = { arrived(ask); onDone() }) { known ->
            known.copy(questions = known.questions.filterNot { it.ref == one.ref }.toImmutableList())
        }
    }
    /** Opens the answers that were written apart. The words come with the next reading of the room. */
    fun unseal(task: WorkTask, batch: Ref): Job {
        val show = { state: KinUiState -> state.copy(work = state.work.withOpened(task.ref.raw, batch.raw)) }
        return desk.act(Deed("task/${task.ref.raw}", StudioRequests.unseal(task.ref.raw, batch.raw, task.generation), listOf(StudioRequests.list),
            done = { desk.lookAgain(task.ref.raw) }, show = show))
    }

    /** Whether a word to this helper lets it do one thing you would otherwise be asked for: then the screen asks first and passes [tell] a nod. */
    fun needsNod(task: WorkTask, to: Ref?): Boolean = to != null && task.seats.find { it.helper.ref == to }.let { it?.tier ?: tierOf(to) } == Tier.ASK_YOU
    private fun tierOf(helper: Ref) = desk.state.work.crew?.helpers?.find { it.helper.ref == helper }?.tier
    /** To everybody, which is to Kin, or to one helper of those around the table. */
    fun tell(task: WorkTask, text: String, to: Ref? = null, nod: Boolean = false): Job? {
        if (task.confidential) return null
        if (to != null && (!task.together || to.raw != "all" && task.seats.none { it.helper.ref == to && !it.leads })) return null.also { desk.outdated() }
        if (needsNod(task, to) && !nod) return null.also { desk.refuse(Words.nodFirst) }
        return desk.tell(task.ref.raw, text.trim(), to, nod)
    }

    /** 开工. [onDone] gets the new task, which is opened as well. */
    fun launch(new: NewTask, onDone: (Ref) -> Unit = {}): Job? {
        val task = new.task.trim().ifEmpty { null } ?: return null
        if (new.helpers?.isEmpty() == true) return null.also { desk.refuse(Words.pickSomebody) }
        val ask = { request: String -> StudioRequests.launch(new.copy(task = task, name = new.name?.trim()?.ifEmpty { null }), request) }
        return desk.act(Deed(Slow.LAUNCH, numbered(ask), listOf(StudioRequests.list), Words.Doing.SEND, done = { answer ->
            arrived(ask)
            answer.section("work").ref("id")?.let {
                onDone(it)
                desk.openTask(it.raw)
            }
        }))
    }
    fun readCrew() = desk.read(StudioRequests.crew)

    // The way a task went

    fun readPoints(task: WorkTask) = desk.read(StudioRequests.points(task.ref))
    /** What going back to [point] would change: [Room.change], for [Room.changeTo]. */
    fun compare(task: WorkTask, point: Checkpoint) = desk.read(StudioRequests.points(task.ref, point.ref))
    /** Puts the files back to how they were. [Room.before] is the way out of it. */
    fun goBack(task: WorkTask, point: Checkpoint): Job? = goBack(task, point.ref)
    fun undoGoBack(task: WorkTask): Job? = desk.state.work.room?.takeIf { it.task == task.ref }?.before?.let { goBack(task, it) }
    private fun goBack(task: WorkTask, point: Ref): Job? = if (task.confidential) null else act(task, StudioRequests.goBack(task.ref.raw, point.raw), listOf(StudioRequests.points(task.ref)),
        learn = { state, answer -> state.withRoom(task.ref) { it.copy(before = answer.obj("before").ref("tree"), change = null, changeTo = null) } })

    /** 一直做到…: checked after every round, and given up after [atMost] of them. */
    fun setGoal(task: WorkTask, until: String, atMost: Int = 12, onDone: () -> Unit = {}): Job? = until.trim().takeIf { it.isNotEmpty() && !task.confidential }?.let { said ->
        goal(task, StudioRequests.setGoal(task.ref, said, atMost), onDone) { Goal(said, GoalState.WORKING, 0, null, atMost) }
    }
    fun restGoal(task: WorkTask, resting: Boolean) = goal(task, StudioRequests.goal(task.ref, if (resting) StudioRequests.GoalAct.PAUSE else StudioRequests.GoalAct.RESUME)) {
        it?.copy(state = if (resting) GoalState.RESTING else GoalState.WORKING)
    }
    fun dropGoal(task: WorkTask) = goal(task, StudioRequests.goal(task.ref, StudioRequests.GoalAct.CLEAR)) { null }
    private fun goal(task: WorkTask, ask: Ask, onDone: () -> Unit = {}, change: (Goal?) -> Goal?) = desk.act(Deed("goal/${task.ref.raw}", ask, listOf(StudioRequests.goal(task.ref)), Words.Doing.SAVE,
        done = { onDone() }) { state -> state.withRoom(task.ref) { it.copy(goal = change(it.goal)) } })

    /** 存成做法. */
    fun keepRecipe(task: WorkTask, one: Recipe): Job? = if (task.confidential) null else
        desk.act(Deed("recipe/${one.ref.raw}", StudioRequests.keepRecipe(task.ref, one.ref), listOf(StudioRequests.recipes(task.ref)), Words.Doing.SAVE, Words.recipeKept))

    /** What the program of one stretch of work wrote: [Room.output], a page at a time. */
    fun readOutput(task: WorkTask, run: Ref): Job? = if (task.confidential) null else desk.read(StudioRequests.output(task, run, 0))
    fun moreOutput(task: WorkTask): Job? = desk.state.work.room?.takeIf { it.task == task.ref && !task.confidential }?.let { room ->
        desk.read(StudioRequests.output(task, room.outputOf ?: return null, room.outputNext ?: return null))
    }
}

private fun KinUiState.withTask(ref: Ref, change: (WorkTask) -> WorkTask) =
    copy(work = work.copy(tasks = work.tasks.map { if (it.ref == ref) change(it) else it }.sortedBy { it.group }.toImmutableList()))
private fun KinUiState.withRoom(task: Ref, change: (Room) -> Room) =
    copy(work = work.copy(room = work.room?.let { if (it.task == task) change(it) else it }))
private fun WorkTask.answered(approval: Ref): WorkTask = if (approvals.none { it.ref == approval }) this
    else copy(approvals = approvals.filterNot { it.ref == approval }.toImmutableList(), nods = (nods - 1).coerceAtLeast(0))
