package dev.kinbridge.ui.actions

import dev.kinbridge.ui.Approval
import dev.kinbridge.ui.Question
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Seat
import dev.kinbridge.ui.StudioApprovalUi
import dev.kinbridge.ui.Tier
import dev.kinbridge.ui.WorkState
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.int
import dev.kinbridge.ui.tiers
import kotlinx.serialization.json.*

/** Something to be done, given to the studio. */
data class NewTask(
    val task: String, val name: String? = null,
    /** Where to work, one of [dev.kinbridge.ui.WorkState.places]; without one in a folder made for it. */
    val place: Ref? = null,
    /** Who may take part; without a choice whoever is there. */
    val helpers: List<Ref>? = null,
    /** 各写各的，互不影响: each works on a copy of its own. Only where there is a [place]. */
    val apart: Boolean = false,
    val independent: Boolean = false,
    val tier: Tier? = null,
    val configVersion: Int? = null,
    val seedReceipts: List<String> = emptyList(),
)

internal object StudioRequests {
    val list = reads("work", "includeArchived" to "1")
    fun list(upTo: Int) = if (upTo <= WorkState.PAGE) list else list.copy(query = list.query + ("limit" to upTo.toString()))
    val quotas = reads("orchestrator/quota")
    val crew = reads("orchestrator/config")
    /** The whole setup goes back as it came, but for this; it is refused where it has become another one meanwhile. */
    fun veil(setup: JsonObject, on: Boolean) = sends("orchestrator/config") {
        setup.forEach { (key, value) -> if (key != "configVersion") put(key, value) }
        put("claudeCnDesensitize", on)
        known("expectedConfigVersion", setup.int("configVersion"))
    }
    fun room(workId: String, sinceSeq: Int? = null, limit: Int? = null) =
        reads("work/room", "id" to workId, "sinceSeq" to sinceSeq?.toString(), "limit" to limit?.toString())
    fun points(task: Ref, compare: Ref? = null) = reads("steward/checkpoints", "workId" to task.raw, "tree" to compare?.raw)
    fun goal(task: Ref) = reads("steward/goal", "workId" to task.raw)
    fun recipes(task: Ref) = reads("skills/recipes", "workId" to task.raw)
    fun file(task: String, path: String) = reads("work/file", "id" to task, "file" to path)

    /** Every request names the start of the task it means: the host refuses one that was meant for an earlier one. */
    private fun about(route: String, id: String, generation: Int, more: JsonObjectBuilder.() -> Unit = {}) = sends(route) {
        put("id", id)
        put("expectedGeneration", generation)
        more()
    }
    private fun about(route: String, task: WorkTask, more: JsonObjectBuilder.() -> Unit = {}) = about(route, task.ref.raw, task.generation, more)

    fun resume(task: WorkTask) = about("work/resume", task) { put("requestId", java.util.UUID.randomUUID().toString()) }
    fun stop(task: WorkTask) = about("work/stop", task)
    fun away(task: WorkTask, away: Boolean) = about("work/archive", task) { put("archived", away) }
    fun rename(task: WorkTask, name: String) = about("work/rename", task) { put("label", name) }
    fun stopRun(task: WorkTask, run: Ref) = about("work/cancel-run", task) { put("runId", run.raw) }
    fun clearRules(task: WorkTask) = about("work/allow-rules/clear", task)
    fun unseal(id: String, batch: String, generation: Int) = about("work/unseal", id, generation) { put("batchId", batch) }
    fun output(task: WorkTask, run: Ref, from: Int) = about("work/output", task) {
        put("runId", run.raw)
        put("offset", from)
    }

    private val modes = tiers.entries.associate { (mode, tier) -> tier to mode }
    fun seat(task: WorkTask, seat: Seat, tier: Tier, configVersion: Int, request: String) = about("work/seat", task) {
        put("specialistId", seat.helper.ref.raw)
        put("mode", modes.getValue(tier))
        put("configVersion", configVersion)
        put("expectedSeatRev", seat.rev)
        put("requestId", request)
    }
    /** For the whole task only where the host has offered that; asking for more would be refused, or worse, granted. */
    fun answer(approval: StudioApprovalUi, generation: Int, allow: Boolean, forTask: Boolean) = about("work/answer", approval.taskId, generation) {
        put("approvalId", approval.id)
        put("allow", allow)
        put("scope", if (allow && forTask && approval.canAlwaysAllow) "task" else "once")
    }
    fun answer(approval: Approval, generation: Int, allow: Boolean, forTask: Boolean) = about("work/answer", approval.task.raw, generation) {
        put("approvalId", approval.ref.raw)
        put("allow", allow)
        put("scope", if (allow && forTask && approval.mayAllowForTask) "task" else "once")
    }
    fun reply(question: Question, generation: Int, text: String, request: String,
              seat: Pair<Seat, Tier>? = null, expectedConfigVersion: Int? = null) = about("work/reply", question.task.raw, generation) {
        put("askId", question.ref.raw)
        if (seat != null) putJsonObject("seat") {
            put("specialistId", seat.first.helper.ref.raw)
            put("mode", modes.getValue(seat.second))
            known("expectedConfigVersion", expectedConfigVersion)
            put("expectedSeatRev", seat.first.rev)
        }
        put("requestId", request)
        put("text", text)
    }

    /**
     * A word into the room. Around a table it is for Kin, or for the helper [to]; a task with one helper has no table, and its words go under
     * another name. A helper that asks for every step needs your [nod] for this one. The start of the task and the number of the request are
     * added where the words wait to be sent.
     */
    fun tell(id: String, text: String, together: Boolean, to: Ref?, nod: Boolean) = sends("work/tell") {
        put("id", id)
        if (together) {
            put("text", text)
            known("target", to?.raw)
            put("structuredTarget", true)
            put("approveHuman", to != null && to.raw != "all" && nod)
        } else put("message", text)
    }

    fun launch(new: NewTask, request: String) = sends("work/launch") {
        put("task", new.task)
        if (new.seedReceipts.isNotEmpty()) words("seedReceipts", new.seedReceipts)
        put("round", if (new.independent) "apart" else "together")
        known("expectedConfigVersion", new.configVersion)
        new.tier?.let { tier ->
            val mode = modes.getValue(tier)
            if (new.helpers == null) put("defaultSeatMode", mode)
            else put("seatModes", buildJsonObject { new.helpers.forEach { put(it.raw, mode) } })
        }
        known("label", new.name)
        if (new.place == null) put("scratch", true) else put("folder", new.place.raw)
        new.helpers?.let { helpers -> words("allowedSpecialists", helpers.map { it.raw }) }
        put("enableWorktrees", new.place != null && new.apart)
        put("requestId", request)
    }

    private fun steward(route: String, task: String, more: JsonObjectBuilder.() -> Unit) = sends(route) {
        put("workId", task)
        more()
    }
    fun goBack(task: String, point: String) = steward("steward/checkpoints/restore", task) { put("tree", point) }
    fun setGoal(task: Ref, until: String, atMost: Int) = steward("steward/goal", task.raw) {
        put("action", "set")
        put("condition", until)
        put("maxTurns", atMost)
    }
    enum class GoalAct(internal val key: String) { PAUSE("pause"), RESUME("resume"), CLEAR("clear") }
    fun goal(task: Ref, act: GoalAct) = steward("steward/goal", task.raw) { put("action", act.key) }
    fun keepRecipe(task: Ref, recipe: Ref) = steward("skills/recipes", task.raw) { put("recipeId", recipe.raw) }
}
