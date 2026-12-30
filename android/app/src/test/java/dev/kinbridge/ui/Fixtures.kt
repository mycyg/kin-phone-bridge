package dev.kinbridge.ui

import dev.kinbridge.ui.actions.StudioRequests
import kotlinx.serialization.json.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Answers of the host as they come over the wire, and the moment and place in which they are read. */
object Fixtures {
    val zone: ZoneId = ZoneOffset.ofHours(8)
    val now: Long = Instant.parse("2026-12-30T03:31:46Z").toEpochMilli()
    val today: LocalDate = LocalDate.of(2026, 12, 30)

    fun raw(name: String): JsonObject = payload(javaClass.getResource("/fixtures/$name.json")!!.readText())

    /** Every reading the app makes: the fixture, the route it answers, and what was asked. The studio's room is work_greenhouse. */
    class Reading(val file: String, val route: String, val query: Map<String, String> = emptyMap(), val part: String? = null) {
        fun data(source: JsonObject = raw(file)): JsonObject = when (val value = part?.let { source[it] }) {
            null -> source
            is JsonObject -> value
            else -> payload(value.toString())
        }
    }

    private val room = mapOf("workId" to "work_greenhouse")
    val hot = listOf("presence", "ambient", "calendar7d", "pagesPreview", "studioActive", "studioRoomTails").map { Reading("hot-screen", it, part = it) }
    val asked = listOf(
        Reading("home", "home"), Reading("rhythm", "rhythm"), Reading("ambient", "ambient"), Reading("owner-state", "owner-state"),
        Reading("day-timeline", "day-timeline", mapOf("date" to "2026-12-30")), Reading("calendar", "calendar", mapOf("from" to "2026-12-29T16:00:00.000Z", "to" to "2027-01-06T16:00:00.000Z", "ahead" to "1")),
        Reading("creations", "creations"), Reading("outing", "outing"), Reading("explore", "explore"), Reading("memes", "memes"),
        Reading("diary", "diary"), Reading("letters", "letters"), Reading("dreams", "dreams"), Reading("window-notes", "window-notes"),
        Reading("traits", "traits"), Reading("recall", "recall", mapOf("query" to "")), Reading("memories-topics", "memories/topics"),
        Reading("memories-events", "memories/events"), Reading("memories-event", "memories/event", mapOf("id" to "ev_greenhouse")),
        Reading("wechat-archive-events", "wechat-archive/events"), Reading("wechat-archive-status", "wechat-archive/status"),
        Reading("memory-sleep-preview", "memory/sleep/preview"), Reading("elsewhere", "elsewhere"), Reading("people", "people"),
        Reading("contact", "contact"), Reading("impressions", "impressions"), Reading("orchestrator-quota", "orchestrator/quota"),
        Reading("work", "work", mapOf("includeArchived" to "1")), Reading("work-room", "work/room", mapOf("id" to "work_greenhouse")),
        Reading("steward-checkpoints", "steward/checkpoints", room), Reading("steward-goal", "steward/goal", room),
        Reading("skills-recipes", "skills/recipes", room), Reading("work-output", "work/output", mapOf("id" to "work_greenhouse", "runId" to "run_agy_1", "offset" to "0")),
        Reading("provenance", "chat/provenance", mapOf("sessionSeq" to "42", "sessionId" to "app", "messageId" to "msg_42")), Reading("health", "health"), Reading("channels", "channels"),
        Reading("wechat-archive-event", "wechat-archive/event", mapOf("eventId" to "tgev_01")), Reading("settings", "settings"), Reading("talk", "talk"),
        Reading("orchestrator-config", "orchestrator/config"),
    )

    val start = KinUiState(studio = StudioState(selectedTaskId = "work_greenhouse"))
    fun KinUiState.read(reading: Reading, data: JsonObject = reading.data()) = withSection(reading.route, data, Fixtures.now, reading.query, zone)
    fun read(vararg files: String, from: KinUiState = start): KinUiState =
        files.fold(from) { state, file -> (hot + asked).filter { it.file == file }.fold(state) { s, r -> s.read(r) } }
    fun everything(): KinUiState = (hot + asked).fold(start) { state, reading -> state.read(reading) }
}

/** What an answer to a request for a nod says to the host. */
internal fun StudioApprovalUi.answerBody(allow: Boolean, forTask: Boolean): JsonObject = StudioRequests.answer(this, 1, allow, forTask).body!!
