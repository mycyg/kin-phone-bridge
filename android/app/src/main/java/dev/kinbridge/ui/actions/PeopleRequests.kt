package dev.kinbridge.ui.actions

import dev.kinbridge.ui.Calling
import dev.kinbridge.ui.Directory
import dev.kinbridge.ui.Impression
import dev.kinbridge.ui.ImpressionGroup
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.rows
import dev.kinbridge.ui.str
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.ZoneId

/** What a person can be told to be. What is null stays as it is. */
data class PersonChange(
    val name: String? = null, val nicknames: List<String>? = null, val calls: List<Calling>? = null, val mayReachOut: Boolean? = null,
    /** By the app's own key, as [dev.kinbridge.ui.Stranger.appRef] has it. An empty address takes it away. */
    val accounts: Map<String, String>? = null,
)
data class GroupChange(val name: String? = null, val mayJoinIn: Boolean? = null, val chats: Map<String, String>? = null)
/** When she may speak first. What is null stays as it is; the hours are those of a clock, 22.5 for half past ten. */
data class RulesChange(
    val on: Boolean? = null, val quietFrom: Float? = null, val quietTo: Float? = null, val perDay: Int? = null, val gapMinutes: Int? = null,
    val waitsForReply: Boolean? = null, val clock: ZoneId? = null,
)
/** Something known of somebody. [until] only counts for what is recent. */
data class ImpressionDraft(val group: ImpressionGroup, val text: String, val on: LocalDate? = null, val until: LocalDate? = null, val hint: String? = null)

/** What to do about something that is on its way. */
enum class DeliveryAct(internal val key: String) {
    RETRY("retry"), CANCEL("cancel"), ARRIVED("confirm-delivered"), NOT_ARRIVED("confirm-not-delivered"), DISMISS("dismiss")
}

internal object PeopleRequests {
    val people = reads("people")
    val contact = reads("contact")
    val impressions = reads("impressions")

    fun rules(change: RulesChange) = sends("contact") {
        known("enabled", change.on)
        known("quietStart", change.quietFrom?.let(::plain))
        known("quietEnd", change.quietTo?.let(::plain))
        known("maxPerDay", change.perDay)
        known("minGapMinutes", change.gapMinutes)
        known("waitForReply", change.waitsForReply)
        known("timeZone", change.clock?.id)
    }
    fun delivery(id: Ref, act: DeliveryAct) = sends("contact/delivery") {
        put("id", id.raw)
        put("action", act.key)
    }
    fun clearWait(id: Ref) = sends("contact/wait") { put("id", id.raw) }

    private val buckets = mapOf(ImpressionGroup.KNOWN to "fact", ImpressionGroup.LIKES to "preference", ImpressionGroup.DATES to "dated_cue", ImpressionGroup.LATELY to "recent")
    fun impression(person: Ref, draft: ImpressionDraft, id: Ref?) = sends("impressions/edit") {
        put("action", "upsert")
        put("personId", person.raw)
        known("id", id?.raw)
        put("bucket", buckets.getValue(draft.group))
        put("text", draft.text)
        known("asOf", draft.on?.toString())
        known("expiresAt", draft.until?.takeIf { draft.group == ImpressionGroup.LATELY }?.toString())
        known("recallHint", draft.hint)
    }
    private fun impression(action: String, person: Ref, id: Ref) = sends("impressions/edit") {
        put("action", action)
        put("personId", person.raw)
        put("id", id.raw)
    }
    fun forget(person: Ref, impression: Impression) = impression("delete", person, impression.ref)
    fun suggestion(person: Ref, impression: Ref, accept: Boolean) = impression(if (accept) "accept_suggestion" else "dismiss_suggestion", person, impression)
    fun refresh(person: Ref? = null) = sends("impressions/refresh") { known("personId", person?.raw) }

    // People and groups go to the host all at once: what the phone knows nothing of has to come along unharmed.

    private fun save(people: List<JsonObject>, groups: List<JsonObject>) = sends("people") {
        put("people", JsonArray(people))
        put("groups", JsonArray(groups))
    }
    private fun List<JsonObject>.with(id: Ref?, fresh: () -> JsonObject, change: (JsonObject) -> JsonObject): List<JsonObject> =
        if (id == null) this + change(fresh()) else map { if (it.str("id") == id.raw) change(it) else it }

    fun person(all: Directory, id: Ref?, change: PersonChange) = save(all.people.with(id, { newPerson }) { old ->
        old.changed(
            "name" to change.name?.let(::JsonPrimitive), "nicknames" to change.nicknames?.let { JsonArray(it.map(::JsonPrimitive)) },
            "calledAs" to change.calls?.let { calls -> JsonObject(calls.associate { it.who.raw to JsonPrimitive(it.name) }) },
            "proactive" to change.mayReachOut?.let(::JsonPrimitive), "accounts" to change.accounts?.addresses(old["accounts"]),
        )
    }, all.groups)
    fun group(all: Directory, id: Ref?, change: GroupChange) = save(all.people, all.groups.with(id, { newGroup }) { old ->
        old.changed("name" to change.name?.let(::JsonPrimitive), "chime" to change.mayJoinIn?.let(::JsonPrimitive), "chats" to change.chats?.addresses(old["chats"]))
    })
    fun without(all: Directory, id: Ref) = save(all.people.filterNot { it.str("id") == id.raw }, all.groups.filterNot { it.str("id") == id.raw })

    fun remove(id: Ref) = sends("people") { put("removeId", id.raw) }
    fun removalBody(current: JsonObject, id: String): JsonObject {
        if (current["people"] !is JsonArray || current["groups"] !is JsonArray)
            throw java.io.IOException("通讯录没读完整")
        return without(Directory(current.rows("people"), current.rows("groups")), Ref(id)).body!!
    }

    private val newPerson = buildJsonObject {
        put("name", "")
        put("role", "contact")
        put("proactive", false)
        putJsonObject("accounts") {}
    }
    private val newGroup = buildJsonObject {
        put("name", "")
        putJsonObject("chats") {}
        put("chime", false)
    }
    private fun JsonObject.changed(vararg fields: Pair<String, JsonElement?>) = JsonObject(this + fields.mapNotNull { (key, value) -> value?.let { key to it } })
    private fun Map<String, String>.addresses(old: JsonElement?): JsonObject =
        JsonObject(((old as? JsonObject).orEmpty() + mapValues { JsonPrimitive(it.value.trim()) }).filterValues { it !is JsonPrimitive || it.content.isNotEmpty() })
}

/** 22 rather than 22.0, as the web writes it. */
internal fun plain(value: Number): Number = value.toDouble().let { if (it % 1.0 == 0.0) it.toLong() else it }
