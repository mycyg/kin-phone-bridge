package dev.kinbridge.widget

import dev.kinbridge.network.KIN_REF_REGEX
import dev.kinbridge.network.isShutter
import dev.kinbridge.ui.*
import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.theme.*
import kotlinx.collections.immutable.toImmutableList
import kotlinx.serialization.json.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object WidgetPrivacyFilter {
    fun containsSensitiveRef(text: String?): Boolean =
        text != null && (KIN_REF_REGEX.containsMatchIn(text) || text.contains("@kin-ref:", ignoreCase = true))

    fun redactText(text: String?, tainted: Boolean, fallback: String): String =
        if (tainted || text.isNullOrBlank() || containsSensitiveRef(text)) fallback else text.trim()

    fun redactStudioTitle(title: String?, tainted: Boolean) =
        if (tainted) "工作室有一项私密任务等待确认" else redactText(title, false, "有一项任务等待确认")

    // Drop private branches before flattening labels, so a parent flag also protects every child.
    internal fun clean(node: JsonElement): JsonElement = when (node) {
        is JsonArray -> JsonArray(node.map(::clean))
        is JsonObject -> when {
            node.isShutter() -> emptyObject
            node.isTainted() -> buildJsonObject {
                put("tainted", true)
                // Keep join keys only until separately listed approvals have inherited the task flag.
                for (key in listOf("id", "taskId", "roomId", "approvalId")) {
                    node.str(key)?.takeUnless(::containsSensitiveRef)?.let { put(key, it) }
                }
                for (key in listOf("pendingApprovals", "asks", "approvals", "pendingAsks", "tasks", "work", "items", ".ask", "pending")) {
                    val rows = node.field(key) as? JsonArray ?: continue
                    put(key, JsonArray(rows.map { clean(it.rowWithTaint()) }))
                }
            }
            else -> JsonObject(node.mapValues { clean(it.value) })
        }
        is JsonPrimitive -> if (containsSensitiveRef(node.content)) JsonNull else node
    }

    private fun JsonElement.rowWithTaint() = (this as? JsonObject ?: emptyObject) + buildJsonObject { put("tainted", true) }
}

data class WidgetSnapshot(
    val sceneSlug: String, val hourBucket: Int, val weatherSlug: WeatherSlug, val weather35: String,
    val tempC: Double?, val city: String, val feeling: String, val valence: Float, val arousal: Float,
    val latestThought: String, val nextThink: String, val nextReminder: String,
    val sunrise: String, val sunset: String, val moonrise: String, val moonset: String,
    val moonPhase: String, val sunUp: Boolean, val solarX: Float, val solarY: Float, val solarAltitude: Double,
    val hasWarning: Boolean, val activeTasks: Int, val workerCount: Int, val pendingAsks: Int,
    val approvalSummary: String, val taskId: String?,
) {
    val temperature get() = tempC?.let { "${it.toInt()}°" }.orEmpty()
    val celestialLabel get() = if (sunUp) "日落 $sunset" else moonPhase
}

fun buildWidgetSnapshot(
    presenceJson: String?, ambientJson: String?, calendarJson: String?, studioJson: String?,
    sceneSlug: String, nowMs: Long, lat: Double?, lon: Double?, zoneId: ZoneId,
): WidgetSnapshot {
    fun read(raw: String?) = WidgetPrivacyFilter.clean(payload(raw)) as JsonObject
    fun safe(value: String?, fallback: String = "") = WidgetPrivacyFilter.redactText(value, false, fallback)
    val p = read(presenceJson).parsePresence(PresenceState(), nowMs)
    val a = read(ambientJson).takeIf { it.isNotEmpty() }?.parseAmbient() ?: p.ambient
    val time = Instant.ofEpochMilli(nowMs).atZone(zoneId)
    val today = time.toLocalDate()
    val calendar = read(calendarJson).section("calendar", "calendar7d")
    val studio = read(studioJson)
    val tasks = studio.parseTasks().filter { it.group == StudioGroup.WAITING || it.group == StudioGroup.RUNNING }
    val approvals = studio.allApprovals(tasks)
    val first = approvals.firstOrNull()
    val task = if (first == null) tasks.firstOrNull() else tasks.find { it.id == first.taskId }
    val astro = OfflineAstronomy.computeAstronomy(
        lat?.takeIf { it in -90.0..90.0 } ?: 0.0,
        lon?.takeIf { it in -180.0..180.0 } ?: ((time.offset.totalSeconds / 240.0 + 540) % 360 - 180),
        zoneId, nowMs,
    )
    val sky = buildSkyAndMoon(astro, zoneId).sky
    val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(zoneId)
    fun clock(ms: Long?) = ms?.let { formatter.format(Instant.ofEpochMilli(it)) } ?: "—"
    val think = p.nextThinks.firstOrNull { it.targetMs >= nowMs } ?: p.nextThinks.lastOrNull()
    val reminders = calendar.entriesOf("reminders") + calendar.rows("days", "items", "calendar7d").flatMap { day ->
        val date = day.str("date", "day")
        when {
            date != null && date < today.toString() -> emptyList()
            day.str("kind", "type") == "reminder" -> listOf(day.entry())
            else -> day.entriesOf("reminders")
        }
    }
    val reminder = AlmanacState(selectedDate = today, reminders = reminders.toImmutableList())
        .upcoming(emptyList(), nowMs).firstOrNull()
    val summary = when {
        first != null -> WidgetPrivacyFilter.redactStudioTitle(first.summary.ifBlank { task?.title.orEmpty() },
            first.tainted || task?.tainted == true)
        task != null -> WidgetPrivacyFilter.redactText(task.title, task.tainted, "工作室有任务进行中")
        else -> "暂时没有待确认的任务"
    }
    return WidgetSnapshot(
        sceneFromSlug(sceneSlug).slug, time.hour, a.weatherSlug, safe(a.weather35), a.tempC, safe(a.city),
        safe(p.feeling, "此刻"), p.valence, p.arousal, safe(p.thought, "还没有新的想法"),
        think?.let { "${it.label} · ${it.countdown}" }.orEmpty(), safe(reminder?.title, "暂无提醒"),
        clock(astro.sunriseMs), clock(astro.sunsetMs), clock(astro.moonriseMs), clock(astro.moonsetMs),
        astro.moonPhase.slug.labelZh, astro.isSunUp, sky.sunPos.x.toFloat(), sky.sunPos.y.toFloat(), sky.altDeg,
        a.warnings.isNotEmpty(), studio.int("activeTaskCount", "activeTasks") ?: tasks.size,
        studio.int("workerCount", "activeWorkers") ?: tasks.sumOf { it.workerCount },
        studio.int("pendingAskCount", "pendingAsks") ?: approvals.size, summary,
        if (task?.tainted == true || first?.tainted == true) null
        else safe(first?.taskId).ifBlank { safe(task?.id) }.ifBlank { null },
    )
}
