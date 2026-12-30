package dev.kinbridge.widget

import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.comingUp
import dev.kinbridge.ui.payload
import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.theme.WeatherSlug
import dev.kinbridge.ui.theme.buildSkyAndMoon
import dev.kinbridge.ui.theme.sceneFromSlug
import dev.kinbridge.ui.withSection
import java.time.Instant
import java.time.ZoneId
import kotlinx.collections.immutable.toImmutableList
import kotlinx.serialization.json.JsonObject

/** The one thing of the studio that is worth a window. [letter] is who asks, or who is at it; [taskId] is missing for what is private. */
data class WidgetTask(val text: String, val line: String?, val letter: String?, val waits: Boolean, val taskId: String?)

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
)

fun buildWidgetSnapshot(
    presenceJson: String?, ambientJson: String?, calendarJson: String?, studioJson: String?,
    sceneSlug: String, nowMs: Long, lat: Double?, lon: Double?, zoneId: ZoneId,
): WidgetSnapshot {
    val answers = listOf("presence" to presenceJson, "ambient" to ambientJson, "calendar7d" to calendarJson, "studioActive" to studioJson)
    val state = answers.fold(KinUiState()) { known, (route, raw) ->
        known.withSection(route, WidgetPrivacyFilter.clean(payload(raw)) as JsonObject, nowMs, zone = zoneId)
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
    return WidgetSnapshot(
        sceneFromSlug(sceneSlug).slug, time.hour, sky?.weather ?: WeatherSlug.CLEAR, sun.sunPos.x.toFloat(), sun.sunPos.y.toFloat(), sun.altDeg,
        feeling = state.now.feeling?.let(::oneFeeling).said(), thought = state.now.thought?.text.said(), place = sky?.let { listOfNotNull(Words.sayPlace(it), "有预警".takeIf { _ -> it.warnings.isNotEmpty() }).joinToString(" · ") }.said(),
        nextWhen = next?.start?.let { Words.sayWhen(it, nowMs, next.allDay, zoneId) }, nextReminder = next?.let { Words.itemDiscreet(it, time.toLocalDate()) }.said(),
        task = if (state.studio.pendingApprovals.firstOrNull()?.tainted == true)
            WidgetTask("工作室有件私密的事等你点头", null, null, true, null)
        else state.work.foremost?.let(::windowOf),
    )
}

/** 安静而清醒 out of 安静而清醒，有点惦记温室的补丁. */
internal fun oneFeeling(sentence: String): String? = sentence.split('，', '。', '；', ',').first().trim().takeIf { it.length in 1..12 }

/** Nothing about a period leaves the calendar, whoever mentions it, and nothing private leaves the app. */
private fun String?.said(): String? = WidgetPrivacyFilter.redactText(this, false, "").ifEmpty { null }?.let(Words::discreet)

private fun windowOf(task: WorkTask): WidgetTask {
    if (task.confidential) {
        return WidgetTask(if (task.needsYou) "工作室有件私密的事等你点头" else "正在做一件私密的事", null, null, task.needsYou, null)
    }
    val title = task.title.said()
    val ask = task.approvals.firstOrNull()
    val question = task.questions.firstOrNull()
    val by = ask?.by ?: question?.by ?: task.busy.firstOrNull()?.helper
    val says = when {
        !task.needsYou -> title ?: "工作室里有件事正在做"
        else -> (ask?.text ?: question?.text ?: task.line).said() ?: "有件事等你点头"
    }
    val line = if (task.needsYou) title else task.line.said()
    return WidgetTask(says, line.takeIf { it != says }, by?.letter, task.needsYou, task.ref.raw.takeUnless(WidgetPrivacyFilter::containsSensitiveRef))
}
