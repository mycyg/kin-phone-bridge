package dev.kinbridge.widget

import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.TaskState
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.comingUp
import dev.kinbridge.ui.field
import dev.kinbridge.ui.flag
import dev.kinbridge.ui.int
import dev.kinbridge.ui.isTainted
import dev.kinbridge.ui.obj
import dev.kinbridge.ui.payload
import dev.kinbridge.ui.rows
import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.str
import dev.kinbridge.ui.theme.WeatherSlug
import dev.kinbridge.ui.theme.buildSkyAndMoon
import dev.kinbridge.ui.theme.sceneFromSlug
import dev.kinbridge.ui.time
import dev.kinbridge.ui.withSection
import java.time.Instant
import java.time.ZoneId
import kotlinx.collections.immutable.toImmutableList
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** The one thing of the studio that is worth a window. [letter] is who asks, or who is at it; [taskId] is missing for what is private. */
data class WidgetTask(
    val text: String,
    val line: String?,
    val letter: String?,
    val waits: Boolean,
    val taskId: String?,
    val completed: Boolean = false,
    val activeTaskCount: Int = 0,
    val activeSpecialistCount: Int = 0,
    val waitingCount: Int = 0,
)

/** What the three windows on the home screen may say, already in words. What has no content is null, and its line is not there. */
data class WidgetSnapshot(
    val sceneSlug: String, val hourBucket: Int, val weatherSlug: WeatherSlug, val solarX: Float, val solarY: Float, val solarAltitude: Double,
    /** 安静而清醒: one word for how she is. */
    val feeling: String? = null,
    val thought: String? = null,
    /** 东京 · 晴 8°, and that there is a warning. */
    val place: String? = null,
    /** 今天 16:00, and what is then. */
    val nextWhen: String? = null, val nextReminder: String? = null,
    val task: WidgetTask? = null,
    val freshNote: String? = null,
    val revision: Long = 0,
)

fun buildWidgetSnapshot(
    presenceJson: String?, ambientJson: String?, calendarJson: String?, studioJson: String?,
    sceneSlug: String, nowMs: Long, lat: Double?, lon: Double?, zoneId: ZoneId,
    pagesPreviewJson: String? = null,
): WidgetSnapshot {
    val cleanPresence = WidgetPrivacyFilter.clean(payload(presenceJson)) as JsonObject
    val answers = listOf(
        "presence" to cleanPresence,
        "ambient" to (WidgetPrivacyFilter.clean(payload(ambientJson)) as JsonObject),
        "calendar7d" to (WidgetPrivacyFilter.clean(payload(calendarJson)) as JsonObject),
        "studioActive" to (WidgetPrivacyFilter.clean(payload(studioJson)) as JsonObject),
    )
    val state = answers.fold(KinUiState()) { known, (route, clean) ->
        known.withSection(route, clean, nowMs, zone = zoneId)
    }
    val time = Instant.ofEpochMilli(nowMs).atZone(zoneId)
    val astronomy = OfflineAstronomy.computeAstronomy(
        lat?.takeIf { it in -90.0..90.0 } ?: 0.0,
        lon?.takeIf { it in -180.0..180.0 } ?: ((time.offset.totalSeconds / 240.0 + 540) % 360 - 180),
        zoneId, nowMs,
    )
    val sun = buildSkyAndMoon(astronomy, zoneId).sky
    val sky = state.now.sky
    // Here nobody knows which of the cycles is a period once it has a name of its own: none of them is shown.
    val next = state.days.copy(items = state.days.items.filter { it.cycle == null }.toImmutableList()).comingUp(nowMs, zoneId).next
    val task = projectStudioTask(state, nowMs)
    val freshNote = projectFreshNote(cleanPresence, pagesPreviewJson, nowMs, zoneId)
    return WidgetSnapshot(
        sceneFromSlug(sceneSlug).slug, time.hour, sky?.weather ?: WeatherSlug.CLEAR, sun.sunPos.x.toFloat(), sun.sunPos.y.toFloat(), sun.altDeg,
        feeling = state.now.feeling?.let(::oneFeeling).said(), thought = state.now.thought?.text.said(), place = sky?.let { listOfNotNull(Words.sayPlace(it), "有预警".takeIf { _ -> it.warnings.isNotEmpty() }).joinToString(" · ") }.said(),
        nextWhen = next?.start?.let { Words.sayWhen(it, nowMs, next.allDay, zoneId) }, nextReminder = next?.let { Words.itemDiscreet(it, time.toLocalDate()) }.said(),
        task = task,
        freshNote = freshNote,
    )
}

/** 安静而清醒 out of 安静而清醒，有点惦记温室的补丁. */
internal fun oneFeeling(sentence: String): String? = sentence.split('，', '。', '；', ',').first().trim().takeIf { it.length in 1..12 }

/** Nothing about a period leaves the calendar, whoever mentions it, and nothing private leaves the app. */
private fun String?.said(): String? = WidgetPrivacyFilter.redactText(this, false, "").ifEmpty { null }?.let(Words::discreet)

internal fun projectStudioTask(state: KinUiState, nowMs: Long): WidgetTask? {
    val summary = projectStudioWidget(
        StudioWidgetInput(
            tasks = state.work.tasks.filterNot { it.away }.map(::toStudioInput),
            nowMs = nowMs,
        )
    )
    if (state.studio.pendingApprovals.firstOrNull()?.tainted == true) {
        return WidgetTask(
            text = "工作室有一项私密任务等待审批",
            line = null,
            letter = null,
            waits = true,
            taskId = null,
            completed = false,
            activeTaskCount = summary.activeTaskCount.coerceAtLeast(1),
            activeSpecialistCount = summary.activeSpecialistCount,
            waitingCount = summary.waitingCount.coerceAtLeast(1),
        )
    }
    val primary = summary.primary ?: return null
    val waits = primary.status == StudioWidgetStatus.WAITING
    val completed = primary.status == StudioWidgetStatus.COMPLETED
    if (primary.isConfidential) {
        val text = when (primary.status) {
            StudioWidgetStatus.WAITING -> "工作室有一项私密任务等待审批"
            StudioWidgetStatus.RUNNING -> "私密任务进行中"
            StudioWidgetStatus.COMPLETED -> "工作室已完成一项私密任务"
        }
        return WidgetTask(
            text = text,
            line = null,
            letter = null,
            waits = waits,
            taskId = null,
            completed = completed,
            activeTaskCount = summary.activeTaskCount,
            activeSpecialistCount = summary.activeSpecialistCount,
            waitingCount = summary.waitingCount,
        )
    }
    val headline = primary.headline.said()
    val detail = primary.detail.said()
    val says = when (primary.status) {
        StudioWidgetStatus.WAITING -> detail ?: headline ?: "有一项任务等待审批"
        StudioWidgetStatus.RUNNING -> headline ?: "工作室有一项任务进行中"
        StudioWidgetStatus.COMPLETED -> headline ?: "工作室已完成一项任务"
    }
    val line = when (primary.status) {
        StudioWidgetStatus.WAITING -> headline
        StudioWidgetStatus.RUNNING, StudioWidgetStatus.COMPLETED -> detail
    }?.takeIf { it != says }
    return WidgetTask(
        text = says,
        line = line,
        letter = primary.actorLetter,
        waits = waits,
        taskId = primary.taskId?.takeUnless { WidgetPrivacyFilter.containsSensitiveRef(it) || Words.discreet(it) != it },
        completed = completed,
        activeTaskCount = summary.activeTaskCount,
        activeSpecialistCount = summary.activeSpecialistCount,
        waitingCount = summary.waitingCount,
    )
}

private fun toStudioInput(task: WorkTask): StudioTaskInput {
    val ask = task.approvals.firstOrNull()
    val question = task.questions.firstOrNull()
    val by = ask?.by ?: question?.by ?: task.busy.firstOrNull()?.helper
    val state = when {
        task.needsYou -> StudioTaskState.WAITING
        task.state == TaskState.RUNNING -> StudioTaskState.RUNNING
        task.state == TaskState.DONE -> StudioTaskState.COMPLETED
        task.state == TaskState.FAILED -> StudioTaskState.FAILED
        else -> StudioTaskState.STOPPED
    }
    // Completed tasks without a completion timestamp stay quiet so old undated entries do not pop up.
    val updatedAt = when (state) {
        StudioTaskState.COMPLETED -> task.ended ?: Long.MIN_VALUE
        else -> task.ended ?: task.since ?: 0L
    }
    return StudioTaskInput(
        id = task.ref.raw,
        title = task.title,
        statusLine = task.line,
        state = state,
        needsUser = task.needsYou,
        confidential = task.confidential,
        actorLetter = by?.letter,
        activeSpecialists = task.busy.size,
        updatedAtMs = updatedAt,
        pendingAskText = ask?.text ?: question?.text,
    )
}

// The hot screen omits completion times and active runs. Join only those fields, never
// bring full task descriptions, tool arguments or results onto the launcher.
internal fun widgetWork(hot: JsonObject, work: JsonObject): JsonObject {
    val details = (WidgetPrivacyFilter.clean(work) as JsonObject).rows("work").associateBy { it.str("id") }
    val tasks = (WidgetPrivacyFilter.clean(hot) as JsonObject).rows("studioActive", "items", "tasks", "work")
    return buildJsonObject {
        put("items", JsonArray(tasks.map { task ->
            val id = task.str("id") ?: return@map task
            val row = details[id] ?: return@map task
            if (row.isTainted()) return@map row
            if (task.isTainted() || row.int("generation") != task.int("generation") || row.str("state") != task.str("state"))
                return@map task
            val runs = (row.rows("doing") + row.rows("activeRuns")).filter { it.str("state") != "ended" }
                .mapNotNull { it.str("specialistId") }.distinct()
            JsonObject(task + buildJsonObject {
                row.str("ended")?.let { put("ended", it) }
                if (runs.isNotEmpty()) put("doing", JsonArray(runs.map { buildJsonObject { put("specialistId", it) } }))
            })
        }))
    }
}

// The full creations list has no per-title privacy guarantee. Only the number is needed.
internal fun widgetPages(hot: JsonObject, creations: JsonObject): JsonObject {
    val pages = (WidgetPrivacyFilter.clean(hot) as JsonObject).rows("pagesPreview", "items")
    if (pages.any { it.str("kind") == "creation" }) return hot
    val fresh = (WidgetPrivacyFilter.clean(creations) as JsonObject).rows("creations").mapNotNull { row ->
        val at = row.str("finishedAt") ?: return@mapNotNull null
        if (row.isTainted() || row.rows("artifacts").any { it.str("path")?.startsWith(".kin-sensitive/") == true }) return@mapNotNull null
        buildJsonObject { put("kind", "creation"); put("at", at) }
    }
    return buildJsonObject { put("items", JsonArray(pages + fresh)) }
}

private const val FRESH_WINDOW_MS = 24L * 60 * 60 * 1000

internal fun projectFreshNote(presence: JsonObject, pagesPreviewJson: String?, nowMs: Long, zoneId: ZoneId): String? {
    var unreadLetters = presence.obj("letters").int("unread", "fresh") ?: 0
    var freshCreations = presence.obj("creations").int("fresh") ?: 0
    var latestLetterTitle: String? = null
    var latestCreationTitle: String? = null
    var confidentialLetter = false
    var confidentialCreation = false

    if (!pagesPreviewJson.isNullOrBlank()) {
        val raw = WidgetPrivacyFilter.clean(payload(pagesPreviewJson))
        val items = when (raw) {
            is JsonArray -> raw.mapNotNull { it as? JsonObject }
            is JsonObject -> raw.rows("pagesPreview", "items")
            else -> emptyList()
        }
        var previewLetters = 0
        var previewCreations = 0
        for (item in items) {
            val kind = item.str("kind") ?: continue
            val at = item.time(zoneId, "at", "finished_at", "written_at")
            val recent = at != null && nowMs - at in 0..FRESH_WINDOW_MS
            when (kind) {
                "letter" -> {
                    val unread = when {
                        item.field("unread") != null -> item.flag("unread")
                        item.flag("opened") || item.field("openedAt") != null || item.str("state") in setOf("opened", "sealed") -> false
                        else -> recent
                    }
                    if (unread) {
                        previewLetters++
                        if (item.isTainted()) confidentialLetter = true
                        if (latestLetterTitle == null) latestLetterTitle = item.str("title")
                    }
                }
                "creation" -> {
                    if (item.flag("fresh") || item.field("fresh") == null && recent) {
                        previewCreations++
                        if (item.isTainted()) confidentialCreation = true
                        if (latestCreationTitle == null) latestCreationTitle = item.str("title")
                    }
                }
            }
        }
        unreadLetters = maxOf(unreadLetters, previewLetters)
        freshCreations = maxOf(freshCreations, previewCreations)
    }

    val highlight = projectFreshHighlight(
        FreshShelfInput(
            unreadLetters = unreadLetters,
            freshCreations = freshCreations,
            latestLetterTitle = latestLetterTitle.said(),
            latestCreationTitle = latestCreationTitle.said(),
            confidentialLetter = confidentialLetter,
            confidentialCreation = confidentialCreation,
        )
    ) ?: return null

    val title = highlight.previewTitle.said()?.takeUnless { it == "时光信" }
    return when (highlight.kind) {
        FreshKind.LETTER -> when {
            highlight.secondaryCount > 0 -> "有新的时光信和手作"
            highlight.totalFreshCount > 1 -> "有 ${highlight.totalFreshCount} 封新时光信"
            title != null -> "时光信 · $title"
            else -> "有一封新时光信"
        }
        FreshKind.CREATION -> when {
            highlight.totalFreshCount > 1 -> "有 ${highlight.totalFreshCount} 件新手作"
            title != null -> "新手作 · $title"
            else -> "有一件新手作"
        }
    }.said()
}
