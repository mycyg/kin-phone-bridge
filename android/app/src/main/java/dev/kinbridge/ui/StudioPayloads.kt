package dev.kinbridge.ui

import kotlinx.collections.immutable.*
import kotlinx.serialization.json.*

internal fun JsonObject.isTainted() = flag("tainted") || flag("private") || flag("isTainted")
private fun JsonObject.scopeDenied() = field("canAlwaysAllow") != null && !flag("canAlwaysAllow")
private fun JsonObject.risky() = flag("highRisk") || str("risk", "riskLevel") in setOf("high", "critical")

internal fun JsonObject.approvals(taskId: String = "", parentTainted: Boolean = false,
                                  parentRisk: Boolean = false): ImmutableList<StudioApprovalUi> {
    val rows = rows("pendingApprovals", "approvals", "asks", "pendingAsks", "ask", ".ask") +
        rows("pending").filter { it.str("type", "kind") in setOf("ask", ".ask", "approval") }
    return rows.filter { it.str("status") !in setOf("approved", "denied", "answered", "expired") }.map {
        StudioApprovalUi(it.str("id", "approvalId", "askId", "requestId").orEmpty(),
            it.str("taskId", "roomId") ?: taskId, it.label("summary", "title", "description", "text", "action").orEmpty(),
            parentTainted || isTainted() || it.isTainted() || it.obj("action").isTainted(),
            parentRisk || risky() || it.risky() || it.obj("action").risky(), it.int("priority") ?: 0,
            it.flag("canAlwaysAllow") && !scopeDenied() && !it.obj("action").scopeDenied())
    }.toImmutableList()
}

internal fun JsonObject.parseTasks(): ImmutableList<StudioTaskUi> {
    val data = section("studioActive", "studio")
    val groups = StudioGroup.entries.flatMap { group ->
        data.rows(group.name.lowercase()).map { buildJsonObject { put("state", group.name.lowercase()) } + it }
    }
    val rows = data.field("work", "tasks", "items", "activeTasks", "rooms", "active")
    return ((if (rows is JsonPrimitive) emptyList() else data.rows("work", "tasks", "items", "activeTasks", "rooms", "active")) +
        (data["studioActive"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty() + groups).map { t ->
        val id = t.str("id", "taskId", "roomId").orEmpty()
        val status = t.str("state", "status").orEmpty().lowercase()
        val approvals = t.approvals(id, isTainted() || data.isTainted(), risky() || data.risky())
        val questions = t.entriesOf("pendingQuestions", "questions")
        val group = when {
            t.flag("archived") || status == "archived" -> StudioGroup.ARCHIVED
            status in setOf("done", "completed", "failed", "stopped", "interrupted", "cancelled") -> StudioGroup.DONE
            status.startsWith("waiting") || status in setOf("paused", "ask", "blocked") ||
                t.flag("needsApproval", "needs_approval") || (t.int("pendingApprovalCount", "pending_approval_count") ?: 0) > 0 ||
                approvals.isNotEmpty() || questions.isNotEmpty() -> StudioGroup.WAITING
            else -> StudioGroup.RUNNING
        }
        StudioTaskUi(id, t.str("title", "label", "name", "summary").orEmpty(), status, group, t.isTainted() || data.isTainted() || isTainted(),
            t.int("workerCount", "activeWorkers", "workers") ?: t.rows("workers", "seats").count {
                it.str("state") !in setOf("idle", "done", "disabled")
            }, t.int("generation"), t.int("seatRev"), approvals, questions,
            risky() || data.risky() || t.risky(), (t.entriesOf("results", "result") + t.entriesOf("changes", "diffs") + t.entriesOf("files")).toImmutableList(),
            taskScopeAllowed = !scopeDenied() && !data.scopeDenied() && !t.scopeDenied(),
            sealedBatches = t.rows("blindBatches").filter { it.flag("sealed") }
                .mapNotNull { it.str("batchId") }.toImmutableSet())
    }.sortedBy { it.group }.toImmutableList()
}

internal fun JsonObject.allApprovals(tasks: List<StudioTaskUi>): ImmutableList<StudioApprovalUi> {
    val extra = section("studioActive", "studio").approvals().map { approval ->
        val task = tasks.find { it.id == approval.taskId }
        approval.copy(tainted = approval.tainted || task?.tainted == true, highRisk = approval.highRisk || task?.highRisk == true,
            taskScopeAllowed = approval.taskScopeAllowed && task?.taskScopeAllowed != false)
    }
    return (tasks.flatMap { it.approvals } + extra).groupBy { it.taskId to it.id.ifBlank { it.summary } }
        .values.map { matches -> matches.first().copy(tainted = matches.any { it.tainted }, highRisk = matches.any { it.highRisk },
            taskScopeAllowed = matches.all { it.taskScopeAllowed }) }
        .sortedWith(compareByDescending<StudioApprovalUi> { it.priority }.thenByDescending { it.highRisk }).toImmutableList()
}

internal fun JsonObject.parseSeats(quotas: Entries): ImmutableList<StudioSeatUi> = rows("seats", "workers", "specialists", "seatStates").map {
    val id = it.str("id", "seatId", "cli", "specialistId").orEmpty()
    val quota = quotas.find { row -> row.id == id || row.fields["cli"] == id }
    val q = it.section("quota")
    StudioSeatUi(id, it.str("name", "label", "cli", "specialistId") ?: id, it.str("permission", "permissionLevel", "tier", "mode", "approvalMode").orEmpty(),
        it.int("tier", "permissionTier", "permission"), q.num("used", "quotaUsed") ?: quota?.fields?.get("used")?.toDoubleOrNull(),
        q.num("limit", "quotaLimit", "total") ?: quota?.fields?.get("limit")?.toDoubleOrNull(), it.flag("claudeCnDesensitize"))
}.toImmutableList()

internal fun JsonObject.parseRoom(old: StudioState, older: Boolean = false): StudioState {
    val room = section("room")
    val task = room.section("task")
    val taskId = old.selectedTaskId ?: return old
    val meta = old.tasks.find { it.id == taskId }
    val generation = task.int("generation") ?: old.generation ?: meta?.generation
    val changed = old.generation != null && generation != old.generation
    if (older && changed) return old
    val unsealed = ((if (changed) emptySet() else old.unsealedBatches) +
        room.strings("unsealedBatches", "unsealed")).toImmutableSet()
    val events = room.rows("events", "items", "messages", "tail").map { row ->
        val e = row.section("payload")
        val seq = e.str("seq", "sessionSeq")?.toLongOrNull()
        val batch = e.str("batchId", "blindBatchId") ?: e.obj("blind").str("batchId", "id")
        val type = e.str("type", "kind").orEmpty()
        val blind = batch != null && batch !in unsealed && (e.flag("blind") || e["blind"] is JsonObject ||
            type == "blind" || (batch in meta?.sealedBatches.orEmpty() && e.field("seatIndex", "seatTotal") != null))
        val weave = e.section("weave")
        val knots = weave.rows("knots").map {
            WeaveKnotUi(it.str("text", "claim", "summary").orEmpty(), it.entriesOf("evidence", "quotes"))
        } + weave.rows("claims").map {
            WeaveKnotUi(it.str("summary", "claim", "text").orEmpty(), it.entriesOf("ev", "evidence", "quotes"))
        }
        StudioRoomEventUi(e.str("eventId", "id") ?: seq?.toString() ?: row.hashCode().toString(), seq, type,
            e.str("actor", "author", "specialistId", "seatId", "role").orEmpty(), e.str("text", "message", "content", "body", "summary").orEmpty(),
            batch, blind, knots.ifEmpty {
                listOfNotNull(weave.label("consensus")?.let { WeaveKnotUi(it, persistentListOf()) })
            }.toImmutableList(), e.entriesOf("files", "fileRefs"), e.entriesOf("kinNotes", "notes", "kinNote"))
    }
    val merged = (when {
        changed -> events
        older -> old.roomEvents + events
        else -> events + old.roomEvents
    })
        .distinctBy { it.id }.sortedBy { it.seq ?: Long.MAX_VALUE }
        .map { if (it.blind && it.batchId in unsealed) it.copy(blind = false) else it }.toImmutableList()
    if (older) return old.copy(roomEvents = merged, unsealedBatches = unsealed)
    val tainted = old.roomTainted || isTainted() || room.isTainted() || task.isTainted() || meta?.tainted == true
    val risky = risky() || room.risky() || task.risky() || meta?.highRisk == true
    val scopeAllowed = !scopeDenied() && !room.scopeDenied() && !task.scopeDenied() && meta?.taskScopeAllowed != false
    val pending = when {
        task.field("pendingApprovals", "approvals", "asks", "pending", "pendingAsks", "ask", ".ask") != null ->
            task.approvals(taskId)
        changed -> persistentListOf()
        else -> old.pendingApprovals
    }
    val approvals = pending.filter { it.taskId == taskId }.map { incoming ->
        val known = old.pendingApprovals.find { !changed && it.taskId == taskId && it.id == incoming.id }
        incoming.copy(tainted = tainted || incoming.tainted || known?.tainted == true,
            highRisk = risky || incoming.highRisk || known?.highRisk == true,
            taskScopeAllowed = scopeAllowed && incoming.taskScopeAllowed && known?.taskScopeAllowed != false)
    }.toImmutableList()
    val questions = if (changed || task.field("pendingQuestions", "questions") != null)
        task.entriesOf("pendingQuestions", "questions") else old.pendingQuestions
    val results = (task.entriesOf("results", "result") + task.entriesOf("changes", "diffs")).toImmutableList()
    val seatRev = task.int("seatRev", "seatRevision") ?: if (changed) null else old.seatRev ?: meta?.seatRev
    return old.copy(
        generation = generation, roomTainted = tainted,
        tasks = old.tasks.map {
            if (it.id != taskId) it else it.copy(tainted = tainted, highRisk = risky, taskScopeAllowed = scopeAllowed, approvals = approvals,
                generation = generation, seatRev = seatRev, questions = questions, results = if (results.isNotEmpty() || changed) results else it.results)
        }.toImmutableList(),
        seatRev = seatRev,
        unsealedBatches = unsealed, roomEvents = merged,
        pendingApprovals = approvals, pendingQuestions = questions,
        seats = if (changed || task.field("seats", "workers", "specialists", "seatStates") != null) task.parseSeats(old.quotas) else old.seats,
        outputPages = when {
            changed -> persistentListOf()
            old.outputPages.isEmpty() -> room.entriesOf("outputPages", "outputs")
            else -> old.outputPages
        },
        outputCursor = if (changed) null else old.outputCursor,
        filePreview = if (changed) null else old.filePreview,
    )
}
