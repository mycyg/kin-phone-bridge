package dev.kinbridge.ui

import dev.kinbridge.ui.theme.epochMillis
import kotlinx.collections.immutable.*
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId

/** Both cached sections and relay replies enter through the same reducers. */
internal fun KinUiState.withSection(
    route: String, data: JsonObject, now: Long, query: Map<String, String> = emptyMap(), zone: ZoneId = ZoneId.systemDefault(),
): KinUiState {
    if (route == "work/room") {
        val envelope = data.section("room")
        val id = query["id"] ?: studio.selectedTaskId
        if (id != null && envelope.str("workId")?.let { it != id } == true) return this
        val generation = envelope.obj("task").int("generation") ?: envelope.int("generation")
        val known = work.tasks.find { it.ref.raw == id }?.generation
        if (generation != null && known != null && generation < known) return this
    }
    // A cached tail can be separated from the live page by a gap. Start both views at the live page.
    val initial = route == "work/room" && "limit" in query && "sinceSeq" !in query && "beforeSeq" !in query
    val base = if (initial) copy(studio = studio.copy(roomEvents = persistentListOf()),
        work = work.copy(room = work.room?.copy(events = persistentListOf(), firstSeq = null))) else this
    val next = base.withEntries(route, data, now, query).withModels(route, data, now, query, zone)
    if (route !in setOf("studioActive", "work", "work/room", "studioRoomTails")) return next
    val selected = next.studio.selectedTaskId
    val privateIds = next.studio.tasks.filter { it.tainted }.map { it.id }.toMutableSet()
    if (selected != null && next.studio.roomTainted) privateIds.add(selected)
    if (privateIds.isEmpty()) return next
    fun hide(ask: StudioApprovalUi) = if (ask.taskId in privateIds) ask.copy(summary = "", tainted = true) else ask
    val safe = next.studio.copy(
        pendingApprovals = next.studio.pendingApprovals.map(::hide).toImmutableList(),
        tasks = next.studio.tasks.map {
            if (it.id !in privateIds) it else it.copy(title = Words.confidential, tainted = true, results = persistentListOf(),
                questions = persistentListOf(), approvals = it.approvals.map(::hide).toImmutableList())
        }.toImmutableList())
    if (selected !in privateIds) return next.copy(studio = safe)
    val privateTasks = next.work.tasks.map { task ->
        if (task.ref.raw != selected || task.confidential) task else WorkTask(
            task.ref, Words.confidential, task.state, away = task.away, confidential = true,
            generation = maxOf(task.generation, safe.generation ?: 0), nods = maxOf(task.nods, safe.pendingApprovals.size))
    }.toImmutableList()
    return next.copy(studio = safe.copy(roomTainted = true, roomEvents = persistentListOf(), roomDraft = "",
        filePreview = null, outputPages = persistentListOf(), outputCursor = null, pendingQuestions = persistentListOf(),
        checkpoints = persistentListOf(), recipes = persistentListOf()), work = next.work.copy(tasks = privateTasks, room = null))
}

/** The models of the screens that still read raw entries. Goes with those screens. */
private fun KinUiState.withEntries(route: String, data: JsonObject, now: Long, query: Map<String, String>): KinUiState {
    val a = almanac
    fun rows(vararg keys: String) = data.entriesOf(*keys, "items", "results", "entries")
    fun pages(next: AlmanacState) = copy(almanac = next)
    fun work(next: StudioState) = copy(studio = next)
    val next = when (route) {
        "presence", "home", "rhythm" -> {
            val home = data.section("home", "presence").section("state")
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
            val timeline = DayTimelineState(date, (rows("events", "timeline", "points") + data.entriesOf("snapshots") + data.entriesOf("moments")).distinct().toImmutableList())
            val latest = if (date == LocalDate.now()) data.rows("snapshots").asReversed().maxByOrNull {
                epochMillis(it.str("atMs", "at", "timestamp", "createdAt")) ?: Long.MIN_VALUE
            } else null
            copy(presence = if (date == LocalDate.now()) presence.copy(
                dayTimeline = timeline.copy(scrubHour = presence.dayTimeline.scrubHour),
                valence = latest?.num("valence")?.toFloat()?.coerceIn(-1f, 1f) ?: presence.valence,
                arousal = latest?.num("arousal")?.toFloat()?.coerceIn(0f, 1f) ?: presence.arousal,
            ) else presence,
                almanac = if (a.selectedDate == date) a.copy(dayTimeline = timeline) else a)
        }
        "calendar7d" -> {
            val zone = ZoneId.systemDefault()
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val future = data.section("calendar", "calendar7d").rows("days", "items", "calendar7d").flatMap { day ->
                val date = day.calendarDate()
                if (date == null || date <= today) emptyList() else {
                    val calendar = if (day.str("kind", "type") != null)
                        buildJsonObject { put("items", JsonArray(listOf(day))) } else day
                    calendar.parseCalendar(AlmanacState(selectedDate = date)).upcoming(emptyList(), now).map {
                        it.copy(title = "${date.monthValue}月${date.dayOfMonth}日 · ${it.title}")
                    }
                }
            }
            copy(almanac = data.parseCalendar(a, sevenDays = true), presence = presence.copy(laterDays = future.toImmutableList()))
        }
        // Asked for a month at once, it holds more days than the old page shows.
        "calendar" -> pages(data.parseCalendar(a, sevenDays = "from" in query))
        "pagesPreview" -> pages(a.copy(pagesPreview = rows("pages", "preview"),
            diaryEntries = if ("diary" in data) rows("diary") else a.diaryEntries,
            letters = if ("letters" in data) rows("letters").preserveBodies(a.letters) else a.letters,
            dreams = if ("dreams" in data) rows("dreams") else a.dreams,
            creations = if ("creations" in data) rows("creations") else a.creations))
        "desires/archive" -> pages(a.copy(desires = rows("active", "desires").filterNot { it.fields["archived"] == "true" || it.kind == "archived" }.toImmutableList()))
        "creations" -> pages(a.copy(creations = rows("creations", "files")))
        "creations/file" -> pages(a.copy(activeCreation = data.parsePreview(query["path"].orEmpty())))
        "explore", "outing" -> {
            val outing = data.section("outing", "explore")
            val entries = listOf("explorations", "findings", "wishes").flatMap { outing.entriesOf(it) } +
                listOf("exploration", "creation").flatMap { key ->
                    val group = outing.obj(key)
                    group.entriesOf("current") + group.entriesOf("last")
                }
            val nested = data.obj("outing", "explore")
            val fallback = if (nested.keys.any { it in setOf("exploration", "creation", "explorations", "findings", "wishes") })
                outing.entriesOf("outings", "items", "results", "entries") else rows("outings", "explore", "outing")
            pages(a.copy(outings = (entries + fallback).distinct().toImmutableList()))
        }
        "memes" -> pages(a.copy(memes = rows("memes")))
        "diary" -> {
            val incoming = rows("entries", "diary", "diaries", "items")
            pages(a.copy(diaryEntries = if ("cursor" in query) (a.diaryEntries + incoming).distinctBy { it.id }.toImmutableList() else incoming))
        }
        "letters" -> pages(a.copy(letters = rows("letters").preserveBodies(a.letters)))
        "dreams" -> pages(a.copy(dreams = rows("dreams")))
        "window-notes" -> pages(a.copy(windowNotes = rows("windowNotes", "notes")))
        "traits" -> pages(a.copy(traits = rows("traits")))
        "recall" -> if (query["query"] == a.recallQuery) pages(a.copy(recallResults = rows("memories", "hits"))) else this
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
                seats = if (data.field("seats", "workers", "specialists", "seatStates") != null) data.parseSeats(studio.quotas) else studio.seats))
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
        "work/room" -> work(data.parseRoom(studio, older = "beforeSeq" in query))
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
            outputPages = ((if (query.continues()) studio.outputPages else emptyList()) + rows("text", "output")).toImmutableList(),
            outputCursor = data.str("nextOffset")?.takeUnless { it == query["offset"] }))
        "work/file" -> work(studio.copy(filePreview = data.parsePreview(query["file"] ?: query["path"].orEmpty())))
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

/** Whether this is a further page of what is already there. */
private fun Map<String, String>.continues() = (this["offset"]?.toIntOrNull() ?: 0) > 0

private fun KinUiState.withModels(
    route: String, data: JsonObject, nowMs: Long, query: Map<String, String>, zone: ZoneId,
): KinUiState {
    fun shelf(change: ShelfState.() -> ShelfState) = copy(shelf = shelf.change())
    fun memory(change: MemoryState.() -> MemoryState) = copy(memory = memory.change())
    fun room(id: String?, change: Room.() -> Room): KinUiState {
        val task = id ?: studio.selectedTaskId ?: return this
        return copy(work = work.copy(room = (work.room?.takeIf { it.task.raw == task } ?: Room(Ref(task))).change()))
    }
    fun task(room: Room) = work.tasks.find { it.ref == room.task }
    return when (route) {
        "presence", "home" -> copy(now = data.parseNow(now, zone), days = days.withMind(data.section("home", "presence").section("state"), zone),
            dialogue = dialogue.copy(session = data.section("home", "presence").obj("chat").ref("sessionId") ?: dialogue.session))
        "rhythm" -> copy(house = data.parseRhythm(house))
        "settings" -> copy(house = data.parseSettings(house))
        "talk" -> copy(house = data.parseTalk(house))
        "ambient" -> copy(now = now.copy(sky = data.parseSky(zone)))
        "owner-state" -> copy(now = now.copy(you = data.parseReading(zone) ?: now.you))
        "day-timeline" -> {
            val date = (query["date"] ?: data.str("date"))?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            copy(days = days.copy(stories = (days.stories + (date to data.parseStory(date, zone))).toImmutableMap()))
        }
        "calendar", "calendar7d" -> copy(days = data.parseDays(days, nowMs, zone, route, query))
        "desires/archive" -> copy(days = days.copy(wishes = data.parseWishes("active", "desires")))
        "pagesPreview" -> shelf { copy(glimpse = data.parseGlimpse(zone)) }
        "creations" -> shelf { copy(creations = data.parseCreations(zone)) }
        "explore", "outing" -> {
            val out = data.section("outing", "explore")
            val more = out.parseWishes("wishes").filter { new -> days.wishes.none { it.ref == new.ref } }
            copy(shelf = data.parseOutings(shelf, zone), days = days.copy(wishes = (days.wishes + more).toImmutableList(),
                plans = (days.plans + out.parsePlans(zone).filter { new -> days.plans.none { it.ref == new.ref } }).toImmutableList()))
        }
        "memes" -> shelf { copy(stickers = data.parseStickers()) }
        "diary" -> shelf {
            val incoming = data.parseDiary(zone)
            val cursor = data.str("nextCursor") ?: data.str("cursor")?.toLongOrNull()?.takeIf { it > 0 }?.toString()
                ?: incoming.lastOrNull()?.ref?.raw?.takeIf { data.flag("hasMore") }
            copy(diary = if ("cursor" in query) (diary + incoming).distinctBy { it.ref }.toImmutableList() else incoming,
                diaryCursor = cursor?.takeUnless { it == query["cursor"] },
                diaryTakesReplies = data.str("replies")?.let { it == "enabled" } ?: diaryTakesReplies)
        }
        "letters" -> shelf { copy(letters = data.parseLetters(letters, zone)) }
        "dreams" -> shelf { copy(dreams = data.parseDreams(zone)) }
        "window-notes" -> shelf { copy(notes = data.parseNotes(zone)) }
        "traits" -> shelf { copy(traits = data.parseTraits(zone), hunches = data.parseHunches(zone)) }
        "recall" -> if (query["query"] == almanac.recallQuery) memory { copy(found = data.parseFound(zone)) } else this
        "memories/topics" -> memory { copy(topics = data.parseTopics(zone)) }
        "memories/events" -> memory {
            val offset = query["offset"]?.toIntOrNull() ?: 0
            if (offset > 0 && offset != nextThreads) return@memory this
            val page = data.parseThreads(zone)
            copy(threads = if (offset == 0) page else (threads + page).distinctBy { it.ref }.toImmutableList(),
                nextThreads = (data.int("nextOffset") ?: offset + page.size).takeIf { data.flag("hasMore") && it > offset })
        }
        "memories/event" -> memory {
            val told = data.parseThreads(zone)
            copy(threads = (threads.map { old -> told.find { it.ref == old.ref } ?: old } + told.filter { new -> threads.none { it.ref == new.ref } }).toImmutableList())
        }
        "wechat-archive/events" -> memory {
            val offset = query["offset"]?.toIntOrNull() ?: 0
            if (offset > 0 && offset != nextWeChat) return@memory this
            val page = data.parseWeChatEvents(zone)
            copy(wechat = if (offset == 0) page else (wechat + page).distinctBy { it.ref }.toImmutableList(),
                nextWeChat = (data.int("nextOffset") ?: offset + page.size).takeIf { data.flag("hasMore") && it > offset })
        }
        "wechat-archive/event" -> memory {
            val told = data.parseWeChatEvents(zone)
            copy(wechat = (wechat.map { old -> told.find { it.ref == old.ref } ?: old } + told.filter { new -> wechat.none { it.ref == new.ref } }).toImmutableList())
        }
        "wechat-archive/status" -> memory { copy(wechatLink = data.parseWeChatLink(zone)) }
        "memory/sleep", "memory/sleep/preview", "memory/sleep/run" -> memory {
            val page = data.section("sleep").parseTidyUp(zone) ?: return@memory this
            val offset = query["offset"]?.toIntOrNull() ?: 0
            val old = tidyUp
            if (offset == 0) copy(tidyUp = page)
            else if (old == null || old.ran || old.nextOffset != offset) this
            else copy(tidyUp = page.copy(letGo = (old.letGo + page.letGo).distinctBy { it.ref }.toImmutableList(), merged = old.merged))
        }
        "elsewhere" -> memory { copy(elsewhere = data.parseElsewhere(zone)) }
        "people" -> copy(people = data.parsePeoplePage(people, zone))
        "contact" -> copy(people = data.parseContact(people, nowMs, zone))
        "impressions" -> {
            val rows = data.rows("people").ifEmpty { listOf(data.field("person") as? JsonObject ?: data) }
            val cards = rows.mapNotNull { row ->
                val id = row.str("personId", "id") ?: query["id"]?.takeIf { rows.size == 1 } ?: return@mapNotNull null
                id to ImpressionCard(row.parseImpressions(zone), row.time(zone, "refreshedAt"), row.flag("dirty"),
                    row.impressionSummary() ?: data.impressionSummary()?.takeIf { rows.size == 1 })
            }
            copy(people = people.copy(impressions = (people.impressions + cards).toImmutableMap()))
        }
        "work" -> copy(work = work.copy(tasks = data.parseWork(work.quotas, zone), places = data.parsePlaces(work.places), hasMore = data.flag("hasMore")).withRules())
        "orchestrator/config" -> copy(work = work.copy(crew = data.parseCrew() ?: work.crew).withRules())
        "studioActive" -> copy(work = work.withActive(data.parseWork(work.quotas, zone)).withRules())
        "orchestrator/quota" -> copy(work = work.withQuotas(data.parseQuotas(zone)))
        "work/room" -> {
            val id = query["id"] ?: data.str("workId") ?: studio.selectedTaskId ?: return this
            if ("beforeSeq" in query) room(id) { data.parseRoom(this, task(this), zone, older = true) }
            else copy(work = work.readRoom(id, data, zone, "sinceSeq" in query))
        }
        "studioRoomTails" -> {
            val id = studio.selectedTaskId ?: return this
            val tail = data[id] ?: data.rows("items", "rooms").find { it.str("id", "roomId", "taskId") == id } ?: return this
            val events = tail as? JsonObject ?: buildJsonObject { put("events", tail) }
            room(id) { events.parseRoom(this, task(this), zone, older = true, cached = true) }
        }
        "steward/checkpoints" -> room(query["workId"]) {
            copy(checkpoints = data.parseCheckpoints(zone), change = data.parseChange(), changeTo = query["tree"]?.let(::Ref))
        }
        "steward/goal" -> room(query["workId"]) { copy(goal = data.parseGoal()) }
        "skills/recipes" -> room(query["workId"]) { copy(recipes = data.parseRecipes()) }
        "work/output" -> room(query["id"]) {
            val run = query["runId"]?.let(::Ref)
            val before = output?.text.takeIf { query.continues() && outputOf == run }.orEmpty()
            copy(output = Verbatim(before + (data["text"] as? JsonPrimitive)?.contentOrNull.orEmpty()), outputOf = run, outputNext = data.int("nextOffset"))
        }
        "chat/provenance" -> query["sessionSeq"]?.toLongOrNull()?.let {
            copy(dialogue = dialogue.copy(recalled = data.parseRecalled(it, zone, query["sessionId"]?.let(::Ref), query["messageId"]?.let(::Ref))))
        } ?: this
        "health" -> copy(house = house.copy(health = data.parseHealth(zone)))
        "channels" -> copy(house = data.parseChannels(house))
        else -> this
    }
}

private fun DaysState.withMind(mind: JsonObject, zone: ZoneId) = copy(
    wishes = if (mind.field("desires", "activeDesires") == null) wishes else mind.parseWishes("desires", "activeDesires"),
    worries = if (mind.field("concerns") == null) worries else mind.parseWorries(),
    plans = if (mind.field("plans") == null) plans else mind.parsePlans(zone),
)

/** A letter was opened: its words are here now, on both shelves. */
internal fun KinUiState.withLetter(id: String, answer: JsonObject, zone: ZoneId = ZoneId.systemDefault()) = copy(
    almanac = almanac.copy(letters = almanac.letters.withReadLetter(id, answer)),
    shelf = shelf.copy(letters = shelf.letters.withText(Ref(id), answer, zone)),
)

/** Earlier words of a room, put before what is there. */
internal fun KinUiState.withOlderRoom(id: String, answer: JsonObject, zone: ZoneId = ZoneId.systemDefault()): KinUiState {
    val room = work.room?.takeIf { it.task.raw == id } ?: Room(Ref(id))
    return copy(studio = answer.parseRoom(studio, older = true),
        work = work.copy(room = answer.parseRoom(room, work.tasks.find { it.ref == room.task }, zone, older = true)))
}

/** The room that is open, once it has been read. */
fun KinUiState.openRoom(): Room? = work.room?.takeIf { it.task.raw == studio.selectedTaskId }
fun KinUiState.openTask(): WorkTask? = work.tasks.find { it.ref.raw == studio.selectedTaskId }

/** What stands on one day, in its order. Something that lasts stands on each of its days. */
fun DaysState.on(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<DayItem> {
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    return items.filter { item -> item.start?.let { date >= day(it) && date <= day(item.end ?: it) } == true }
}

private val comesUp = setOf(DayKind.REMINDER, DayKind.DAILY, DayKind.ROUTINE, DayKind.CYCLE, DayKind.SPAN, DayKind.ANNIVERSARY, DayKind.PROMISE, DayKind.LETTER,
    DayKind.PLAN, DayKind.STEP)

/** What comes round is counted to the day it is expected, not to the reminder some days before. */
private fun DayItem.onItsDay(today: LocalDate, zone: ZoneId): DayItem {
    val expected = cycle?.expected?.takeIf { it >= today } ?: return this
    return copy(start = expected.atStartOfDay(zone).toInstant().toEpochMilli(), end = null, allDay = true)
}

/** A period is nobody's appointment: it stands in the list one opens, never in large letters on the first page. */
private val DayItem.isForTheList: Boolean get() = cycle?.isPeriod == true || Words.isPeriod(title)

/** What is still to come: the very next thing, the rest of today, and later days. */
fun DaysState.comingUp(now: Long, zone: ZoneId = ZoneId.systemDefault()): ComingUp {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val planned = items.filter { it.kind in comesUp && !it.done && !it.idle && it.start != null }.map { it.onItsDay(today, zone) }
    val regular = routines.filter { it.on && !it.skipped && !it.frozen && it.next != null && planned.none { item -> item.start == it.next && item.title == it.title } }
        .map { DayItem(it.ref, DayKind.ROUTINE, it.title, it.next, null, false, forWhom = it.forWhom, note = it.rhythm) }
    val ahead = (planned + regular).filter { item -> if (item.allDay) day(item.end ?: item.start!!) >= today else item.start!! > now }.sortedBy { it.start }
    // Something for a whole day counts as if it were at noon.
    val next = ahead.filter { !it.isForTheList && (!it.allDay || day(it.start!!) > today) }.minByOrNull { it.start!! + if (it.allDay) 12 * 3_600_000L else 0L }
    return ComingUp(next,
        ahead.filter { day(it.start!!) <= today }.toImmutableList(), ahead.filter { day(it.start!!) > today }.toImmutableList())
}

/** The marks on the bead's ring: what has happened today, and what is still planned. */
fun DaysState.ring(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<RingMark> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val past = stories[today]?.moments.orEmpty().filter { (it.at ?: Long.MAX_VALUE) <= now && it.done != false }
        .map { RingMark(it.ref, it.hour, true, it.title, it.kind) }
    val ahead = on(today, zone).filter { !it.allDay && !it.done && !it.idle && !it.isForTheList && it.start!! > now && it.kind in comesUp }
        .map { RingMark(it.ref, DaylightBandMath.hour(it.start!!, zone), false, it.titleOn(today), it.kind) }
    return (past + ahead).sortedBy { it.hour }
}

/** What happened near an hour of the day, for the words under the bead. */
fun DayStory.momentAt(hour: Float, reach: Float = .5f): DayMoment? =
    moments.minByOrNull { kotlin.math.abs(it.hour - hour) }?.takeIf { kotlin.math.abs(it.hour - hour) <= reach }
/** How she was at an hour: the last thing known before it. */
fun DayStory.moodAt(hour: Float): DayMood? = moods.lastOrNull { it.hour <= hour }

/** Whether she may speak first to someone, for [Words.reachSays]. The switch on the person's own card comes before what the rules say. */
fun PeopleState.reachOf(ref: Ref): Reach? {
    val told = reach[ref.raw]
    val person = people.find { it.ref == ref }
    return if (person?.mayReachOut == false) (told ?: Reach()).copy(why = ReachReason.PROACTIVE_OFF) else told ?: person?.let { Reach() }
}

internal fun KinUiState.withUpcoming(now: Long): KinUiState {
    val approvals = studio.tasks.flatMap { it.approvals }.filter { it.taskId != studio.selectedTaskId } + studio.pendingApprovals
    val upcoming = (almanac.upcoming(approvals.distinct(), now) + presence.laterDays)
        .distinctBy { Triple(it.kind, it.id.ifBlank { it.title }, it.atMs) }
    return copy(presence = presence.copy(nextUp = upcoming.toImmutableList()))
}

internal fun Entries.withReadLetter(id: String, result: JsonObject): Entries {
    val letter = result.section("letter")
    val body = letter.str("text") ?: letter.str("content") ?: letter.str("body") ?: return this
    return map { row ->
        if (row.id != id) row else row.copy(text = body, kind = "opened",
            fields = (row.fields + mapOf("sealed" to "false", "opened" to "true")).toImmutableMap())
    }.toImmutableList()
}

private fun Entries.preserveBodies(previous: Entries): Entries = map { row ->
    val known = previous.find { row.id.isNotBlank() && it.id == row.id }
    if (row.text.isBlank() && known != null && known.text.isNotBlank() &&
        row.kind !in setOf("sealed", "locked") && row.fields["sealed"] != "true")
        row.copy(text = known.text) else row
}.toImmutableList()
