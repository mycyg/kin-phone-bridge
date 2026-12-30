package dev.kinbridge.ui

import dev.kinbridge.ui.theme.*
import kotlinx.collections.immutable.*
import kotlinx.serialization.json.*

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
internal fun JsonObject.entry() = EntryUi(
    str("id", "key", "path", "eventId", "impressionId", "personId", "requestId", "desireId", "questionId", "checkpointId", "memoryId", "sourceId", "letterId", "diaryId", "routineId").orEmpty(),
    str("title", "name", "label", "summary", "subject").orEmpty(),
    str("text", "content", "body", "quote", "message", "description", "question", "note", "summary", "result", "output", "feeling").orEmpty(),
    str("at", "hour", "dueAt", "nextAt", "remindAt", "scheduledAt", "time", "date", "createdAt", "atMs"),
    str("kind", "type", "state", "status").orEmpty(),
    mapValues { it.value.scalar() ?: it.value.toString() }.toImmutableMap(),
    (rows("pendingSuggestion") + rows("pendingSuggestions")).map { suggestion ->
        ImpressionSuggestionUi(
            id = suggestion.str("id", "suggestionId").orEmpty(),
            action = suggestion.str("action") ?: "update",
            suggestedText = suggestion.str("suggestedText", "text").orEmpty(),
            suggestedBucket = suggestion.str("suggestedBucket", "bucket").orEmpty(),
            reason = suggestion.str("reason").orEmpty(),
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
            else NextUpItem(kind, row.id, row.title.ifBlank { row.text }, at)
        } }.sortedBy { it.atMs ?: Long.MAX_VALUE }
    return (approvals.map { NextUpItem("approval", it.taskId, if (it.tainted) "私密任务需要确认" else it.summary, null) } + upcoming).toImmutableList()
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
    val more = flag("hasMore") || details.any { it.flag("hasMore") }
    val batches = int("batchesRun") ?: details.mapNotNull { it.int("batchesRun") }.takeIf { it.isNotEmpty() }?.sum()
        ?: if (more && failure == null && failedDetail == null) 1 else 0
    val result = ImpressionRefreshUi(hasMore = more, batchesRun = batches)
    return when {
        failure != null || failedDetail != null || str("ok") == "false" || field("error") != null -> {
            val reason = failure?.reason() ?: failure?.str("message")
                ?: failedDetail?.reason() ?: failedDetail?.str("message") ?: reason()
                ?: details.firstNotNullOfOrNull { it.reason() }
                ?: failure?.str("text")?.takeUnless { it == personId }
                ?: str("message")?.takeUnless { it.contains("整理完成") } ?: "未收到具体原因"
            result.copy(failedReason = reason, message = "整理失败：$reason")
        }
        more -> result.copy(message = "已整理 $batches 批，还有剩余记忆待继续整理")
        rows("refreshed").isNotEmpty() || batches > 0 ->
            result.copy(message = if (batches > 1) "已整理 $batches 批，整理完成" else "整理完成")
        else -> result.copy(batchesRun = 0, message = "暂无新增记忆需要整理")
    }
}

internal fun impressionEditSuggestionBody(personId: String, itemId: String, accept: Boolean, suggestionId: String = "") = buildJsonObject {
    put("action", if (accept) "accept_suggestion" else "dismiss_suggestion")
    put("personId", personId)
    put("id", itemId)
    if (suggestionId.isNotBlank()) put("suggestionId", suggestionId)
}

internal fun JsonObject.parsePreview(path: String): FilePreviewUi {
    val f = section("file", "preview", "audio")
    return FilePreviewUi(f.str("path", "name") ?: path, f.str("mime", "mimeType", "contentType") ?: "text/plain",
        (f.field("content", "text", "base64", "audioBase64", "audio", "url") as? JsonPrimitive)?.contentOrNull.orEmpty(),
        f.field("base64", "audioBase64") != null || f.str("encoding") == "base64")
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
    return WeatherSettingsUi(c.str("provider").orEmpty(), c.str("apiHost", "host").orEmpty(), c.str("authMode").orEmpty(),
        c.str("kid").orEmpty(), c.str("sub").orEmpty(), iss = c.str("iss").orEmpty(),
        hasSecret = c.flag("hasSecret") || c.flag("hasApiKey") || c.flag("hasPrivateKey"), testResult = old.testResult)
}

internal fun WeatherSettingsUi.weatherBody(secret: String) = buildJsonObject {
    put("provider", provider)
    putJsonObject("qweather") {
        put("apiHost", apiHost.trim())
        put("authMode", authMode)
        if (authMode == "jwt") {
            if (kid.isNotBlank()) put("kid", kid.trim())
            if (sub.isNotBlank()) put("sub", sub.trim())
            if (iss.isNotBlank()) put("iss", iss.trim())
            if (secret.isNotBlank()) put("privateKeyPem", secret.trim())
        } else if (secret.isNotBlank()) put("apiKey", secret.trim())
    }
}
