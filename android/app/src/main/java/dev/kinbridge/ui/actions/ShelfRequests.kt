package dev.kinbridge.ui.actions

import dev.kinbridge.ui.OutingKind
import dev.kinbridge.ui.OutingPace
import dev.kinbridge.ui.Ref
import kotlinx.serialization.json.put
import java.time.LocalDate

/** How she goes about outside. What is null stays as it is. */
data class ExploreChange(val resting: Boolean? = null, val directions: List<String>? = null, val pace: OutingPace? = null, val gapMinutes: Int? = null)

internal object ShelfRequests {
    val stickers = reads("memes")
    val diary = diary()
    fun diary(limit: Int? = null, cursor: String? = null) =
        reads("diary", "limit" to limit?.toString(), "cursor" to cursor)
    val letters = reads("letters")
    val traits = reads("traits")
    val outing = reads("outing")
    val explore = reads("explore")

    fun stop(kind: OutingKind) = sends("outing/stop") { put("kind", if (kind == OutingKind.WANDER) "exploration" else "creation") }
    private val paces = mapOf(OutingPace.BY_MOOD to "emotion-driven", OutingPace.SELDOM to "low", OutingPace.SOMETIMES to "normal", OutingPace.OFTEN to "high")
    fun explore(change: ExploreChange) = sends("explore/controls") {
        known("paused", change.resting)
        change.directions?.let { words("directions", it) }
        known("frequency", change.pace?.let(paces::getValue))
        known("minIntervalMinutes", change.gapMinutes)
    }
    fun answerDiary(page: Ref, text: String) = sends("diary/reply") {
        put("reflection_id", page.raw)
        put("text", text)
    }
    fun seal(text: String, until: LocalDate) = sends("letters") {
        put("text", text)
        put("unlock_at", until.toString())
    }
    fun open(letter: Ref) = sends("letters/read") { put("id", letter.raw) }
    fun addSticker(picture: String, meaning: String, tags: List<String>, fileName: String?) = sends("memes") {
        put("action", "upload")
        put("dataUrl", picture)
        put("description", meaning)
        words("tags", tags)
        known("filename", fileName)
    }
    fun changeSticker(id: Ref, meaning: String, tags: List<String>) = sends("memes") {
        put("action", "update")
        put("id", id.raw)
        put("description", meaning)
        words("tags", tags)
    }
    fun removeSticker(id: Ref) = sends("memes") {
        put("action", "delete")
        put("id", id.raw)
    }
    /** [text] is how it should have read, where one says so. */
    fun takeBackTrait(id: Ref, revision: Int?, text: String?, why: String?) = sends("traits/revoke") {
        put("id", id.raw)
        known("revision", revision)
        known("text", text)
        known("reason", why)
    }
    val tidyTraits = sends("traits/consolidate")
}
