package dev.kinbridge.ui

import dev.kinbridge.ui.actions.Ask
import dev.kinbridge.ui.actions.StudioRequests
import kotlinx.collections.immutable.*
import kotlinx.serialization.json.*
import java.time.ZoneId

internal fun JsonObject.isTainted() = str("tainted") !in setOf(null, "false") || flag("private") || flag("isTainted")
private fun JsonObject.scopeDenied() = field("canAlwaysAllow") != null && !flag("canAlwaysAllow")
private fun JsonObject.risky() = flag("highRisk") || str("risk", "riskLevel") in setOf("high", "critical")

internal fun JsonObject.approvals(taskId: String = "", parentTainted: Boolean = false,
                                  parentRisk: Boolean = false): ImmutableList<StudioApprovalUi> {
    val rows = rows("pendingApprovals", "approvals", "asks", "pendingAsks", "ask", ".ask").ifEmpty {
        if (taskId.isNotEmpty()) rows("waiting") else emptyList()
    } +
        rows("pending").filter { it.str("type", "kind") in setOf("ask", ".ask", "approval") }
    return rows.filter { it.str("kind") != "question" && it.str("status") !in setOf("approved", "denied", "answered", "expired") }.map {
        StudioApprovalUi(it.str("id", "approvalId", "askId", "requestId").orEmpty(),
            it.str("taskId", "roomId") ?: taskId, it.label("summary", "title", "description", "text", "action").orEmpty(),
            parentTainted || isTainted() || it.isTainted() || it.obj("action").isTainted(),
            parentRisk || risky() || it.risky() || it.obj("action").risky(), it.int("priority") ?: 0,
            it.flag("canAlwaysAllow") && !scopeDenied() && !it.obj("action").scopeDenied())
    }.toImmutableList()
}

private fun JsonObject.questionRows() =
    rows("asks").filter { it.str("kind") == "question" } + rows("pendingQuestions", "questions")

private fun JsonObject.questionEntries() = questionRows().map { it.entry() }.distinctBy { it.id }.toImmutableList()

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
        val questions = t.questionEntries()
        val group = when {
            t.flag("archived") || t.field("archivedAt") != null || status == "archived" -> StudioGroup.ARCHIVED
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

private fun List<JsonObject>.retractedSeqs() = mapNotNull {
    val row = it.section("payload")
    if (row.flag("retracted")) row.str("seq", "sessionSeq")?.toLongOrNull() else null
}.toSet()

internal fun JsonObject.parseRoom(old: StudioState, older: Boolean = false): StudioState {
    val room = section("room")
    val task = room.section("task")
    val taskId = old.selectedTaskId ?: return old
    val meta = old.tasks.find { it.id == taskId }
    val generation = task.int("generation") ?: old.generation ?: meta?.generation
    val changed = room.flag("reset") || old.generation != null && generation != old.generation
    if (older && changed) return old
    val unsealed = ((if (changed) emptySet() else old.unsealedBatches) +
        room.strings("unsealedBatches", "unsealed")).toImmutableSet()
    val rows = room.rows("events", "messages", "items", "tail")
    val retracted = rows.retractedSeqs()
    val events = rows.map { row ->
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
        .filterNot { it.seq in retracted }
        .distinctBy { it.id }.sortedBy { it.seq ?: Long.MAX_VALUE }
        .map { if (it.blind && it.batchId in unsealed) it.copy(blind = false) else it }.toImmutableList()
    if (older) return old.copy(roomEvents = merged, unsealedBatches = unsealed)
    val tainted = old.roomTainted || isTainted() || room.isTainted() || task.isTainted() || meta?.tainted == true
    val risky = risky() || room.risky() || task.risky() || meta?.highRisk == true
    val scopeAllowed = !scopeDenied() && !room.scopeDenied() && !task.scopeDenied() && meta?.taskScopeAllowed != false
    val pending = when {
        task.field("pendingApprovals", "approvals", "asks", "pending", "pendingAsks", "ask", ".ask", "waiting") != null ->
            task.approvals(taskId)
        changed || task.field("pendingApprovalCount") != null -> persistentListOf()
        else -> old.pendingApprovals
    }
    val approvals = pending.filter { it.taskId == taskId }.map { incoming ->
        val known = old.pendingApprovals.find { !changed && it.taskId == taskId && it.id == incoming.id }
        incoming.copy(tainted = tainted || incoming.tainted || known?.tainted == true,
            highRisk = risky || incoming.highRisk || known?.highRisk == true,
            taskScopeAllowed = scopeAllowed && incoming.taskScopeAllowed && known?.taskScopeAllowed != false)
    }.toImmutableList()
    val questions = if (changed || task.field("pendingQuestions", "questions", "asks", "pendingApprovalCount") != null)
        task.questionEntries() else old.pendingQuestions
    val results = (task.entriesOf("results", "result") + task.entriesOf("changes", "diffs")).toImmutableList()
    val seatRev = task.int("seatRev", "seatRevision") ?: if (changed) null else old.seatRev ?: meta?.seatRev
    return old.copy(
        generation = generation, roomTainted = tainted,
        tasks = old.tasks.map {
            if (it.id != taskId) it else it.copy(state = task.str("state", "status") ?: it.state,
                group = when {
                    task.flag("archived") || task.field("archivedAt") != null || task.str("state", "status") == "archived" -> StudioGroup.ARCHIVED
                    task.oneOf(taskStates, "state", "status")?.let { state -> state != TaskState.RUNNING } == true -> StudioGroup.DONE
                    approvals.isNotEmpty() || questions.isNotEmpty() -> StudioGroup.WAITING
                    task.field("state", "status") != null -> StudioGroup.RUNNING
                    else -> it.group
                }, tainted = tainted, highRisk = risky, taskScopeAllowed = scopeAllowed, approvals = approvals,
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

// Typed readers for the studio.

/** Who an id stands for; null where nobody is named. */
internal fun helper(id: String?): Helper? = id?.trim()?.lowercase()?.takeIf(String::isNotEmpty)?.let { Helper(Ref(id), Words.helperName(it), Words.helperLetter(it)) }
internal val kinHelper = Helper(Ref("kin"), Words.helperName("kin"), Words.helperLetter("kin"))
/** All of them at once. The host routes this target to the whole room. */
internal val everyone = Helper(Ref("all"), Words.helperName("all"), Words.helperLetter("all"))
private val Helper.isKin get() = name == kinHelper.name
private fun JsonObject.helpers(vararg keys: String) = keys.flatMap { key -> (field(key) as? JsonArray).orEmpty().mapNotNull { helper(it.scalar()) } }.distinct()

internal val tiers = mapOf("human-approve" to Tier.ASK_YOU, "kin-approve" to Tier.ASK_KIN, "auto" to Tier.FREE_HERE, "yolo" to Tier.FREE)
private val taskStates = mapOf("running" to TaskState.RUNNING, "done" to TaskState.DONE, "completed" to TaskState.DONE, "stopped" to TaskState.STOPPED,
    "archived" to TaskState.DONE, "cancelled" to TaskState.STOPPED, "failed" to TaskState.FAILED, "interrupted" to TaskState.CUT_OFF)

/** What the host lets one see of a request is not always enough to repeat it safely: these stay with a single yes. */
private val dangerous = listOf(
    """\brm\s+(?:-\w+\s+)*(?:-[a-z]*r\w*|--recursive)\b|\bgit\s+(?:push\b|reset\b[^;&|\n]*--hard\b|clean\b[^;&|\n]*-[a-z]*f)""",
    """\b(?:sudo|launchctl|diskutil|mkfs|chmod|chown)\b|\bdd\s+(?:if|of)=|\b(?:curl|wget)\b[^;\n]*\|\s*(?:/\S+/)?(?:ba)?sh\b|>\s*/(?:etc|System|Library)\b""",
    """(?:^|[\W_])gate(?:$|[\W_])|outside[-_ ]+(?:the[-_ ]+)?workspace|门禁|工作区外|超出工作区|(?:^|[\s:/])\.\./""",
    """(?:^|[\s/:=])(?:\.(?:ssh|aws|gnupg|kube|password-store|kin-sensitive|netrc|npmrc|pypirc|env)\b|id_(?:rsa|ed25519|ecdsa)|wechat-archive\.(?:json|sqlite3)|credentials\.json|cookies\.sqlite)|\.(?:pem|key|p12|pfx|sqlite-wal|sqlite-shm)\b|keystore""",
    """library/keychains|\.config/gh|\.codex/auth\.json|\.claude/\.credentials|\.gemini/antigravity-cli/antigravity-oauth-token|/etc/(?:shadow|master\.passwd)|/var/db/dslocal""",
).map { Regex(it, RegexOption.IGNORE_CASE) }

internal fun mayRepeat(vararg said: String?): Boolean {
    val text = said.filterNotNull().joinToString("\n").replace(Regex("""['"\\]"""), "")
    return "@kin-ref:" !in text && dangerous.none { it.containsMatchIn(text) }
}

private val checks = mapOf("pass" to Check.PASSED, "passed" to Check.PASSED, "needs_revision" to Check.NEEDS_CHANGES,
    "worktree_merge_conflict" to Check.CLASHED, "failed" to Check.FAILED, "interrupted" to Check.CUT_SHORT)

/** A helper's stretch of work. The host lists it twice, with more or less said; the first account of each helper counts. */
private fun JsonObject.runs(): List<JsonObject> =
    (rows("doing") + rows("activeRuns")).filter { it.str("state") != "ended" }.asReversed().associateBy { it.str("specialistId") }.values.toList()

/** Everything that waits for a nod, each once. What the host tells of it in several places is put together. */
private fun JsonObject.asked(): List<JsonObject> {
    val told = rows("waiting") + rows("asks").filter { it.str("kind") != "question" } + rows("pendingApproval") + rows("pendingApprovals", "approvals")
    val asks = linkedMapOf<Any, JsonObject>()
    for (ask in told) (ask.str("id", "approvalId", "requestId") ?: ask).let { asks[it] = asks[it]?.let { known -> both(known, ask) } ?: ask }
    return asks.values.toList()
}

private fun JsonObject.title() = str("summary", "question", "title", "description").orEmpty()
/** Word for word, with every blank it has. */
private fun JsonObject.detail() = (field("fullDetail", "detail") as? JsonPrimitive)?.contentOrNull.orEmpty()
private val cutOff = pattern("""(?:…|\.{3})\s*$""")
/** The same request out of two places. What only one of them says is kept. */
private fun both(one: JsonObject, other: JsonObject): JsonObject {
    val title = one.title().ifEmpty { other.title() }
    val detail = listOf(one.detail(), other.detail(), if (other.title() in title) "" else other.title()).reduce { all, text ->
        if (text.replace(cutOff, "") in all) all else if (all.replace(cutOff, "") in text) text else "$all\n$text"
    }
    return JsonObject(one + other + mapOf("summary" to JsonPrimitive(title), "fullDetail" to JsonPrimitive(detail)))
}

private fun JsonObject.parseApproval(task: Ref, confidential: Boolean, runs: List<JsonObject>, folder: String?): Approval? {
    val ref = ref("id", "approvalId", "askId", "requestId") ?: return null
    val title = title()
    val waits = runs.find { run -> run.rows("waits").any { it.str("approvalId") == ref.raw } }
    val by = helper(str("specialistId") ?: waits?.str("specialistId") ?: Words.signature(title))
    if (confidential) return Approval(ref, task, by, Words.askSays(by, null, null), null, null, mayAllowForTask = false, isTold = false)
    val says = Requests.says(Request(str("tool", "toolName"), title, detail(), str("plain"), str("means")), folder, by?.name)
    val asksEachTime = isTainted() || risky() || scopeDenied() || says.isForOnce || !mayRepeat(str("tool", "toolName"), title, str("detail"), str("fullDetail"))
    return Approval(
        ref, task, by, Words.wants(by, says.does), says.then, says.command?.let(::Verbatim),
        mayAllowForTask = flag("canAlwaysAllow") && !asksEachTime, asksEachTime,
        // A title that is general, or that cannot be checked, or about what cannot be undone, does not tell it: that has to be seen.
        isTold = !says.isOpen && (says.command != null || !says.isGeneral),
    )
}

private fun JsonObject.parseQuestion(task: Ref, confidential: Boolean): Question? {
    val text = str("question", "text", "message")
    return Question(ref("askId", "id", "questionId") ?: return null, task, helper(str("specialistId") ?: Words.signature(text)) ?: kinHelper,
        if (confidential) null else Words.asWritten(text), oneOf(tiers, "proposedMode"))
}

private fun JsonObject.parseBusy(asks: Set<String>, confidential: Boolean, zone: ZoneId): Busy? {
    val id = str("specialistId")
    val wait = rows("waits").firstOrNull()
    val says = Words.waitSays(id, wait?.str("kind"), wait?.str("approvalId") in asks, wait?.str("to"))
        ?: Words.runSays(id, str("state"), str("role"), if (confidential) null else obj("progress").str("text"))
    return Busy(helper(id) ?: return null, says, time(zone, "startedAt"), time(zone, "lastActivityAt", "startedAt"), ref("runId"))
}

/** How far a running task has come, 0 to 1, or null when nothing in it can be counted. */
private fun JsonObject.measure(blind: BlindBatch?, sealed: BlindBatch?, runs: List<JsonObject>): Float? {
    val plan = obj("crew").rows("tasks").filter { it.str("status") != "deleted" }
    val measured = num("progressPct")?.let { (if (it > 0 && it < 1) it else it / 100).toFloat() }
        ?: (blind ?: sealed)?.takeIf { it.seats > 0 }?.let { it.written / it.seats.toFloat() }
        ?: (listOf(str("progress")) + runs.map { it.obj("progress").str("text") }).firstNotNullOfOrNull(Words::fractionIn)
        ?: plan.takeIf { it.isNotEmpty() }?.let { steps -> steps.count { it.str("status") == "completed" } / steps.size.toFloat() }
    return measured?.takeIf { it in 0f..1f }
}

private fun JsonObject.taskRows() = section("studioActive", "studio").rows("work", "tasks", "items", "activeTasks", "studioActive")

/** The folders tasks have worked in, the latest first. What a confidential one works on is not told, not even by a folder's name. */
internal fun JsonObject.parsePlaces(old: ImmutableList<Place>): ImmutableList<Place> {
    val rows = taskRows()
    if (rows.none { it.field("folder") != null }) return old
    return rows.filterNot { isTainted() || it.isTainted() || it.flag("scratch") }.sortedByDescending { it.str("started").orEmpty() }.mapNotNull { it.place() }
        .distinctBy { it.ref }.toImmutableList()
}
private fun JsonObject.place(): Place? = str("folder")?.let { path -> Words.folderWord(path)?.let { Place(Ref(path), it) } }

internal fun JsonObject.parseWork(quotas: Map<String, Quota>, zone: ZoneId): ImmutableList<WorkTask> {
    val data = section("studioActive", "studio")
    val rows = taskRows()
    return rows.mapNotNull { it.parseTask(quotas, zone, isTainted() || data.isTainted()) }.sortedBy { it.group }.toImmutableList()
}

private fun JsonObject.parseTask(quotas: Map<String, Quota>, zone: ZoneId, allConfidential: Boolean): WorkTask? {
    val ref = ref("id", "taskId") ?: return null
    val confidential = allConfidential || isTainted()
    val ended = time(zone, "ended", "endedAt", "finishedAt")
    val state = oneOf(taskStates, "state", "status") ?: if (ended != null) TaskState.DONE else TaskState.RUNNING
    val running = state == TaskState.RUNNING
    val label = str("label", "title", "name")

    val runs = runs()
    val asks = asked()
    val questions = questionRows().mapNotNull { it.parseQuestion(ref, confidential) }.distinctBy { it.ref }
    val busy = if (running) runs.mapNotNull { it.parseBusy(asks.mapNotNull { ask -> ask.str("id") }.toSet(), confidential, zone) } else emptyList()

    val opened = openedBatches()
    val batches = rows("blindBatches").mapNotNull { batch ->
        val id = batch.str("batchId") ?: return@mapNotNull null
        BlindBatch(Ref(id), batch.int("seatTotal") ?: 0, batch.int("okCount") ?: 0, batch.flag("sealed") && id !in opened)
    }
    val round = rows("blindBatches").lastOrNull { (it.int("generation") ?: int("generation")) == int("generation") && (!it.flag("sealed") || it.str("batchId") in opened) }?.str("batchId")
    val blind = (field("blind") as? JsonObject)?.let { row -> row.int("total")?.let { BlindBatch(ref, it, row.int("completed") ?: 0, true) } }

    val seated = rows("seatStates", "seats").associateBy { it.str("specialistId", "id") }
    val team = (helpers("allowedSpecialists", "spokenSpecialists") + seated.keys.mapNotNull(::helper) + busy.map { it.helper }).distinctBy { it.name }.filterNot { it.isKin }
    val kin = if (flag("swarm") || flag("team")) listOf(Seat(kinHelper, leads = true)) else emptyList()
    val seats = team.map { one -> Seat(one, tier = seated[one.ref.raw]?.oneOf(tiers, "mode"), quota = quotas[one.ref.raw], busy = busy.find { it.helper == one },
        rev = seated[one.ref.raw]?.int("seatRev") ?: 0) }
    return WorkTask(
        ref, if (confidential) Words.confidential else Words.taskName(label, flag("creation")), state,
        away = str("state", "status")?.lowercase() == "archived" || field("archivedAt") != null || flag("archived"), confidential = confidential, takenBack = label == Words.takenBack,
        since = time(zone, "started"), ended = ended,
        measure = if (running && !confidential) measure(blind, batches.find { it.sealed }, runs) else null,
        helpers = team.toImmutableList(), seats = (kin + seats).toImmutableList(), busy = busy.toImmutableList(),
        progress = if (confidential) null else Words.progressOf(str("progress"), batches.find { it.ref.raw == round }),
        rethinking = flag("awaitingAdjustment") || field("adjustment").let { it is JsonObject || it is JsonArray },
        approvals = asks.mapNotNull { it.parseApproval(ref, confidential, runs, str("folder")) }.toImmutableList(),
        nods = maxOf(int("pendingApprovalCount", "pending_approval_count") ?: 0, if (flag("needsApproval", "needs_approval") && asks.isEmpty() && questions.isEmpty()) 1 else 0),
        questions = questions.toImmutableList(), batches = batches.toImmutableList(), blind = blind,
        files = if (confidential) persistentListOf() else files("files"),
        rules = rows("allowRules").mapNotNull { rule -> rule.ref("id")?.let { AllowRule(it, Words.allowSays(if (confidential) null else rule.str("summary"), rule.str("toolName", "tool"))) } }.toImmutableList(),
        result = if (confidential) null else prose(zone, "result"),
        gist = if (confidential) null else Words.taskGist(str(if (state == TaskState.FAILED) "failureReason" else "result")),
        check = oneOf(checks, "gateVerdict"), sentBack = int("gateRejections") ?: 0,
        generation = int("generation") ?: 1, configVersion = int("configVersion"), where = if (confidential) null else Words.folderSays(str("folder")), together = flag("swarm"),
    )
}

/** Who may be asked, and how far each may go unless one says otherwise. */
internal fun JsonObject.parseCrew(): Crew? {
    val rows = rows("specialists")
    if (rows.isEmpty()) return null
    return Crew(rows.mapNotNull { row ->
        val known = helper(row.str("id")) ?: return@mapNotNull null
        val name = Words.name(row.str("displayName")) ?: known.name
        CrewMember(known.copy(name = name), row.flag("enabled"), row.oneOf(tiers, "approvalMode"))
    }.toImmutableList(), flag("swarmEnabled"), flag("enableGitWorktrees"), int("configVersion"), flag("claudeCnDesensitize"))
}

private fun JsonObject.openedBatches(): Set<String> = when (val told = field("unsealedBatches", "unsealed")) {
    is JsonObject -> told.keys
    is JsonArray -> told.mapNotNull { it.scalar() ?: (it as? JsonObject)?.str("batchId", "id") }.toSet()
    else -> emptySet()
}

/** The room hears first when a task was started once more; what is asked of the task has to name that start. */
internal fun WorkState.started(): WorkState {
    val generation = room?.generation ?: return this
    return if (tasks.none { it.ref == room.task && it.generation < generation }) this
        else copy(tasks = tasks.map { if (it.ref == room.task) it.copy(generation = generation) else it }.toImmutableList())
}

/** The hot screen knows which tasks are alive and what they wait for, but little else; the fuller account is kept. */
internal fun WorkState.withActive(active: List<WorkTask>): WorkState {
    val told = active.associateBy { it.ref }
    val known = tasks.map { it.ref }.toSet()
    return copy(tasks = (tasks.map { old ->
        val fresh = told[old.ref] ?: return@map if (old.running) old.copy(approvals = persistentListOf(), questions = persistentListOf(), nods = 0) else old
        if (fresh.confidential) return@map fresh.copy(generation = maxOf(old.generation, fresh.generation))
        old.copy(state = fresh.state, nods = fresh.nods, generation = maxOf(old.generation, fresh.generation),
            approvals = fresh.approvals.map { ask -> old.approvals.find { it.ref == ask.ref } ?: ask }.toImmutableList(),
            questions = fresh.questions.map { ask -> old.questions.find { it.ref == ask.ref } ?: ask }.toImmutableList())
    } + active.filter { it.ref !in known }).sortedBy { it.group }.toImmutableList())
}

internal fun WorkState.withQuotas(quotas: Map<String, Quota>): WorkState = copy(quotas = quotas.toImmutableMap(), tasks = tasks.map { task ->
    task.copy(seats = task.seats.map { if (it.leads) it else it.copy(quota = quotas[it.helper.ref.raw]) }.toImmutableList())
}.toImmutableList())

/** A helper without a rule of its own in a task goes by the one it has everywhere. */
internal fun WorkState.withRules(): WorkState {
    val rules = crew?.helpers.orEmpty().associate { it.helper.ref to it.tier }
    return if (rules.isEmpty()) this else copy(tasks = tasks.map { task ->
        task.copy(seats = task.seats.map { if (it.leads || it.tier != null) it else it.copy(tier = rules[it.helper.ref]) }.toImmutableList())
    }.toImmutableList())
}

private val quotaLimits = mapOf("rate-limit" to QuotaLimit.TOO_OFTEN, "quota-exhausted" to QuotaLimit.USED_UP)
private fun share(percent: Double) = (percent / 100).toFloat().coerceIn(0f, 1f)

/** What is left of each helper's allowance, by helper. */
internal fun JsonObject.parseQuotas(zone: ZoneId): Map<String, Quota> = rows("quotas", "quota").mapNotNull { row ->
    val id = row.str("specialistId", "id") ?: return@mapNotNull null
    if (row.flag("stale") || row.str("state") in setOf("unknown", "not-applicable")) return@mapNotNull null
    val windows = row.rows("windows")
    val usedUp = row.str("state") == "limited"
    val left = row.num("remainingPercent") ?: windows.filterNot { it.flag("stale") }.mapNotNull { it.num("remainingPercent") }.minOrNull() ?: if (usedUp) 0.0 else null
    id to Quota(left?.let(::share), usedUp, row.time(zone, "limitedUntil") ?: windows.firstNotNullOfOrNull { it.time(zone, "resetAt") }, row.oneOf(quotaLimits, "limitReason"),
        windows.filterNot { it.flag("stale") }.mapNotNull { window ->
            QuotaWindow(Words.quotaSpan(window.str("window"), window.num("windowMinutes")?.toLong()), share(window.num("remainingPercent") ?: return@mapNotNull null), window.time(zone, "resetAt"))
        }.toImmutableList())
}.toMap()

// The room

private val answerEnds = mapOf("ok" to AnswerEnd.IN, "failed" to AnswerEnd.FAILED, "timeout" to AnswerEnd.LATE, "aborted" to AnswerEnd.STOPPED)
private val stances = mapOf("agree" to Stance.AGREE, "diverge" to Stance.DIFFER, "unique" to Stance.ALONE, "open" to Stance.OPEN)
private val decisions = mapOf("allow" to DecisionAnswer.YES, "deny" to DecisionAnswer.NO, "escalate" to DecisionAnswer.ASKED_YOU)

internal fun WorkState.roomRequest(id: String): Ask {
    val known = tasks.find { it.ref.raw == id }
    val seq = room?.takeIf { it.task.raw == id && (known == null || known.generation == it.generation) }?.lastSeq
    return StudioRequests.room(id, seq, limit = if (seq == null) 40 else 50)
}

internal fun WorkTask.pollRoom() = running && !away

/** Finish the current read before deciding whether the task needs another poll. */
internal fun WorkState.nextRoomPage(id: String, request: Ask, page: JsonObject): Ask? {
    val since = request.query["sinceSeq"]?.toInt() ?: return null
    if (tasks.find { it.ref.raw == id }?.confidential == true) return null
    val next = roomRequest(id)
    val cursor = next.query["sinceSeq"]?.toInt() ?: return next // new generation or unsealed answers
    return next.takeIf { page.flag("hasMore") && cursor > since }
}

internal fun WorkState.readRoom(id: String, data: JsonObject, zone: ZoneId, incremental: Boolean): WorkState {
    val envelope = data.section("room")
    val row = envelope.obj("task")
    val ref = Ref(id)
    val previous = tasks.find { it.ref == ref }
    val old = room?.takeIf { it.task == ref } ?: Room(ref, previous?.generation)
    val generation = row.int("generation") ?: envelope.int("generation") ?: previous?.generation ?: old.generation
    val reset = envelope.flag("reset") || old.generation != null && generation != old.generation
    val live = if (row.isEmpty()) previous else {
        val fresh = (row + buildJsonObject { put("id", id); generation?.let { put("generation", it) } })
            .parseTask(quotas, zone, data.isTainted() || previous?.confidential == true)!!
        // workItemView always sends the count, even when the last ask, run or rule has disappeared.
        if (previous == null || fresh.confidential || row.field("pendingApprovalCount") != null && row.field("id") != null) fresh else fresh.copy(
            title = if (row.field("label", "title", "name") == null) previous.title else fresh.title,
            state = if (row.field("state", "status", "ended") == null && !reset) previous.state else fresh.state,
            away = if (row.keys.none { it in setOf("archived", "archivedAt", "state", "status") }) previous.away else fresh.away,
            busy = if (!reset && fresh.running && row.field("doing", "runs", "activeRuns", "workers") == null) previous.busy else fresh.busy,
            progress = if (!reset && fresh.running && "progress" !in row) previous.progress else fresh.progress,
            measure = if (!reset && fresh.running) fresh.measure ?: previous.measure else fresh.measure,
            together = if ("swarm" in row) fresh.together else previous.together,
            configVersion = fresh.configVersion ?: previous.configVersion,
            since = fresh.since ?: previous.since, where = fresh.where ?: previous.where,
            seats = if (!reset && row.field("seatStates", "seats") == null) previous.seats else
                (previous.seats.filter { it.leads && !fresh.together && "swarm" !in row } + fresh.seats).toImmutableList(),
            helpers = fresh.helpers.ifEmpty { previous.helpers }.toImmutableList(),
            approvals = if (!reset && fresh.running && row.field("pendingApprovals", "approvals", "asks", "waiting", "pendingApproval", "pendingApprovalCount") == null) previous.approvals else fresh.approvals,
            questions = if (!reset && fresh.running && row.field("pendingQuestions", "questions", "asks", "pendingApprovalCount") == null) previous.questions else fresh.questions,
            batches = if (!reset && "blindBatches" !in row) previous.batches else fresh.batches,
            files = if (!reset && "files" !in row) previous.files else fresh.files,
            rules = if (!reset && "allowRules" !in row) previous.rules else fresh.rules,
        )
    }
    val parsed = data.parseRoom(old, live, zone)
    // Count even filtered or retracted events. Cached tails and older pages never advance this cursor.
    val last = envelope.rows("events", "messages", "items", "tail").maxOfOrNull { it.section("payload").int("seq", "sessionSeq") ?: 0 }
    val revealed = old.sealed.any { it in parsed.opened }
    val cursor = if (incremental && (reset || revealed)) null
        else maxOf(if (incremental) old.lastSeq ?: 0 else 0, envelope.int("newestSeq", "lastSeq") ?: last ?: 0)
    val updated = if (live == null || live === previous) tasks else (tasks.filterNot { it.ref == ref } + live).sortedBy { it.group }.toImmutableList()
    return copy(tasks = updated, room = parsed.copy(lastSeq = cursor)).started().withRules()
}

internal fun JsonObject.parseRoom(old: Room, task: WorkTask?, zone: ZoneId, older: Boolean = false, cached: Boolean = false): Room {
    val room = section("room")
    val generation = room.obj("task").int("generation") ?: room.int("generation") ?: task?.generation ?: old.generation
    if (task?.confidential == true || isTainted() || room.isTainted()) return Room(old.task, generation)
    val changed = room.flag("reset") || old.generation != null && generation != old.generation
    if (changed && older) return old
    val base = if (changed) Room(old.task) else old
    val opened = base.opened + room.openedBatches().map(::Ref) + task?.batches.orEmpty().filterNot { it.sealed }.map { it.ref }
    val sealed = (task?.batches.orEmpty().filter { it.sealed }.map { it.ref } + base.sealed).toSet() - opened.toSet()
    val rows = room.rows("events", "messages", "items", "tail")
    val retractedSeqs = rows.retractedSeqs()
    val first = room.str("oldestSeq")?.toLongOrNull()
        ?: rows.mapNotNull { it.section("payload").str("seq", "sessionSeq")?.toLongOrNull() }.minOrNull()
    val kept = base.events.filterNot { it.seq in retractedSeqs }
    val told = rows.mapNotNull { it.parseEvent(sealed, zone) }.filterNot { it.seq in retractedSeqs }
        .filter { !cached || base.firstSeq == null || it.seq >= base.firstSeq }
    val events = (if (older) kept + told else told + kept).distinctBy { it.seq }.sortedBy { it.seq }
    return base.copy(generation = generation, events = events.toImmutableList(), opened = opened.toImmutableSet(), sealed = sealed.toImmutableSet(),
        firstSeq = if (cached) base.firstSeq else listOfNotNull(first, base.firstSeq).minOrNull(),
        hasOlder = if (!cached && room.field("hasMore") != null && (older || base.firstSeq == null)) room.flag("hasMore") else base.hasOlder)
}

private fun JsonObject.parseEvent(sealed: Set<Ref>, zone: ZoneId): RoomEvent? {
    val row = section("payload")
    val seq = row.str("seq", "sessionSeq")?.toLongOrNull() ?: return null
    if (row.flag("retracted")) return null
    val from = row.str("specialistId", "actor", "author", "seatId")
    val by = helper(from)
    val isYou = from == "owner" || from == "human"
    val batch = row.ref("batchId")
    val hidden = batch != null && batch in sealed
    val decided = row.obj("approval")
    val decision = decided.oneOf(decisions, "decision")?.let { Decision(decided.str("reviewer") != "human", it, decided.human("action", "reason")) }
    val kind = when {
        decision != null -> RoomEventKind.DECISION
        row.str("kind", "type") == "status" -> RoomEventKind.STATUS
        else -> RoomEventKind.SPEECH
    }
    val said = row.str("message", "text", "content", "body")
    val text = when {
        hidden || decision != null -> null
        kind == RoomEventKind.STATUS -> Words.progressSays(Words.unsigned(said, by?.name))?.let { if (by == null) it else Words.told(by.name, it) }
        else -> Words.prose((if (isYou) said?.let(Words::withoutWish) else said)?.let(Words::withoutAddress), zone)
    }
    val weave = row.obj("weave").takeIf { it.isNotEmpty() }?.parseWeave(zone)
    if (text == null && !hidden && decision == null && weave == null) return null
    val to = helper(row.str("target")) ?: everyone.takeIf { kind == RoomEventKind.SPEECH && Words.isForEveryone(said) }
    val step = row.takeIf { !hidden && kind == RoomEventKind.STATUS }
    return RoomEvent(seq, row.time(zone, "timestamp", "at", "createdAt"), kind, by, isYou, to, text, batch, row.int("seatTotal"),
        if (batch == null) null else answerEnds[row.str("seatOutcome") ?: "ok"], row.ref("runId"), if (hidden) persistentListOf() else row.files("artifactIds", "files", "fileRefs"),
        decision, weave, row.str("sourceSeq")?.toLongOrNull(), row.helpers("agrees").toImmutableList(),
        stepStatus = step?.str("status")?.stepStatus(),
        rawDetail = step?.str("detail", "toolDetail")?.let { Verbatim(displayText(it, emptyMap())) })
}

private fun JsonObject.parseWeave(zone: ZoneId) = Weave(ref("batchId"), prose(zone, "consensus"), rows("claims").mapNotNull { row ->
    val text = row.human("summary", "claim", "text") ?: return@mapNotNull null
    Claim(row.ref("id") ?: Ref(text), row.oneOf(stances, "stance"), text, row.helpers("seats").toImmutableList(), row.rows("ev", "evidence", "quotes").mapNotNull { quote ->
        Quote(helper(quote.str("specialistId")) ?: return@mapNotNull null, quote.prose(zone, "quote", "text") ?: return@mapNotNull null, quote.str("seatSeq")?.toLongOrNull())
    }.toImmutableList())
}.toImmutableList(), rows("unresolved").mapNotNull { it.human("text") }.toImmutableList())

/** What is seen in the room, top to bottom. Separate answers stand together where the first of them came in. */
fun Room.feed(): List<RoomItem> {
    val answers = events.filter { it.batch != null && it.weave == null }.groupBy { it.batch!! }
    val weaves = events.mapNotNull { it.weave }.filter { it.batch != null }.associateBy { it.batch!! }
    val shown = mutableSetOf<Ref>()
    return events.mapNotNull { event ->
        val batch = event.batch.takeIf { event.weave == null } ?: return@mapNotNull RoomItem.Line(event).takeIf { event.text != null || event.decision != null }
        if (!shown.add(batch)) return@mapNotNull null
        val group = answers.getValue(batch)
        val open = batch !in sealed
        RoomItem.Answers(batch, group.maxOf { it.seats ?: 0 }.coerceAtLeast(group.size), !open, group.toImmutableList(), if (open) weaves[batch] else null)
    }
}

/** The batch is open now. The words come with the next reading of the room; until then the answers stand empty, not sealed. */
internal fun WorkState.withOpened(task: String, batch: String): WorkState = copy(
    tasks = tasks.map { one ->
        if (one.ref.raw != task) one else one.copy(batches = one.batches.map { if (it.ref.raw == batch) it.copy(sealed = false) else it }.toImmutableList())
    }.sortedBy { it.group }.toImmutableList(),
    room = room?.let { if (it.task.raw == task) it.copy(lastSeq = null, opened = (it.opened + Ref(batch)).toImmutableSet(), sealed = (it.sealed - Ref(batch)).toImmutableSet()) else it },
)

internal fun JsonObject.parseGoal(): Goal? {
    val row = obj("goal")
    val text = row.human("condition", "text") ?: return null
    return Goal(text, when {
        row.field("achievedAt") != null -> GoalState.REACHED
        row.field("pausedAt") != null -> GoalState.RESTING
        else -> GoalState.WORKING
    }, row.int("turnsEvaluated") ?: 0, row.human("lastReason"), row.int("maxTurns"))
}
internal fun JsonObject.parseCheckpoints(zone: ZoneId): ImmutableList<Checkpoint> = rows("checkpoints", "items").mapNotNull { row ->
    Checkpoint(row.ref("tree", "id") ?: return@mapNotNull null, Words.pointSays(row.str("label", "text")), row.time(zone, "at"))
}.toImmutableList()
internal fun JsonObject.parseChange(): Change? = (field("diff") as? JsonObject)?.let { Change(it.int("files") ?: return null, it.int("insertions") ?: 0, it.int("deletions") ?: 0) }
internal fun JsonObject.parseRecipes(): ImmutableList<Recipe> = (rows("readyRecipes") + rows("recipes")).mapNotNull { row ->
    val title = row.human("title", "name") ?: return@mapNotNull null
    Recipe(row.ref("id") ?: Ref(title), title, row.human("description"), row.flag("ready"))
}.distinctBy { it.ref }.toImmutableList()
