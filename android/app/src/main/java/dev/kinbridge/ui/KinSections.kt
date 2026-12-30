package dev.kinbridge.ui

import kotlinx.collections.immutable.*
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId

/** Both cached sections and relay replies enter through the same reducers. */
internal fun KinUiState.withSection(
    route: String, data: JsonObject, now: Long, query: Map<String, String> = emptyMap(),
): KinUiState {
    val a = almanac
    fun rows(vararg keys: String) = data.entriesOf(*keys, "items", "results", "entries")
    fun pages(next: AlmanacState) = copy(almanac = next)
    fun work(next: StudioState) = copy(studio = next)
    val next = when (route) {
        "presence", "home", "rhythm" -> {
            val home = data.section("home", "presence")
            val active = home.field("activeDesires", "desires", "activeDesire")
            copy(presence = data.parsePresence(presence, now),
                almanac = if (active is JsonObject || active is JsonArray)
                    a.copy(desires = home.entriesOf("activeDesires", "desires", "activeDesire")
                        .filterNot { it.kind == "archived" || it.fields["archived"] == "true" }.toImmutableList()) else a)
        }
        "ambient" -> copy(presence = presence.copy(ambient = data.parseAmbient()))
        "owner-state" -> copy(presence = presence.copy(owner = data.parseOwner()))
        "day-timeline" -> {
            val date = runCatching { LocalDate.parse(query["date"] ?: data.str("date")) }.getOrNull() ?: LocalDate.now()
            val timeline = DayTimelineState(date, (rows("events", "timeline", "points") + data.entriesOf("snapshots")).distinct().toImmutableList())
            copy(presence = if (date == LocalDate.now()) presence.copy(dayTimeline = timeline.copy(scrubHour = presence.dayTimeline.scrubHour)) else presence,
                almanac = if (a.selectedDate == date) a.copy(dayTimeline = timeline) else a)
        }
        "calendar7d" -> {
            val zone = ZoneId.systemDefault()
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val future = data.section("calendar", "calendar7d").rows("days", "items", "calendar7d").flatMap { day ->
                val date = runCatching { LocalDate.parse(day.str("date", "day")) }.getOrNull()
                if (date == null || date <= today) emptyList() else {
                    day.parseCalendar(AlmanacState(selectedDate = date)).upcoming(emptyList(), now).map {
                        it.copy(title = "${date.monthValue}月${date.dayOfMonth}日 · ${it.title}")
                    }
                }
            }
            copy(almanac = data.parseCalendar(a), presence = presence.copy(laterDays = future.toImmutableList()))
        }
        "calendar" -> if (query["date"] == null || query["date"] == a.selectedDate.toString())
            pages(data.parseCalendar(a)) else this
        "pagesPreview" -> pages(a.copy(pagesPreview = rows("pages", "preview"),
            diaryEntries = if ("diary" in data) rows("diary") else a.diaryEntries,
            letters = if ("letters" in data) rows("letters") else a.letters,
            dreams = if ("dreams" in data) rows("dreams") else a.dreams,
            creations = if ("creations" in data) rows("creations") else a.creations))
        "desires/archive" -> pages(a.copy(desires = rows("active", "desires").filterNot { it.fields["archived"] == "true" || it.kind == "archived" }.toImmutableList()))
        "creations" -> pages(a.copy(creations = rows("creations", "files")))
        "creations/file" -> pages(a.copy(activeCreation = data.parsePreview(query["path"].orEmpty())))
        "explore", "outing" -> pages(a.copy(outings = rows("outings", "explore", "outing")))
        "memes" -> pages(a.copy(memes = rows("memes")))
        "diary" -> pages(a.copy(diaryEntries = rows("diary", "diaries")))
        "letters" -> pages(a.copy(letters = rows("letters")))
        "dreams" -> pages(a.copy(dreams = rows("dreams")))
        "window-notes" -> pages(a.copy(windowNotes = rows("windowNotes", "notes")))
        "traits" -> pages(a.copy(traits = rows("traits")))
        "recall" -> if (query["q"] == a.recallQuery) pages(a.copy(recallResults = rows("memories", "hits"))) else this
        "memories/events" -> pages(a.copy(eventThreads = rows("threads", "events")))
        "wechat-archive/events" -> pages(a.copy(wechatEvents = rows("events")))
        "wechat-archive/status" -> pages(a.copy(wechatStatus = data.section("status").entry()))
        "memory/sleep" -> pages(a.copy(memorySleep = data.section("sleep").entry()))
        "elsewhere" -> pages(a.copy(elsewhereItems = rows("elsewhere", "places")))
        "people" -> pages(a.copy(people = data.parsePeople(a.people)))
        "impressions" -> {
            val people = a.people.associateBy { it.id }.toMutableMap()
            val updates = when {
                data.field("people") is JsonArray -> data.rows("people")
                data.field("person") is JsonObject -> listOf(data.obj("person"))
                data.field("buckets", "impressions", "items") != null -> listOf(data)
                else -> emptyList()
            }
            for (row in updates) {
                val id = row.str("personId", "id") ?: query["id"]?.takeIf { updates.size == 1 }
                if (id.isNullOrBlank()) continue
                val person = people[id] ?: PersonUi(id, row.str("name", "displayName") ?: id,
                    row.str("calledAs").orEmpty(), row.flag("isOwner", "owner") || row.str("role") == "owner", persistentMapOf())
                people[id] = person.copy(impressions = row.buckets())
            }
            pages(a.copy(people = people.values.toImmutableList()))
        }
        "contact" -> pages(a.copy(contactRules = rows("rules", "contacts", "contactRules")))
        "work", "studioActive" -> {
            val parsed = data.parseTasks()
            val approvals = data.allApprovals(parsed).map { incoming ->
                val known = studio.pendingApprovals.find {
                    it.taskId == studio.selectedTaskId && it.taskId == incoming.taskId && it.id == incoming.id
                }
                if (known == null) incoming else incoming.copy(
                    tainted = incoming.tainted || known.tainted, highRisk = incoming.highRisk || known.highRisk,
                    taskScopeAllowed = incoming.taskScopeAllowed && known.taskScopeAllowed)
            }.toImmutableList()
            val tasks = parsed.map { task ->
                val asks = approvals.filter { it.taskId == task.id }.toImmutableList()
                task.copy(approvals = asks, group = if (asks.isNotEmpty() && task.group == StudioGroup.RUNNING)
                    StudioGroup.WAITING else task.group)
            }.toImmutableList()
            val selected = tasks.find { it.id == studio.selectedTaskId }
            work(studio.copy(tasks = tasks,
                generation = studio.generation ?: selected?.generation,
                seatRev = studio.seatRev ?: selected?.seatRev,
                pendingApprovals = if (studio.selectedTaskId == null) approvals else approvals.filter {
                    it.taskId == studio.selectedTaskId
                }.toImmutableList(),
                pendingQuestions = if (studio.selectedTaskId == null) tasks.flatMap { it.questions }.toImmutableList()
                    else selected?.questions ?: studio.pendingQuestions,
                seats = if (data.field("seats") != null) data.parseSeats(studio.quotas) else studio.seats))
        }
        "studioRoomTails" -> {
            val id = studio.selectedTaskId ?: return this
            val tail = data[id] ?: data.rows("items", "rooms").find { it.str("id", "roomId", "taskId") == id }
            val room = when (tail) {
                is JsonArray -> buildJsonObject { put("events", tail) }
                is JsonObject -> tail
                else -> return this
            }
            work(room.parseRoom(studio, older = true))
        }
        "work/room" -> work(data.parseRoom(studio))
        "steward/checkpoints" -> work(studio.copy(checkpoints = rows("checkpoints")))
        "skills/recipes" -> work(studio.copy(recipes = rows("recipes", "skills")))
        "orchestrator/quota" -> {
            val quotas = rows("quotas", "seats", "quota")
            work(studio.copy(quotas = quotas, seats = studio.seats.map { seat ->
                val quota = quotas.find { it.id == seat.id || it.fields["cli"] == seat.id }
                seat.copy(quotaLimit = quota?.fields?.get("limit")?.toDoubleOrNull() ?: seat.quotaLimit,
                    quotaUsed = quota?.fields?.get("used")?.toDoubleOrNull() ?: seat.quotaUsed)
            }.toImmutableList()))
        }
        "work/output" -> work(studio.copy(
            outputPages = ((if ("cursor" in query) studio.outputPages else emptyList()) +
                rows("pages", "outputs", "output", "lines", "text")).toImmutableList(),
            outputCursor = data.str("nextCursor", "next")?.takeUnless { it == query["cursor"] }))
        "work/file" -> work(studio.copy(filePreview = data.parsePreview(query["path"].orEmpty())))
        "chat/provenance" -> copy(dialogue = dialogue.copy(provenanceSheet =
            data.parseProvenance(query["sessionSeq"]?.toLongOrNull() ?: return this)))
        "weather/config" -> copy(settings = settings.copy(weather = data.parseWeatherConfig(settings.weather)))
        "health" -> {
            val h = data.section("health")
            copy(settings = settings.copy(health = h.entry(), frozen = h.flag("frozen", "freeze") || h.obj("freeze").flag("active")))
        }
        else -> this
    }
    return next.withUpcoming(now)
}

internal fun KinUiState.withUpcoming(now: Long): KinUiState {
    val approvals = studio.tasks.flatMap { it.approvals }.filter { it.taskId != studio.selectedTaskId } + studio.pendingApprovals
    val upcoming = (almanac.upcoming(approvals.distinct(), now) + presence.laterDays)
        .distinctBy { Triple(it.kind, it.id.ifBlank { it.title }, it.atMs) }
    return copy(presence = presence.copy(nextUp = upcoming.toImmutableList()))
}
