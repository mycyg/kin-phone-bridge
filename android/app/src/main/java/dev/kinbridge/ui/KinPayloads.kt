package dev.kinbridge.ui

import dev.kinbridge.ui.theme.*
import kotlinx.collections.immutable.*
import kotlinx.serialization.json.*
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

internal val hostJson = Json { isLenient = true; ignoreUnknownKeys = true }
internal val emptyObject = JsonObject(emptyMap())
internal fun payload(raw: String?): JsonObject {
    val value = raw?.let { runCatching { hostJson.parseToJsonElement(it) }.getOrNull() }
    return when (value) {
        is JsonObject -> when (val data = value["data"]) {
            is JsonObject -> if (value.isTainted()) data + value else value + data
            is JsonArray -> value + buildJsonObject { put("items", data) }
            else -> value
        }
        is JsonArray -> buildJsonObject { put("items", value) }
        else -> emptyObject
    }
}
internal operator fun JsonObject.plus(other: JsonObject) = JsonObject(toMap() + other.toMap())
private val capitals = Regex("[A-Z]")
internal fun JsonObject.field(vararg keys: String): JsonElement? = keys.firstNotNullOfOrNull { key ->
    (get(key) ?: get(capitals.replace(key) { "_" + it.value.lowercase() }))?.takeUnless { it is JsonNull }
}
internal fun JsonElement?.scalar() = (this as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
internal fun JsonObject.str(vararg keys: String) = field(*keys).scalar()
internal fun JsonObject.obj(vararg keys: String) = field(*keys) as? JsonObject ?: emptyObject
internal fun JsonObject.section(vararg keys: String) = this + obj(*keys)
internal fun JsonObject.num(vararg keys: String) = str(*keys)?.toDoubleOrNull()?.takeIf(Double::isFinite)
internal fun JsonObject.int(vararg keys: String) = num(*keys)?.toInt()
internal fun JsonObject.flag(vararg keys: String) = str(*keys)?.lowercase() in setOf("true", "1", "yes")
internal fun JsonObject.label(vararg keys: String): String? {
    val v = field(*keys)
    return v.scalar() ?: (v as? JsonObject)?.str("text", "label", "title", "summary", "name", "content")
}
private fun JsonElement.row() = this as? JsonObject ?: buildJsonObject { put("text", this@row) }
internal fun JsonObject.rows(vararg keys: String): List<JsonObject> = when (val list = field(*keys)) {
    is JsonArray -> list.filterNot { it is JsonNull }.map { it.row() }
    is JsonObject -> if (list.field("items", "rows") is JsonArray) list.rows("items", "rows") else listOf(list)
    is JsonPrimitive -> listOf(list.row())
    else -> emptyList()
}
/** A word, or a list of words. Data inside data is not for reading; only a creation's files are looked up in it. */
private fun Map.Entry<String, JsonElement>.words(): String? = value.scalar()
    ?: (value as? JsonArray)?.map { it.scalar() }?.takeIf { it.isNotEmpty() && null !in it }?.joinToString("、")
    ?: value.toString().takeIf { key == "artifacts" }
internal fun JsonObject.entry() = EntryUi(
    str("id", "key", "path", "eventId", "impressionId", "personId", "requestId", "desireId", "questionId", "askId", "checkpointId", "memoryId", "sourceId", "letterId", "diaryId", "routineId").orEmpty(),
    str("title", "name", "label", "summary", "subject").orEmpty(),
    str("text", "content", "body", "quote", "message", "description", "question", "note", "summary", "result", "output", "feeling").orEmpty(),
    str("at", "hour", "dueAt", "nextAt", "remindAt", "scheduledAt", "time", "date", "createdAt", "atMs"),
    str("kind", "type", "state", "status").orEmpty(),
    entries.mapNotNull { field -> field.words()?.let { field.key to it } }.toMap().toImmutableMap(),
    (rows("pendingSuggestion") + rows("pendingSuggestions")).map { suggestion ->
        ImpressionSuggestionUi(
            id = suggestion.str("id", "suggestionId").orEmpty(),
            action = suggestion.str("action") ?: "update",
            suggestedText = suggestion.str("suggestedText", "text").orEmpty(),
            suggestedBucket = suggestion.str("suggestedBucket", "bucket").orEmpty(),
            reason = suggestion.impressionReason().orEmpty(),
            createdAt = suggestion.str("createdAt"),
        )
    }.distinct().toImmutableList(),
)
internal fun JsonObject.entriesOf(vararg keys: String) = rows(*keys).map { it.entry() }.toImmutableList()
internal fun JsonObject.strings(vararg keys: String) =
    rows(*keys).mapNotNull { it.str("text", "title", "name", "message", "summary", "label", "headline", "id", "batchId") }.toImmutableList()

internal fun JsonObject.parseAmbient(): AmbientUi {
    val a = section("ambient")
    val w = a.section("weather").section("now", "current")
    val place = a.section("location", "place", "geo")
    val air = w.section("air", "airQuality", "aqi")
    val name = w.str("weather35", "weatherSlug", "condition", "text", "weather")
        ?.takeIf { WeatherSlug.fromSlug(it) != null || slugToWeather35(weather35ToSlug(it)) == it }
    val slug = weather35ToSlug(name)
    return AmbientUi(
        place.str("city", "cityName", "label").orEmpty(), place.str("district").orEmpty(),
        place.str("street", "streetLabel").orEmpty(), if (name == null) "" else slugToWeather35(slug), slug,
        w.num("tempC", "temp", "temperature"), w.num("feelsLikeC", "feelsLike"),
        air.int("index", "value", "aqi") ?: w.int("aqi"), air.str("aqiCategory", "category").orEmpty(),
        w.strings("warnings", "alerts"), w.rows("hourly24", "hourly").take(24).map {
            HourlyUi(it.str("at", "fxTime", "time").orEmpty(), weather35ToSlug(it.str("weather35", "text", "weatherSlug")), it.num("tempC", "temp"))
        }.toImmutableList(), w.str("source", "provider").orEmpty(), w.flag("stale", "isStale"),
        place.num("lat", "latitude")?.takeIf { it in -90.0..90.0 },
        place.num("lon", "lng", "longitude")?.takeIf { it in -180.0..180.0 },
    )
}

internal fun JsonObject.parseOwner(): OwnerStateUi {
    val owner = section("ownerState", "owner")
    val axes = owner.section("axes")
    fun axis(key: String): OwnerAxisUi? {
        if (axes.field(key) == null) return null
        val detail = axes.obj(key)
        return OwnerAxisUi((axes.int(key) ?: detail.int("value", "score"))?.coerceIn(0, 100),
            detail.str("band") ?: owner.obj("bands").str(key),
            detail.strings("signals").ifEmpty { owner.obj("signals").strings(key) }.toImmutableList())
    }
    return OwnerStateUi(owner.str("status").orEmpty(), owner.flag("doNotReadToday", "optOutToday") ||
        (owner.str("action") == "opt-out-today" && owner.flag("enabled")),
        axis("energy"), axis("company"), axis("load"), owner.str("reasoning", "reason").orEmpty(), owner.int("baselineDays"))
}

internal fun JsonObject.parsePresence(old: PresenceState, nowMs: Long): PresenceState {
    val p = section("presence", "home").section("kin").section("current").section("state")
    val m = p.section("mood", "emotion").section("drives", "needs").section("affectLayers", "affect")
    val r = p.section("rhythm").section("heartbeat", "heartbeats")
    val next = r.obj("nextThinks", "nextThink", "next", "nextAt", "nextThinkAt")
    val list = r.rows("nextThinks", "nextThink", "heartbeats").associateBy { it.str("kind", "type", "key") }
    val targets = thinkLabels.keys.associateWith { key ->
        val name = key.replaceFirstChar { it.uppercase() }
        val item = list[key] ?: (next[key] as? JsonObject) ?: r.obj(key, "next$name")
        next.str(key) ?: r.str("next${name}At", "next$name", "${key}At", "next${name}AtMs") ?:
            item.str("nextAt", "at", "targetMs", "nextAtMs", "target", "dueAt")
    }
    fun axis(key: String) = (m.int(key) ?: m.obj(key).int("value", "score"))?.coerceIn(0, 100)
    return old.copy(
        feeling = m.label("feeling", "mood") ?: old.feeling, undertone = m.label("undertone") ?: old.undertone,
        lingering = m.label("lingering") ?: old.lingering, thought = p.label("thought", "currentThought", "latestThought") ?: old.thought,
        activity = p.label("activity", "currentActivity", "doing") ?: old.activity,
        valence = m.num("valence")?.toFloat()?.coerceIn(-1f, 1f) ?: old.valence,
        arousal = m.num("arousal")?.toFloat()?.coerceIn(0f, 1f) ?: old.arousal,
        energy = axis("energy") ?: m.obj("energyContext").int("value")?.coerceIn(0, 100) ?: old.energy, boredom = axis("boredom") ?: old.boredom,
        intimacy = axis("intimacy") ?: axis("intimacyDesire") ?: old.intimacy,
        activeDesire = if ("activeDesire" in p || "active_desire" in p || "desire" in p) p.label("activeDesire", "desire") else old.activeDesire,
        nextThinks = if (targets.values.any { it != null } || r.field("nextThinks", "nextThink") != null)
            computeNextThinkItems(old.nextThinks.associate { it.kind to it.targetMs.toString() } +
                targets.filterValues { it != null }, nowMs) else old.nextThinks,
        owner = if (p.field("ownerState", "owner") is JsonObject) p.parseOwner() else old.owner,
        ambient = if (p.field("ambient") is JsonObject) p.parseAmbient() else old.ambient,
    )
}

internal fun JsonObject.calendarDate() = str("date", "day")?.let {
    runCatching { java.time.LocalDate.parse(it) }.getOrNull()
} ?: epochMillis(str("at"))?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }

internal fun JsonObject.parseCalendar(old: AlmanacState, sevenDays: Boolean = false): AlmanacState {
    val c = section("calendar", "calendar7d")
    val days = c.rows("days", "items", "calendar7d").filter { day ->
        val date = if (sevenDays) day.calendarDate()?.toString() else day.str("date", "day")
        date == null || date == old.selectedDate.toString()
    }
    val explicitDesires = c.field("desires") != null || days.any { it.field("desires") != null }
    fun collect(key: String): Entries {
        val rows = c.rows(key) + days.flatMap { day ->
            val kind = day.str("kind", "type")
            if (kind == key.removeSuffix("s") || key == "marks" && kind == "daily" ||
                key == "desires" && !explicitDesires && kind == "wish") listOf(day) else day.rows(key)
        }
        val entries = rows.map { it.entry() }.distinct()
        if (key != "routines") return entries.toImmutableList()
        val seen = mutableSetOf<Pair<String, Long>>()
        return entries.filter { row ->
            val schedule = row.id.substringBefore('@')
            val at = epochMillis(row.fields["nextAt"] ?: row.fields["atMs"] ?: row.at)
            schedule.isBlank() || at == null || seen.add(schedule to at)
        }.toImmutableList()
    }
    val desires = collect("desires")
    return old.copy(marks = collect("marks"), routines = collect("routines"), reminders = collect("reminders"),
        cycles = (c.rows("cycles", "cycle", "cyclePrediction") +
            days.flatMap { it.rows("cycles", "cycle", "cyclePrediction") }).distinct().map {
            CycleUi(it.entriesOf("predictions", "forecast", "windows"), it.entriesOf("history", "records"), it.entry(),
                it.str("nextPredicted"), it.str("windowStart"), it.str("windowEnd"))
        }.toImmutableList(), desires = if (explicitDesires || desires.isNotEmpty())
            desires.filterNot { it.kind == "archived" || it.fields["archived"] == "true" }.toImmutableList() else old.desires)
}

internal fun AlmanacState.upcoming(approvals: List<StudioApprovalUi>, now: Long): ImmutableList<NextUpItem> {
    val upcoming = mapOf("mark" to marks, "routine" to routines, "reminder" to reminders, "desire" to desires)
        .flatMap { (kind, rows) -> rows.mapNotNull { row ->
            val at = epochMillis(row.at)
            if (at != null && at < now || row.fields["done"] == "true" || row.kind in setOf("done", "cancelled", "archived") || row.fields["archived"] == "true") null
            else NextUpItem(kind, row.id, Words.discreet(row.title.ifBlank { row.text }), at)
        } }.sortedBy { it.atMs ?: Long.MAX_VALUE }
    return (approvals.map { NextUpItem("approval", it.taskId, if (it.tainted) "私密任务等待审批" else it.summary, null) } + upcoming).toImmutableList()
}

internal fun JsonObject.parsePeople(old: List<PersonUi>): ImmutableList<PersonUi> {
    val owners = rows("owners")
    val contacts = rows("contacts")
    val list = if (owners.isNotEmpty() || contacts.isNotEmpty()) owners + contacts else rows("people", "items")
    return list.map { person ->
        val id = person.str("id", "personId", "key").orEmpty()
        val owner = person in owners || person.flag("isOwner", "owner") || person.str("role") == "owner"
        PersonUi(id, person.str("name", "displayName") ?: if (owner) "主人" else "联系人", person.str("calledAs").orEmpty(),
            owner, person.buckets().ifEmpty { old.find { it.id == id }?.impressions.orEmpty() }.toImmutableMap())
    }.toImmutableList()
}

internal fun JsonObject.buckets(): ImmutableMap<String, Entries> {
    val groups = obj("impressions", "buckets")
    if (groups.isNotEmpty()) return groups.keys.associateWith { groups.entriesOf(it) }.toImmutableMap()
    return rows("impressions", "items").groupBy { it.str("bucket", "kind").orEmpty() }
        .mapValues { (_, values) -> values.map { it.entry() }.toImmutableList() }.toImmutableMap()
}

internal fun JsonObject.parseImpressionRefresh(personId: String? = null): ImpressionRefreshUi {
    val failed = field("failed")
    val failures = when {
        failed is JsonObject && failed.isEmpty() -> emptyList()
        failed is JsonObject && personId != null && personId in failed -> failed.rows(personId)
        failed is JsonPrimitive && failed.content in listOf("false", "0", "") -> emptyList()
        else -> rows("failed")
    }
    val failure = failures.firstOrNull { personId != null && it.str("personId", "text") == personId }
        ?: failures.firstOrNull()
    val details = when (val raw = field("details")) {
        is JsonObject -> if (personId == null) raw.values.filterIsInstance<JsonObject>()
            else listOfNotNull(raw[personId] as? JsonObject)
        else -> rows("details").filter { personId == null || it.str("personId") == personId }
    }
    fun JsonObject.reason() = str("error") ?: obj("error").str("message", "reason") ?: str("reason", "failedReason")
    val failedDetail = details.firstOrNull { it.str("outcome") == "failed" || it.field("error", "failedReason") != null }
    val remaining = int("remainingDirty")
    val more = flag("hasMore") || flag("remainingDirty") || (remaining ?: 0) > 0 || str("state") == "partial" ||
        details.any { it.flag("hasMore") || it.flag("remainingDirty") }
    val batches = int("batchesRun") ?: details.mapNotNull { it.int("batchesRun") }.takeIf { it.isNotEmpty() }?.sum()
        ?: if (more && failure == null && failedDetail == null) 1 else 0
    val result = ImpressionRefreshUi(hasMore = more, batchesRun = batches, summary = impressionSummary(details))
    return when {
        failure != null || failedDetail != null || str("ok") == "false" || field("error") != null -> {
            val reason = failure?.reason() ?: failure?.str("message")
                ?: failedDetail?.reason() ?: failedDetail?.str("message") ?: reason()
                ?: details.firstNotNullOfOrNull { it.reason() }
                ?: failure?.str("text")?.takeUnless { it == personId }
                ?: str("message")?.takeUnless { it.contains("整理完成") } ?: "未收到具体原因"
            val left = remaining?.takeIf { it > 0 }?.let { "，还有 $it 条没整理" }.orEmpty()
            result.copy(failedReason = reason, message = "整理失败：$reason$left")
        }
        more -> result.copy(message = remaining?.takeIf { it > 0 }?.let { "还有 $it 条没整理" } ?: "已整理 $batches 批，还有剩余记忆待继续整理")
        rows("refreshed").isNotEmpty() || batches > 0 ->
            result.copy(message = if (batches > 1) "已整理 $batches 批，整理完成" else "整理完成", done = true)
        else -> result.copy(batchesRun = 0, message = "暂无新增记忆需要整理")
    }
}

internal fun JsonObject.parsePreview(path: String): FilePreviewUi {
    val f = section("file", "preview", "audio")
    val encoded = f.field("base64", "audioBase64") as? JsonPrimitive
    return FilePreviewUi(f.str("path", "name") ?: path, f.str("mime", "mimeType", "contentType") ?: "text/plain",
        (f.field("content", "text", "base64", "audioBase64", "audio", "url") as? JsonPrimitive)?.contentOrNull.orEmpty(),
        encoded?.isString == true || encoded?.booleanOrNull == true || f.str("encoding") == "base64")
}

internal fun JsonObject.parseProvenance(seq: Long): ProvenanceUi {
    val p = section("provenance")
    val sources = p.rows("litFrom", "items", "sources")
    val nested = sources.flatMap { source ->
        source.rows("spans", "alignedSpans").map { span ->
            buildJsonObject { put("sourceId", source.entry().id) } + span
        }
    }
    return ProvenanceUi(seq, sources.map { it.entry() }.toImmutableList(), (p.rows("spans", "alignedSpans") + nested).mapNotNull {
        val start = it.int("start", "from") ?: return@mapNotNull null
        val end = it.int("end", "to") ?: return@mapNotNull null
        if (start < 0 || end < start) null else SpanUi(start, end, it.str("sourceId", "id").orEmpty())
    }.toImmutableList(), p.str("canExclude") != "false", p.str("canDelete") != "false")
}

internal fun JsonObject.parseWeatherConfig(old: WeatherSettingsUi): WeatherSettingsUi {
    val c = section("config", "weather").section("qweather")
    val mode = c.str("authMode").orEmpty()
    val apiKey = mode.equals("apikey", true)
    return WeatherSettingsUi(c.str("provider").orEmpty(), c.str("apiHost", "host").orEmpty(), mode,
        c.str("kid").orEmpty(), c.str("sub").orEmpty(), iss = c.str("iss").orEmpty(),
        hasPrivateKey = c.flag("hasPrivateKey") || (!apiKey && c.flag("hasSecret")),
        hasApiKey = c.flag("hasApiKey") || (apiKey && c.flag("hasSecret")),
        keySource = c.str("keySource"), testResult = old.testResult)
}

internal fun WeatherSettingsUi.weatherBody(secret: String, kept: WeatherSettingsUi? = null) = buildJsonObject {
    put("provider", provider)
    // Selecting a provider alone must not overwrite or validate hidden credentials.
    if (provider == "open-meteo" || (kept != null && secret.isBlank() && this@weatherBody == kept.copy(provider = provider))) return@buildJsonObject
    putJsonObject("qweather") {
        put("apiHost", apiHost.trim())
        put("authMode", authMode)
        if (authMode == "jwt") {
            if (kid.isNotBlank() || !kept?.kid.isNullOrBlank()) put("kid", kid.trim())
            if (sub.isNotBlank() || !kept?.sub.isNullOrBlank()) put("sub", sub.trim())
            if (iss.isNotBlank() || !kept?.iss.isNullOrBlank()) put("iss", iss.trim())
            if (secret.isNotBlank()) put("privateKeyPem", secret.trim())
        } else if (secret.isNotBlank()) put("apiKey", secret.trim())
    }
}

// Typed readers. The raw maps stay in here; a model gets only what a person can use.

/** A moment in any form the host writes it: milliseconds, an instant, a wall clock without a zone, or a day. */
internal fun millis(raw: String?, zone: ZoneId): Long? {
    val text = raw?.trim() ?: return null
    return text.toLongOrNull()
        ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDate.parse(text).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()
}
private val wholeDay = Regex("""\d{4}-\d{2}-\d{2}""")
private fun hourOf(ms: Long, zone: ZoneId) = DaylightBandMath.hour(ms, zone)

internal fun JsonObject.time(zone: ZoneId, vararg keys: String): Long? = millis(str(*keys), zone)
internal fun JsonObject.date(vararg keys: String): LocalDate? = str(*keys)?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
internal fun JsonObject.ref(vararg keys: String): Ref? = str(*keys)?.let(::Ref)
/** The first of the fields that holds something a person can read. */
internal fun JsonObject.human(vararg keys: String): String? = keys.firstNotNullOfOrNull { Words.human(label(it)) }
internal fun JsonObject.prose(zone: ZoneId, vararg keys: String): String? = keys.firstNotNullOfOrNull { Words.prose(label(it), zone) }
/** The same for a field somebody filled in: it keeps its wording. */
internal fun JsonObject.written(vararg keys: String): String? = keys.firstNotNullOfOrNull { Words.asWritten(label(it)) }
internal fun JsonObject.name(vararg keys: String): String? = keys.firstNotNullOfOrNull { Words.name(str(it)) }
private fun JsonObject.names(key: String): ImmutableList<String> = rows(key).mapNotNull { it.name("text", "name") }.fixed()
internal fun JsonObject.words(vararg keys: String): ImmutableList<String> =
    rows(*keys).mapNotNull { row -> row.human("text", "label", "title", "name", "summary", "tag") }.toImmutableList()
private fun <T> Iterable<T>.fixed(): ImmutableList<T> = toImmutableList()
internal fun <T : Any> JsonObject.oneOf(names: Map<String, T>, vararg keys: String): T? = str(*keys)?.let { names[it.lowercase()] }

private val notAFile = Regex("""[{}\[\]"]|^@|^\s*$""")
internal fun workFile(path: String, name: String? = null): WorkFile {
    val shown = (name ?: path).trimEnd('/').substringAfterLast('/').takeUnless(notAFile::containsMatchIn) ?: FileKind.OTHER.word
    return WorkFile(Ref(path), shown, Words.fileKind(shown))
}
internal fun JsonObject.files(vararg keys: String): ImmutableList<WorkFile> = rows(*keys).mapNotNull { row ->
    row.str("path", "file", "text", "name")?.let { workFile(it, row.str("name")) }
}.distinctBy { it.ref }.fixed()

// 此刻

private val lanes = linkedMapOf("review" to Lane.REVIEW, "daily" to Lane.DAILY, "enrichment" to Lane.ENRICHMENT, "preparation" to Lane.PREPARATION)

internal fun JsonObject.parseNow(old: NowState, zone: ZoneId): NowState {
    val home = section("home", "presence")
    val state = home.section("state")
    val overview = home.obj("overview").obj("affectLayers")
    val layers = state.obj("affectLayers", "affect")
    val mind = state.obj("appraisalSummary", "whisper")
    val last = home.obj("liveness").obj("last")
    val beats = home.obj("heartbeat")
    val drives = home.obj("drives")
    val vitals = layers.obj("vitals")
    val rhythm = state.obj("rhythm")
    val moods = state.parseMoods()
    val affect = overview + state.section("mood", "emotion") + layers
    val details = buildList {
        fun number(value: Double) = value.toString().removeSuffix(".0")
        affect.num("valence")?.let { add("愉悦度 ${number(it)}") }
        affect.num("arousal")?.let { add("唤醒度 ${number(it)}") }
        affect.num("threshold")?.let { add("阈值 ${number(it)}") }
        fun drive(key: String, name: String) {
            val row = drives.obj(key)
            val threshold = row.num("threshold") ?: return
            val current = row.num("value")?.let { " ${number(it)}" }.orEmpty()
            add("$name$current · 阈值 ${number(threshold)}")
        }
        drive("boredom", "无聊感")
        drive("intimacy", "亲密感")
    }
    fun layer(key: String) = overview.prose(zone, key) ?: layers.prose(zone, key)
    return old.copy(
        feeling = layer("feeling") ?: old.feeling,
        undertone = layer("undertone") ?: old.undertone,
        pulse = if (vitals.isEmpty()) old.pulse else vitals.num("heartRateBpm")?.roundToInt()?.takeIf { it > 0 && vitals.str("status") != "rhythm-disabled" },
        phase = if (rhythm.isEmpty()) old.phase else rhythm.takeIf { it.str("status") != "disabled" }?.oneOf(Words.phaseWords, "phase"),
        thought = mind.prose(zone, "reason", "text")?.let { Thought(it, mind.time(zone, "at")) } ?: old.thought,
        moodDetails = details.fixed(),
        moods = moods.ifEmpty { old.moods }.fixed(),
        moodGroups = if (moods.isEmpty()) old.moodGroups else state.parseMoodGroups(moods),
        nextThought = home.time(zone, "nextReview") ?: beats.time(zone, "nextReview") ?: old.nextThought,
        reachedOut = last.time(zone, "contactSentAt") ?: old.reachedOut,
        wentOut = last.time(zone, "explorationAt") ?: old.wentOut,
        newWish = last.time(zone, "wishCreatedAt") ?: old.newWish,
        beats = lanes.mapNotNull { (key, lane) -> (beats[key] as? JsonObject)?.parseBeat(lane, zone) }.ifEmpty { old.beats }.fixed(),
        resting = if (drives.isEmpty()) old.resting else drives.str("mode") == "resting",
        bored = if (drives.isEmpty()) old.bored else drives.obj("boredom").flag("bored"),
    )
}

private fun JsonObject.parseBeat(lane: Lane, zone: ZoneId): Beat {
    val state = str("state")
    return Beat(lane, state == "running", time(zone, "done") ?: if (state == "ok" || state == "complete") time(zone, "at") else null,
        oneOf(Words.beatWords, "reason"), oneOf(Words.beatWords, "state"))
}

/** The host sends a reading either as a share or as 0 to 100; [among] are the readings that came with it. */
private fun hundredth(value: Double, among: List<Double>): Int = (if (among.all { it in -1.0..1.0 }) value * 100 else value).roundToInt().coerceIn(0, 100)

private fun JsonObject.parseMoods(): List<MoodLine> {
    val dimensions = obj("dimensions")
    val rows = dimensions.keys.map { it to dimensions.obj(it) }
    val all = rows.flatMap { (_, row) -> listOfNotNull(row.num("value"), row.num("baseline")) }
    return rows.mapNotNull { (key, row) ->
        val value = row.num("value") ?: return@mapNotNull null
        val name = Words.feelingWord(key, row.str("label")) ?: return@mapNotNull null
        MoodLine(Ref(key), name, hundredth(value, all), row.num("baseline")?.let { hundredth(it, all) }, row.human("reason"))
    }
}
private fun JsonObject.parseMoodGroups(lines: List<MoodLine>): ImmutableList<MoodGroup> {
    val dimensions = obj("dimensions")
    val told = rows("dimensionGroups").mapNotNull { group ->
        Words.feelingGroup(group.str("id"), group.str("label"))?.let { name -> name to (group.field("members") as? JsonArray).orEmpty().mapNotNull { it.scalar() } }
    }.ifEmpty { dimensions.keys.groupBy { dimensions.obj(it).str("group") }.mapNotNull { (id, keys) -> Words.feelingGroup(id)?.let { it to keys } } }
    val placed = told.flatMap { it.second }.toSet()
    return (told.map { (name, keys) -> MoodGroup(name, lines.filter { it.key.raw in keys }.fixed()) } +
        MoodGroup(Words.otherFeelings, lines.filter { it.key.raw !in placed }.fixed())).filter { it.lines.isNotEmpty() }.fixed()
}

private val ownerAxes = linkedMapOf("energy" to OwnerAxisName.ENERGY, "company" to OwnerAxisName.COMPANY, "load" to OwnerAxisName.LOAD)
private val ownerBands = mapOf("low" to OwnerBand.LOW, "steady" to OwnerBand.STEADY, "high" to OwnerBand.HIGH)

internal fun JsonObject.parseReading(zone: ZoneId): OwnerReading? {
    val owner = section("ownerState", "owner")
    val axes = owner.obj("axes")
    val status = owner.str("status")
    if (axes.isEmpty() && status == null) return null
    fun reading(key: String) = axes.obj(key).num("value", "score") ?: axes.num(key)
    val all = ownerAxes.keys.mapNotNull(::reading)
    val read = ownerAxes.filterKeys { axes.field(it) != null }.map { (key, name) ->
        val row = axes.obj(key)
        val value = reading(key)
        OwnerAxis(name, value?.let { hundredth(it, all) }, value?.let { now -> row.num("baselineDelta")?.let { hundredth(now - it, all) } },
            row.oneOf(ownerBands, "band"), row.words("signals"), row.flag("overriddenByOwner"))
    }.fixed()
    val resting = status == "opted-out" || owner.flag("doNotReadToday")
    return OwnerReading(read, owner.human("reasoning", "reason"), !resting && (status == "insufficient" || read.none { it.value != null }), resting,
        owner.int("baselineDays")?.takeIf { owner.flag("baselineReady") }, owner.time(zone, "updatedAt"))
}

private val warningColours = mapOf('蓝' to WarningColour.BLUE, '黄' to WarningColour.YELLOW, '橙' to WarningColour.ORANGE, '红' to WarningColour.RED)
private val warningGrades = mapOf("minor" to WarningColour.BLUE, "moderate" to WarningColour.YELLOW, "severe" to WarningColour.ORANGE, "extreme" to WarningColour.RED)

private fun JsonObject.weather(): WeatherSlug? = str("weather35", "weatherSlug", "condition", "text", "weather")?.let { name ->
    weather35ToSlug(name).takeIf { WeatherSlug.fromSlug(name) != null || slugToWeather35(it) == name }
}
private fun JsonObject.weatherName(slug: WeatherSlug?): String? = slug?.let(::slugToWeather35) ?: human("rawText")
private fun JsonObject.skyHours(zone: ZoneId, vararg keys: String) = rows(*keys).mapNotNull {
    val at = it.time(zone, "fxTime", "at", "time") ?: return@mapNotNull null
    val slug = it.weather()
    SkyHour(at, hourOf(at, zone), slug, it.weatherName(slug), it.num("tempC", "temp"), it.int("popPct"), it.num("windSpeedKmh"))
}.fixed()

internal fun JsonObject.parseSky(zone: ZoneId): SkyNow {
    val sky = section("ambient")
    val now = sky.section("weather").section("now", "current")
    val place = sky.obj("location", "place", "geo")
    val slug = now.weather()
    return SkyNow(
        place = Words.placeName(place.str("city", "cityName"), place.str("district"), place.str("label")), near = place.name("district"),
        weather = slug, weatherName = now.weatherName(slug), temp = now.num("tempC", "temp"), feelsLike = now.num("feelsLikeC", "feelsLike"),
        hours = sky.skyHours(zone, "hourly24", "hourly").take(24).fixed(),
        warnings = sky.rows("warnings", "alerts").map { row ->
            SkyWarning(Words.warningSays(row.label("headline", "text", "title"), row.str("typeName")),
                warningColours[row.str("levelLabel")?.first()] ?: row.oneOf(warningGrades, "severity"), row.time(zone, "expireTime", "expiresAt"))
        }.fixed(),
        old = sky.flag("stale", "isStale"),
        lat = place.num("lat", "latitude")?.takeIf { it in -90.0..90.0 }, lon = place.num("lon", "lng", "longitude")?.takeIf { it in -180.0..180.0 },
    )
}

// 日子

private val dayKinds = mapOf(
    "reminder" to DayKind.REMINDER, "daily" to DayKind.DAILY, "routine" to DayKind.ROUTINE, "cycle" to DayKind.CYCLE, "held" to DayKind.HELD,
    "waiting" to DayKind.WAITING, "letter" to DayKind.LETTER, "darkroom" to DayKind.DARKROOM, "review" to DayKind.REVIEW, "step" to DayKind.STEP,
    "plan" to DayKind.PLAN, "work" to DayKind.WORK, "wish" to DayKind.WISH, "promise" to DayKind.PROMISE, "sent" to DayKind.SENT, "contact" to DayKind.SENT,
    "diary" to DayKind.DIARY, "dream" to DayKind.DREAM, "outing" to DayKind.OUTING, "exploration" to DayKind.OUTING, "wander" to DayKind.OUTING,
    "creation" to DayKind.CREATION, "mark" to DayKind.SPAN, "period" to DayKind.SPAN, "anniversary" to DayKind.ANNIVERSARY,
)
private val authors = mapOf("owner" to Author.YOU, "kin" to Author.KIN)

internal fun JsonObject.parseItems(zone: ZoneId): List<DayItem> {
    val calendar = section("calendar", "calendar7d")
    return (calendar.rows("items", "calendar7d") + calendar.rows("days").flatMap { it.rows("items") }).mapNotNull { it.parseItem(zone) }
}

/** What a reminder written for her is about: 周期预告：生理期预计 2027-01-04 前后…, 周期待确认：她记录的「生理期」原推算…. */
private val aboutCycle = Regex("""：(?:.*?的)?「?(.+?)」?\s*(?:预计|原推算)""")
private val someDate = Regex("""\d{4}-\d{2}-\d{2}""")
private val writtenBySomebody = setOf(DayKind.REMINDER, DayKind.DAILY, DayKind.ROUTINE, DayKind.SPAN, DayKind.ANNIVERSARY, DayKind.PROMISE)

private fun JsonObject.cycleRef(): Ref? =
    ref("cycleId") ?: str("id")?.takeIf { it.startsWith("cycle:") }?.let { Ref(it.removePrefix("cycle:")) }

/** What an entry says about a cycle, when it is about one. */
private fun JsonObject.cycleNote(): CycleNote? {
    val raw = str("title", "text", "label").orEmpty()
    if (oneOf(dayKinds, "kind", "type") == DayKind.CYCLE) return CycleNote(Words.cycleName(raw), Words.isPeriod(raw), date("at", "date"))
    if (cycleRef() == null && !Words.forHer.containsMatchIn(raw)) return null
    val name = aboutCycle.find(raw)?.groupValues?.get(1)
    return CycleNote(Words.cycleName(name), Words.isPeriod(name), someDate.find(raw)?.value?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
}

private fun JsonObject.parseItem(zone: ZoneId): DayItem? {
    val kind = oneOf(dayKinds, "kind", "type")
    val at = str("at", "date", "day", "atMs")
    val cycle = cycleNote()
    if (at == null && cycle == null && str("title", "text", "label") == null) return null
    val own = if (kind in writtenBySomebody) written("title", "text", "label") else human("title", "text", "label")?.removeSuffix("（已封存）")?.ifEmpty { null }
    val title = cycle?.name ?: own ?: kind?.word ?: Words.someItem
    val note = str("note")
    val hers = if (field("recipient") != null) str("recipient") == "own" else str("target") == "own"
    return DayItem(
        ref = ref("id") ?: Ref("$at $title"), kind = if (cycle == null) kind else DayKind.CYCLE, title = title, start = millis(at, zone),
        end = time(zone, "until"), allDay = at != null && wholeDay.matches(at), done = flag("done") || flag("checked"),
        author = oneOf(authors, "by"), remindBefore = int("remindBeforeMinutes"), forWhom = name("recipientName").takeUnless { hers || it == Words.you },
        forHerself = hers, note = if (cycle == null) Words.noteSays(note, zone = zone) else null, idle = note in Words.idleNotes, cycle = cycle,
        handles = DayHandles(ref("daily"), ref("reminderId"), ref("mark"), ref("schedule"), cycleRef()), whom = ref("recipient"),
    )
}

internal fun JsonObject.parseDays(old: DaysState, now: Long, zone: ZoneId, route: String, query: Map<String, String>): DaysState {
    val calendar = section("calendar", "calendar7d")
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = day(now)
    val brief = route == "calendar7d"
    val known = old.items.associateBy { it.ref to it.start }
    // The hot screen tells little more than a title: what the calendar told before of the same entry is kept.
    val fresh = parseItems(zone).map { item ->
        known[item.ref to item.start]?.takeIf { brief }?.let { it.copy(title = item.title, done = item.done, end = item.end ?: it.end) } ?: item
    }
    val told = fresh.map { it.ref to it.start }.toSet()
    val from = millis(query["from"], zone)?.let(::day)
    val until = millis(query["to"], zone)?.let(::day)
    val toldDays = fresh.mapNotNull { item -> item.start?.let(::day) }.toSet() + today
    // Asked without a range, the host answers for today, whatever day was meant: what is known of the other days stays.
    fun covers(day: LocalDate) = if (brief) day in today..today.plusDays(6) else if (from != null && until != null) day >= from && day < until else day in toldDays
    val kept = old.items.filterNot { item -> (item.ref to item.start) in told || item.start?.let { covers(day(it)) } == true }
    val cycles = if (calendar.field("cycles") is JsonArray) calendar.rows("cycles").mapNotNull { it.parseCycle() }.fixed() else old.cycles
    return old.copy(
        items = (kept + fresh).map { it.known(cycles) }.sortedBy { it.start ?: Long.MAX_VALUE }.fixed(),
        cycles = cycles,
        routines = if (calendar.field("routines") is JsonArray) calendar.rows("routines").mapNotNull { it.parseRoutine(zone) }.fixed() else old.routines,
        recipients = if (calendar.field("recipients") is JsonArray) calendar.rows("recipients").mapNotNull { row ->
            Recipient(row.ref("id") ?: return@mapNotNull null, row.recipientName() ?: return@mapNotNull null, row.flag("group"))
        }.fixed() else old.recipients,
        incomplete = calendar.flag("partial"),
    )
}

/** A cycle's reminder takes its name, its day and its note from the cycle itself. */
private fun DayItem.known(cycles: List<Cycle>): DayItem {
    val told = cycle ?: return this
    val known = cycles.find { it.ref == handles.cycle } ?: cycles.singleOrNull { it.name == told.name } ?: return this
    return copy(title = known.name, note = known.note, cycle = CycleNote(known.name, known.isPeriod, known.next ?: told.expected))
}
private fun JsonObject.recipientName() = if (str("id") == "own") Words.herself else name("name")

private fun JsonObject.parseRoutine(zone: ZoneId): Routine? {
    if (ref("id") == null && written("title", "text") == null) return null
    fun refuses(key: String) = field(key) != null && !flag(key)
    val title = written("title", "text") ?: Words.someItem
    val frozen = flag("frozen")
    return Routine(ref("id") ?: Ref(title), title, Words.ruleSays(str("rule")) ?: human("label"), time(zone, "effectiveNextAt", "nextAt"),
        if (str("recipient") == "own") Words.herself else name("recipientLabel").takeUnless { it == Words.you },
        on = !refuses("desiredActive") && (frozen || !refuses("active")), skipped = str("skippedAt").let { it != null && it != "0" }, frozen = frozen,
        whom = ref("recipient"), beat = beatsOf(str("rule")))
}

private val ruleDays = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
private val rulePart = Regex("([A-Z]+)=([^;]+)")
private val plainBeat = Regex("""^(daily|weekly)(?:\s+([1-7](?:,[1-7])*))?\s+(\d{1,2}):(\d{2})$""")
/** The rule of a routine, where it is one that can be set here: every day, or some days of the week, at one time. */
internal fun beatsOf(rule: String?): Beats? {
    val text = rule?.trim()?.removePrefix("RRULE:") ?: return null
    plainBeat.find(text)?.let { found ->
        val (kind, days, hour, minute) = found.destructured
        if ((kind == "weekly") != days.isNotEmpty()) return null
        return Beats(clock(hour.toInt(), minute.toInt()) ?: return null, days.split(',').filter(String::isNotEmpty).map { DayOfWeek.of(it.toInt()) }.toImmutableSet())
    }
    val parts = rulePart.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }
    if (parts.keys.any { it !in setOf("FREQ", "BYDAY", "BYHOUR", "BYMINUTE", "INTERVAL") } || parts["INTERVAL"].let { it != null && it != "1" }) return null
    val at = clock(parts["BYHOUR"]?.toIntOrNull() ?: return null, (parts["BYMINUTE"] ?: "0").toIntOrNull() ?: return null) ?: return null
    val days = parts["BYDAY"]?.split(',').orEmpty().map { ruleDays.indexOf(it) }
    return when {
        -1 in days -> null
        parts["FREQ"] == "DAILY" && days.isEmpty() || parts["FREQ"] == "WEEKLY" && days.isNotEmpty() -> Beats(at, days.map { DayOfWeek.of(it + 1) }.toImmutableSet())
        else -> null
    }
}
private fun clock(hour: Int, minute: Int): LocalTime? = if (hour in 0..23 && minute in 0..59) LocalTime.of(hour, minute) else null

private fun JsonObject.parseCycle(): Cycle? {
    val raw = str("title", "name")
    val ref = ref("id") ?: raw?.let(::Ref) ?: return null
    val length = num("estimatedDays", "priorDays")?.roundToInt()?.takeIf { it > 0 } ?: 0
    val isPeriod = str("purpose") == "period" || Words.isPeriod(raw)
    return Cycle(ref, Words.cycleName(raw, isPeriod), isPeriod,
        history = (field("history") as? JsonArray).orEmpty().mapNotNull { day -> day.scalar()?.let { runCatching { LocalDate.parse(it) }.getOrNull() } }.distinct().sorted().fixed(),
        next = date("nextPredicted"), from = date("windowStart"), to = date("windowEnd"), length = length, usual = num("priorDays")?.roundToInt() ?: length,
        lasts = int("durationDays")?.takeIf { it > 0 }, resting = str("state") == "paused", unconfirmed = str("state") == "due_unconfirmed", note = written("note"),
        forWhom = if (str("recipient") == "own") Words.herself else name("recipientName").takeUnless { it == Words.you },
        leadDays = int("pinnedLeadDays"), remindAt = Words.sayTime(str("remindTime")), doubt = num("stdDays")?.roundToInt(), whom = ref("recipient"))
}

private val endedPlans = setOf("done", "completed", "abandoned", "cancelled", "archived")
private val endedSteps = setOf("done", "completed", "abandoned")
internal fun JsonObject.parsePlans(zone: ZoneId): ImmutableList<Plan> = rows("plans").filter { it.str("status") !in endedPlans }.mapNotNull { row ->
    val title = row.human("title", "goal") ?: return@mapNotNull null
    Plan(row.ref("id") ?: Ref(title), title, row.human("goal")?.takeUnless { it == title }, row.str("status") == "paused", row.rows("steps").mapNotNull { step ->
        val text = step.human("goal", "title", "text") ?: return@mapNotNull null
        val gate = step.obj("execution").obj("hostGate")
        PlanStep(step.ref("id") ?: Ref(text), text, step.str("state") in endedSteps, step.time(zone, "notBefore"),
            if (gate.str("state") == "blocked") gate.reachReason()?.word ?: "先等等" else null)
    }.fixed())
}.fixed()

private val wishKinds = mapOf("create" to WishKind.MAKE, "explore" to WishKind.FIND_OUT, "contact" to WishKind.REACH_OUT)
private val wishStates = mapOf("wanted" to WishState.WANTED, "waiting" to WishState.WAITING, "in_progress" to WishState.UNDER_WAY)
internal fun JsonObject.parseWishes(vararg keys: String): ImmutableList<Wish> = rows(*keys).filterNot { row ->
    row.flag("expired") || row.str("status").let { it != null && it.lowercase() !in wishStates }
}.mapNotNull { row ->
    val title = row.human("content", "text", "title", "topic") ?: if (row.ref("id") == null) return@mapNotNull null else Words.someWish
    Wish(row.ref("id") ?: Ref(title), title, row.human("topic", "title")?.takeUnless { it == title }, row.oneOf(wishKinds, "kind"), row.oneOf(wishStates, "status"))
}.fixed()

internal fun JsonObject.parseWorries(): ImmutableList<Worry> = rows("concerns").filter { it.str("status") !in setOf("resolved", "archived", "easing") }.mapNotNull { row ->
    val title = row.human("topic", "title", "content") ?: return@mapNotNull null
    Worry(row.ref("id") ?: Ref(title), title, row.human("content", "text")?.takeUnless { it == title })
}.fixed()

internal fun JsonObject.parseStory(date: LocalDate, zone: ZoneId): DayStory {
    fun JsonObject.hour(at: Long?) = num("localHour")?.toFloat()?.takeIf { it in 0f..24f } ?: at?.let { hourOf(it, zone) }
    return DayStory(date,
        moods = rows("snapshots").mapNotNull { row ->
            val at = row.time(zone, "at", "atMs", "timestamp", "createdAt")
            DayMood(at ?: return@mapNotNull null, row.hour(at)!!, row.prose(zone, "feeling"), row.prose(zone, "undertone"), row.prose(zone, "lingering"),
                row.num("valence")?.toFloat()?.coerceIn(-1f, 1f), row.num("arousal")?.toFloat()?.coerceIn(0f, 1f), row.int("energy")?.coerceIn(0, 100))
        }.sortedBy { it.hour }.fixed(),
        moments = rows("moments").mapNotNull { row ->
            val at = row.time(zone, "at", "atMs", "timestamp")
            val cycle = row.cycleNote()
            val title = cycle?.let { Words.cycleNews(it, date) } ?: row.human("title", "text", "preview") ?: return@mapNotNull null
            DayMoment(row.ref("id") ?: Ref(title), if (cycle != null) DayKind.CYCLE else row.oneOf(dayKinds, "kind"), title,
                if (cycle != null) null else row.human("preview", "text")?.takeUnless { it == title },
                at, row.hour(at) ?: return@mapNotNull null, row.field("done")?.let { row.flag("done") }, row.ref("sourceId"))
        }.sortedBy { it.hour }.fixed(),
        weather = skyHours(zone, "hourlyWeather"),
    )
}

// 书页

internal fun JsonObject.parseCreations(zone: ZoneId): ImmutableList<Creation> = rows("creations", "items", "files").mapNotNull { row ->
    val title = row.human("title", "name", "summary") ?: return@mapNotNull null
    Creation(row.ref("id", "planId") ?: Ref(title), title, row.prose(zone, "stepGoal"), row.prose(zone, "summary", "text")?.takeUnless { it == title },
        row.time(zone, "finishedAt", "at"), row.files("artifacts", "files"))
}.fixed()

private val outingEnds = mapOf("done" to OutingEnd.DONE, "complete" to OutingEnd.DONE, "completed" to OutingEnd.DONE, "partial" to OutingEnd.PARTLY,
    "interrupted" to OutingEnd.STOPPED, "stopped" to OutingEnd.STOPPED, "failed" to OutingEnd.FAILED)
private val outingPaces = mapOf("emotion-driven" to OutingPace.BY_MOOD, "low" to OutingPace.SELDOM, "normal" to OutingPace.SOMETIMES,
    "balanced" to OutingPace.SOMETIMES, "high" to OutingPace.OFTEN)
private val cadences = mapOf("waiting" to Cadence.WAITING, "ready" to Cadence.READY)

internal fun JsonObject.parseOutings(old: ShelfState, zone: ZoneId): ShelfState {
    val out = section("outing", "explore")
    fun outing(row: JsonObject): Outing? {
        val told = row.prose(zone, "text", "summary") ?: row.obj("result").prose(zone, "summary")
        val title = row.human("title", "topic") ?: Words.human(told?.split('。', '\n')?.first()) ?: return null
        return Outing(row.ref("sourceId", "id") ?: Ref(title), title, told?.takeUnless { it.trimEnd('。') == title }, row.time(zone, "at"), row.oneOf(outingEnds, "state"))
    }
    val now = listOf("exploration" to OutingKind.WANDER, "creation" to OutingKind.MAKE)
    val controls = out.obj("controls")
    val cadence = out.obj("cadence")
    return old.copy(
        outNow = if (now.none { (key) -> out.field(key) is JsonObject }) old.outNow else now.mapNotNull { (key, kind) ->
            (out.obj(key).field("current") as? JsonObject)?.let { OutingNow(kind, it.human("title", "topic", "text"), it.time(zone, "since", "at")) }
        }.fixed(),
        outings = when {
            out.field("explorations", "findings") != null -> (out.rows("explorations") + out.rows("findings")).mapNotNull(::outing).fixed()
            old.outings.isEmpty() -> listOfNotNull(outing(out.obj("exploration").obj("last"))).fixed()
            else -> old.outings
        },
        exploring = if (controls.isEmpty()) old.exploring else ExploreHabits(controls.flag("paused"), controls.words("directions"),
            controls.oneOf(outingPaces, "frequency"), controls.int("minIntervalMinutes"), controls.words("interests"), cadence.oneOf(cadences, "state"),
            cadence.time(zone, "nextAt")),
    )
}

internal fun JsonObject.parseStickers(): ImmutableList<Sticker> = rows("memes", "items").mapNotNull { row ->
    val image = row.ref("url", "file") ?: return@mapNotNull null
    Sticker(row.ref("id") ?: image, row.human("description", "title", "name") ?: PageKind.STICKER.word, row.words("tags"), image, row.flag("animated"),
        row.num("width")?.let { w -> row.num("height")?.takeIf { it > 0 }?.let { (w / it).toFloat() } })
}.fixed()

internal fun JsonObject.parseDiary(zone: ZoneId): ImmutableList<DiaryPage> = rows("entries", "diary", "diaries", "items").mapNotNull { row ->
    val text = row.prose(zone, "text", "content", "body") ?: return@mapNotNull null
    DiaryPage(row.ref("sourceId", "id") ?: Ref(text), row.human("topic", "title"), text, row.time(zone, "at", "createdAt"), row.rows("replies").mapNotNull { reply ->
        val said = reply.prose(zone, "text", "content") ?: return@mapNotNull null
        DiaryReply(reply.ref("sourceId", "id") ?: Ref(said), said, reply.time(zone, "at", "createdAt"))
    }.fixed())
}.fixed()

internal fun JsonObject.parseLetters(old: List<Letter>, zone: ZoneId): ImmutableList<Letter> = rows("letters", "items").mapNotNull { row ->
    val ref = row.ref("id", "letterId") ?: return@mapNotNull null
    val sealed = row.str("state") == "sealed" || row.flag("sealed")
    val unlock = row.time(zone, "unlockAt")
    Letter(ref, row.str("kind") == "diary", row.human("placeholder"), row.time(zone, "createdAt"),
        if (sealed) unlock ?: Long.MAX_VALUE else null, if (sealed) null else row.time(zone, "openedAt") ?: unlock,
        if (sealed) null else row.prose(zone, "text", "content", "body") ?: old.find { it.ref == ref }?.text)
}.fixed()

internal fun List<Letter>.withText(ref: Ref, answer: JsonObject, zone: ZoneId): ImmutableList<Letter> {
    val row = answer.section("letter")
    val text = row.prose(zone, "text", "content", "body") ?: return toImmutableList()
    return map { if (it.ref == ref) it.copy(text = text, sealedUntil = null, opened = row.time(zone, "openedAt") ?: it.opened) else it }.fixed()
}

internal fun JsonObject.parseDreams(zone: ZoneId): ImmutableList<Dream> = rows("dreams", "items").mapNotNull { row ->
    val text = row.prose(zone, "text", "content") ?: return@mapNotNull null
    Dream(row.ref("sourceId", "id") ?: Ref(text), text, row.time(zone, "at", "createdAt"))
}.fixed()

internal fun JsonObject.parseNotes(zone: ZoneId): ImmutableList<WindowNote> = rows("windowNotes", "notes", "items").mapNotNull { row ->
    val text = row.prose(zone, "summary", "text") ?: return@mapNotNull null
    WindowNote(row.ref("id") ?: Ref(text), text, row.time(zone, "createdAt", "at"))
}.fixed()

private val traitStates = mapOf("established" to TraitState.SETTLED, "candidate" to TraitState.FORMING, "needs_review" to TraitState.UNSURE)
internal fun JsonObject.parseTraits(zone: ZoneId): ImmutableList<Trait> = rows("traits", "items").mapNotNull { row ->
    val text = row.prose(zone, "text", "content") ?: return@mapNotNull null
    Trait(row.ref("id") ?: Ref(text), text, row.oneOf(traitStates, "status"), row.time(zone, "updatedAt"), row.int("revision"),
        row.str("status") in setOf("revoked", "retired"))
}.fixed()
internal fun JsonObject.parseHunches(zone: ZoneId): ImmutableList<Hunch> = rows("openPredictions").mapNotNull { row ->
    val text = row.prose(zone, "statement") ?: return@mapNotNull null
    Hunch(row.ref("id") ?: Ref(text), text, row.time(zone, "windowEndsAt"), row.flag("expired"))
}.fixed()

private val glimpseKinds = mapOf("diary" to PageKind.DIARY, "dream" to PageKind.DREAM, "letter" to PageKind.LETTER, "note" to PageKind.NOTE)
internal fun JsonObject.parseGlimpse(zone: ZoneId): ImmutableList<Paper> = rows("pagesPreview", "pages", "preview", "items").mapNotNull { row ->
    val kind = row.oneOf(glimpseKinds, "kind") ?: return@mapNotNull null
    Paper(row.ref("id") ?: return@mapNotNull null, kind, if (kind == PageKind.LETTER) null else row.human("title"), null, row.time(zone, "at"))
}.fixed()

/** Everything on the shelf in one row, the latest first; what has no date comes last. */
fun ShelfState.papers(): List<Paper> = (
    creations.map { Paper(it.ref, PageKind.CREATION, it.title, it.text, it.at) } + outings.map { Paper(it.ref, PageKind.OUTING, it.title, it.text, it.at) } +
        diary.map { Paper(it.ref, PageKind.DIARY, it.title, it.text, it.at) } + dreams.map { Paper(it.ref, PageKind.DREAM, null, it.text, it.at) } +
        letters.map { Paper(it.ref, PageKind.LETTER, null, it.text ?: it.hint, it.written) } + notes.map { Paper(it.ref, PageKind.NOTE, null, it.text, it.at) } +
        stickers.map { Paper(it.ref, PageKind.STICKER, it.name, null, null) } + traits.filterNot { it.retired }.map { Paper(it.ref, PageKind.TRAIT, null, it.text, null) }
    ).ifEmpty { glimpse }.sortedByDescending { it.at ?: Long.MIN_VALUE }

// 记忆

private fun JsonObject.parseMemory(zone: ZoneId): Memory? {
    val text = prose(zone, "text", "content") ?: return null
    return Memory(ref("id", "memoryId") ?: Ref(text), text, time(zone, "at"), name("who") ?: oneOf(Words.basisWords, "basis"), flag("memorable"), flag("quiet"), ref("kind"))
}
internal fun JsonObject.parseFound(zone: ZoneId): ImmutableList<Memory> = rows("memories", "hits", "items", "results").mapNotNull {
    val text = it.str("text", "content").orEmpty()
    if (text.startsWith("Fetched http", true) || text.contains("External web content follows", true)) null else it.parseMemory(zone)
}.fixed()

private val invalidTopic = Regex("""^(?:~|\.{1,2})?[/\\]|(?:^|[\s：:])[A-Za-z]:[\\/]\S+$|\[(?:图片|文件|语音|视频)]\s*(?:[/\\]|$)""")

internal fun JsonObject.parseTopics(zone: ZoneId): ImmutableList<Topic> = rows("topics", "items").mapNotNull { row ->
    if (invalidTopic.containsMatchIn(row.str("title", "name").orEmpty())) return@mapNotNull null
    val title = row.written("title", "name") ?: return@mapNotNull null
    if (title.trim().lowercase() in setOf("topic", "message", "bash")) return@mapNotNull null
    Topic(row.ref("id") ?: Ref(title), title, row.int("count"), row.time(zone, "updatedAt"))
}.fixed()

internal fun JsonObject.parseThreads(zone: ZoneId): ImmutableList<EventThread> = (rows("threads", "events") + rows("event")).mapNotNull { row ->
    val title = row.written("title", "text") ?: return@mapNotNull null
    fun lines(vararg keys: String) = keys.flatMap { key -> row.rows(key).mapNotNull { it.prose(zone, "text", "content") } }.fixed()
    EventThread(row.ref("id") ?: Ref(title), title, row.prose(zone, "summaryText", "text")?.takeUnless { it == title }, row.time(zone, "occurredAt"),
        row.time(zone, "updatedAt", "occurredAt"), lines("narrative"), lines("conclusions"), lines("pending", "unresolved"), row.int("revision"))
}.fixed()

private val wechatStates = mapOf("ongoing" to WeChatState.ONGOING, "active" to WeChatState.ONGOING, "pending" to WeChatState.WAITING,
    "resolved" to WeChatState.SETTLED, "archived" to WeChatState.AWAY)
internal fun JsonObject.parseWeChatEvents(zone: ZoneId): ImmutableList<WeChatEvent> = (rows("events") + rows("event")).mapNotNull { row ->
    val title = row.written("title", "summary") ?: return@mapNotNull null
    WeChatEvent(row.ref("eventId", "id") ?: Ref(title), title, row.prose(zone, "summary")?.takeUnless { it == title }, row.oneOf(wechatStates, "status"),
        row.words("keyDecisions"), row.words("openItems"), row.files("relatedFiles"), row.names("convNames"), row.time(zone, "firstAt"), row.time(zone, "lastAt"),
        row.rows("timeline").mapNotNull { note -> note.prose(zone, "note", "text")?.let { WeChatNote(note.time(zone, "at"), it, note.name("convName")) } }.fixed(),
        row.int("revision"))
}.fixed()

internal fun JsonObject.parseWeChatLink(zone: ZoneId): WeChatLink {
    val row = section("status")
    val stats = row.obj("stats")
    return WeChatLink(row.flag("enabled"), row.flag("ready"), row.flag("syncing"), row.time(zone, "lastSyncAt"),
        stats.int("conversationsQuery")?.plus(stats.int("conversationsMemory") ?: 0), stats.int("eventsOngoing"), row.field("lastError") != null)
}

internal fun JsonObject.parseElsewhere(zone: ZoneId): ImmutableList<ElsewhereTurn> = rows("turns", "elsewhere", "items").mapNotNull { row ->
    val text = row.prose(zone, "text", "content") ?: return@mapNotNull null
    ElsewhereTurn(row.ref("id") ?: Ref(text), text, row.time(zone, "at"), row.str("role") == "assistant", Words.app(row.str("channel")),
        row.str("state") !in setOf("failed", "cancelled", "unknown", "needs-review", "pending"))
}.fixed()

private val tidyReasons = mapOf("expired" to TidyReason.EXPIRED, "exact_duplicate" to TidyReason.SAME, "near_duplicate" to TidyReason.ALIKE)
internal fun JsonObject.sleepSummary(): String? {
    val run = obj("run").ifEmpty { this }
    return listOfNotNull(run.int("examined")?.let { "上次检查 ${it} 条记忆" },
        run.int("archived")?.let { "归档 ${it} 条" }, run.int("synthesized")?.let { "合并 ${it} 条" },
        run.human("summary")).joinToString("，").ifBlank { null }
}

internal fun JsonObject.sleepArchive(zone: ZoneId) = rows("items").mapNotNull { row ->
    val id = row.str("archiveId") ?: return@mapNotNull null
    if (!row.flag("restorable")) return@mapNotNull null
    TidyItem(Ref(row.str("originalId") ?: id), row.str("content") ?: return@mapNotNull null, null, Ref(id), row.time(zone, "archivedAt"))
}

internal fun JsonObject.restoredMemory() = str("ok") != "false" && field("restored") != null && str("restored") != "false"

internal fun JsonObject.parseTidyUp(zone: ZoneId): TidyUp? {
    val looked = int("examined") ?: return null
    val entries = rows("archiveProposed")
    return TidyUp(looked, entries.mapNotNull { row ->
        row.prose(zone, "content", "text")?.let { TidyItem(row.ref("originalId", "id") ?: Ref(it), it, row.oneOf(tidyReasons, "reason"), row.ref("archiveId"), row.time(zone, "archivedAt"), row.flag("truncated")) }
    }.fixed(), rows("synthesisProposed").mapNotNull { it.prose(zone, "content", "text") }.fixed(), ran = field("archived", "synthesized") != null,
        archiveTotal = int("archiveTotal") ?: entries.size, hasMore = flag("hasMore") && entries.isNotEmpty(),
        nextOffset = (int("offset") ?: 0) + entries.size)
}

private val recallTiers = mapOf("direct" to RecallTier.USED, "window" to RecallTier.BESIDE)
internal fun JsonObject.parseRecalled(turn: Long, zone: ZoneId, session: Ref? = null, message: Ref? = null): Recalled {
    val told = section("provenance")
    fun may(row: JsonObject, key: String) = row.obj("actions").let { it.field(key) == null || it.flag(key) }
    return Recalled(turn, told.rows("items", "litFrom", "sources").mapNotNull { row ->
        RecalledMemory(row.parseMemory(zone) ?: return@mapNotNull null, row.oneOf(recallTiers, "tier"), row.flag("excludedInSession"), may(row, "canCorrect"), may(row, "canQuiet"),
            may(row, "canDelete"), may(row, "canExcludeInSession"))
    }.fixed(), told.rows("spans", "alignedSpans").mapNotNull { row ->
        val start = row.int("start", "from") ?: return@mapNotNull null
        val end = row.int("end", "to") ?: return@mapNotNull null
        val memory = row.ref("memoryId", "sourceId", "id") ?: return@mapNotNull null
        if (start < 0 || end <= start) null else RecalledSpan(start, end, memory)
    }.fixed(), session, message)
}

// 人物

private fun JsonObject.accounts(key: String) = obj(key).mapNotNull { (app, id) ->
    Account(Words.app(app) ?: return@mapNotNull null, Ref(id.scalar() ?: return@mapNotNull null))
}.fixed()

internal fun JsonObject.parsePeoplePage(old: PeopleState, zone: ZoneId): PeopleState {
    val rows = (rows("owners").map { it + buildJsonObject { put("role", "owner") } } + rows("contacts") + rows("people", "items"))
        .mapNotNull { row -> row.ref("id", "personId", "key")?.let { it to row } }.distinctBy { it.first }
    fun isOwner(row: JsonObject) = row.str("role") == "owner" || row.flag("isOwner", "owner")
    val you = (rows.find { it.first.raw == "person:person_a" } ?: rows.find { isOwner(it.second) })?.first
    return old.copy(
        people = rows.map { (ref, row) ->
            val name = row.name("name", "displayName")
            Person(ref, name ?: if (ref == you) Words.you else Words.thisPerson, ref == you, isOwner(row),
                row.field("proactive") == null || row.flag("proactive"), row.names("nicknames"), row.accounts("accounts"),
                row.obj("calledAs").mapNotNull { (who, called) -> Words.name(called.scalar())?.let { Calling(Ref(who), it) } }.fixed(), isNamed = name != null || ref == you)
        }.fixed(),
        groups = rows("groups").mapNotNull { row ->
            val name = row.name("name")
            PeopleGroup(row.ref("id") ?: return@mapNotNull null, name ?: Words.someGroup, row.flag("chime"), row.accounts("chats"), isNamed = name != null)
        }.fixed(),
        strangers = rows("strangers").mapNotNull { row ->
            val ref = (if (row.str("kind") == "group") row.ref("chat") else row.ref("sender")) ?: row.ref("sender", "chat", "id") ?: return@mapNotNull null
            Stranger(ref, row.name("senderName", "name"), Words.app(row.str("transport")), row.str("kind") == "group", row.time(zone, "at"), row.ref("transport"))
        }.fixed(),
        directory = if (field("people") is JsonArray) Directory(rows("people"), rows("groups")) else old.directory,
    )
}

private val impressionGroups = mapOf("fact" to ImpressionGroup.KNOWN, "preference" to ImpressionGroup.LIKES, "dated_cue" to ImpressionGroup.DATES, "recent" to ImpressionGroup.LATELY)
internal fun JsonObject.impressionSummary(details: List<JsonObject> = emptyList()): String? {
    val report = section("stats", "summary", "result")
    fun JsonObject.countOf(key: String) = int(key) ?: (get(key) as? JsonArray)?.size
    fun count(key: String) = (report.countOf(key) ?: details.sumOf { it.countOf(key) ?: 0 }).takeIf { it > 0 }
    return listOfNotNull(count("updatedOwnerEdited")?.let { "更新了 ${it} 条你编辑过的印象" },
        count("retiredOwnerEdited")?.let { "归档了 ${it} 条你编辑过的印象" },
        count("rejectedUpserts")?.let { "有 ${it} 条未保存" }).joinToString("，").ifBlank { null }
}

private fun JsonObject.impressionReason() = when (str("reason")) {
    "inferred-conflict" -> "这次听到的，和她之前的猜测不太一样"
    "owner-edited-conflict" -> "与手动编辑的内容不一致，请确认"
    "owner-edited-retire-suggested" -> "此条目由你编辑，归档前需确认"
    "inferred-retire-suggested" -> "她觉得之前的猜测可能已经不合适了"
    else -> human("reason")?.takeUnless { it.matches(Regex("[a-z]+(?:[-_][a-z]+)+")) }
}

internal fun JsonObject.parseImpressions(zone: ZoneId): ImmutableList<Impression> {
    val rows = rows("items", "impressions").ifEmpty {
        obj("buckets").flatMap { (name, _) -> obj("buckets").rows(name).map { it + buildJsonObject { put("bucket", name) } } }
    }
    return rows.mapNotNull { row ->
        val text = row.prose(zone, "text", "content") ?: return@mapNotNull null
        Impression(row.ref("id") ?: Ref(text), row.oneOf(impressionGroups, "bucket", "kind") ?: ImpressionGroup.KNOWN, text, row.date("asOf"), row.date("expiresAt"),
            row.time(zone, "updatedAt"), (row.rows("pendingSuggestion") + row.rows("pendingSuggestions")).firstOrNull()?.let {
                ImpressionChange(it.ref("suggestionId", "id"), it.str("action") == "retire", it.written("suggestedText", "text"),
                    it.oneOf(impressionGroups, "suggestedBucket", "bucket"), it.impressionReason(), it.time(zone, "createdAt"))
            })
    }.fixed()
}

private val reachReasons = mapOf(
    "off" to ReachReason.OFF, "proactive-off" to ReachReason.PROACTIVE_OFF, "not-acquainted" to ReachReason.NOT_ACQUAINTED, "quiet-hours" to ReachReason.QUIET_HOURS,
    "asked-to-wait" to ReachReason.ASKED_TO_WAIT, "waiting-for-reply" to ReachReason.WAITING_FOR_REPLY, "just-talked" to ReachReason.JUST_TALKED,
    "enough-today" to ReachReason.ENOUGH_TODAY, "paused" to ReachReason.PAUSED, "no-actionable-desire" to ReachReason.NOTHING_TO_SAY,
    "action-appraisal-pending" to ReachReason.STILL_THINKING, "attempt-in-progress" to ReachReason.ON_ITS_WAY, "draft-decision" to ReachReason.LET_IT_BE,
    "chose-to-wait" to ReachReason.LISTENING, "nothing-new" to ReachReason.NOTHING_NEW, "draft-failed" to ReachReason.NOT_WRITTEN,
    "draft or delivery conditions changed" to ReachReason.THEY_SPOKE,
)
private fun JsonObject.reachReason() = oneOf(reachReasons, "reason")
private val timesLeft = Regex("""还(?:可以|能).*?(\d+)\s*次""")

internal fun JsonObject.parseContact(old: PeopleState, now: Long, zone: ZoneId): PeopleState {
    val rules = obj("rules")
    val names = obj("people")
    val status = obj("status")
    val activity = obj("activity")
    val clock = rules.str("timeZone")?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(clock ?: zone).toLocalDate()
    val perDay = rules.int("maxPerDay")
    return old.copy(
        rules = if (rules.isEmpty()) old.rules else ContactRules(rules.flag("enabled"), rules.num("quietStart")?.toFloat(), rules.num("quietEnd")?.toFloat(), perDay,
            rules.int("minGapMinutes"), rules.flag("waitForReply"), clock),
        reach = (names.keys + status.keys + activity.keys).associateWith { id ->
            val told = status.obj(id)
            val met = activity.obj(id)
            val reached = (met.field("reached") as? JsonArray).orEmpty().mapNotNull { millis(it.scalar(), clock ?: zone) }
            Reach(
                allowed = rules.field("enabled") == null || rules.flag("enabled"), why = told.reachReason(),
                left = told.str("reason")?.let(timesLeft::find)?.groupValues?.get(1)?.toIntOrNull()
                    ?: perDay?.minus(reached.count { day(it) == day(now) })?.coerceAtLeast(0),
                isGroup = names.obj(id).flag("group"), failed = told.str("state") == "failed", last = reached.maxOrNull(), app = Words.app(met.str("via")),
                waitsUntil = met.time(clock ?: zone, "quietUntil"), clock = clock,
            )
        }.toImmutableMap(),
        deliveries = rows("deliveries").mapNotNull { it.parseDelivery(zone) }.fixed(),
    )
}

private val deliveryKinds = mapOf("reply" to DeliveryKind.REPLY, "contact" to DeliveryKind.CONTACT, "chime" to DeliveryKind.CHIME, "relay" to DeliveryKind.RELAY,
    "reminder" to DeliveryKind.REMINDER, "notice" to DeliveryKind.NOTICE)
private val deliveryStates = mapOf("accepted" to DeliveryState.ARRIVED, "pending" to DeliveryState.WAITING, "unknown" to DeliveryState.UNSURE,
    "needs-review" to DeliveryState.REVIEW, "failed" to DeliveryState.FAILED, "cancelled" to DeliveryState.CALLED_OFF, "withdrawn" to DeliveryState.TAKEN_BACK)
private fun JsonObject.parseDelivery(zone: ZoneId): Delivery? {
    val parts = rows("sent").map { it.str("state") }
    val state = when {
        flag("withdrawn") -> DeliveryState.TAKEN_BACK
        parts.isNotEmpty() && parts.size == (int("partCount") ?: parts.size) && parts.all { it == "accepted" } -> DeliveryState.ARRIVED
        str("state") != "cancelled" && "unknown" in parts -> DeliveryState.UNSURE
        else -> oneOf(deliveryStates, "state")
    }
    return Delivery(ref("id") ?: return null, oneOf(deliveryKinds, "kind"), name("name") ?: Words.someone, prose(zone, "excerpt"), Words.app(str("transport")),
        time(zone, "at"), state, time(zone, "notBefore"), time(zone, "checkAt"))
}

// 设置

internal fun JsonObject.parseHealth(zone: ZoneId): Health {
    val row = section("health")
    val frozen = row.field("frozen", "freeze")
    val asleep = (frozen as? JsonObject)?.takeIf { it.field("active") == null || it.flag("active") }
        ?.let { Asleep(it.time(zone, "since"), it.time(zone, "until")) } ?: if (row.flag("frozen")) Asleep(null, null) else null
    val checked = row.obj("checked")
    val now = row.obj("now")
    return Health(row.rows("problems").map { problem ->
        val title = problem.human("title", "text") ?: Words.someTrouble
        Trouble(problem.ref("key", "id") ?: Ref(title), title, problem.human("detail"), problem.human("todo"), problem.time(zone, "since"))
    }.fixed(), asleep, checked.keys.mapNotNull { checked.time(zone, it) }.maxOrNull(), row.words("resolved"),
        now.rows("rounds").firstOrNull()?.oneOf(lanes, "lane"), now.flag("replying"), now.flag("delivering"))
}

private val appLinks = mapOf("connected" to AppLink.CONNECTED, "reachable" to AppLink.REACHABLE, "connecting" to AppLink.CONNECTING,
    "login-required" to AppLink.NEEDS_LOGIN, "qr" to AppLink.NEEDS_LOGIN, "stopped" to AppLink.OFF, "failed" to AppLink.FAILED)
internal val voiceTones = mapOf("stella" to VoiceTone.STELLA, "tide" to VoiceTone.TIDE)
internal fun JsonObject.parseChannels(old: HouseState): HouseState {
    fun link(app: String) = if (field(app) == null) AppLink.OFF else obj(app).obj("status").oneOf(appLinks, "state")
    val status = obj("voiceStatus")
    val listens = if (status.field("hearing") != null) status.flag("hearing") else field("hearing") != null
    val speaks = if (status.field("speaking") != null) status.flag("speaking") else field("voice") != null
    return old.copy(wechat = link("wechat"), feishu = link("feishu"),
        voice = Voice(speaks, listens, obj("voice").oneOf(voiceTones, "voiceId"), flag("hasDeepSeekKey") || status.str("provider") == "deepseek"))
}

internal val paces = mapOf("active" to Pace.LIVELY, "balanced" to Pace.EVEN, "saver" to Pace.SPARING, "custom" to Pace.OWN)
internal fun JsonObject.parseRhythm(old: HouseState): HouseState = old.copy(pace = oneOf(paces, "preset") ?: old.pace,
    rhythms = obj("presets").let { told -> paces.mapNotNull { (key, pace) -> (told[key] as? JsonObject)?.rhythm()?.let { pace to it } }.toMap() }.ifEmpty { old.rhythms }.toImmutableMap())
private fun JsonObject.rhythm(): Rhythm? {
    return Rhythm(num("interactionSettleSeconds") ?: return null, num("idleMinMinutes") ?: return null, num("idleMaxMinutes") ?: return null,
        num("idleQuietMinutes") ?: return null, flag("coalesceDelivery"), num("enrichmentSettleMinutes") ?: return null, num("concernStaleDays"))
}

internal val featureKeys = mapOf("dreams" to Feature.DREAMS, "diary_replies" to Feature.DIARY_REPLIES, "sealed_entries" to Feature.LETTERS,
    "anniversaries" to Feature.ANNIVERSARIES, "window_notes" to Feature.WINDOW_NOTES, "recall_admission" to Feature.CAREFUL_RECALL, "person_impressions" to Feature.IMPRESSIONS)
internal fun JsonObject.parseSettings(old: HouseState): HouseState {
    val told = obj("features")
    // The host leaves the cards of people out while they are as they come: on.
    val features = if (told.isEmpty()) old.features else featureKeys.map { (key, feature) -> feature to (told.flag(key) || feature == Feature.IMPRESSIONS && key !in told) }.toMap().toImmutableMap()
    return old.copy(features = features, character = (get("persona") as? JsonPrimitive)?.contentOrNull?.let(::Verbatim) ?: old.character)
}

internal val answerWays = mapOf("always" to AnswerWay.ALWAYS, "autonomous" to AnswerWay.AS_SHE_LIKES)
internal fun JsonObject.parseTalk(old: HouseState): HouseState =
    old.copy(answers = oneOf(answerWays, "replyChoice") ?: old.answers, tires = obj("energy").let { if (it.field("enabled") == null) old.tires else it.flag("enabled") })
