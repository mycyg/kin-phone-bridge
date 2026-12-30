package dev.kinbridge.ui.actions

import kotlinx.serialization.json.*

/** One request as it leaves the phone. Without a body it only reads. */
data class Ask(
    val route: String, val query: Map<String, String> = emptyMap(), val body: JsonObject? = null,
    /** Not for the host: only the phone needs it to know what the answer is about. */
    val aside: Map<String, String> = emptyMap(),
) {
    /** What was asked for, for whoever has to make sense of the answer. */
    val told: Map<String, String> get() = aside + query + body.orEmpty().mapNotNull { (key, value) ->
        (value as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let { key to it.content }
    }
}

internal fun reads(route: String, vararg query: Pair<String, String?>) =
    Ask(route, query.mapNotNull { (key, value) -> value?.let { key to it } }.toMap())
internal fun sends(route: String, body: JsonObjectBuilder.() -> Unit = {}) = Ask(route, body = buildJsonObject(body))

/** Leaves out what has nothing to say, as the web does: to the host a null is an answer of its own. */
internal fun JsonObjectBuilder.known(key: String, value: String?) { if (value != null) put(key, value) }
internal fun JsonObjectBuilder.known(key: String, value: Number?) { if (value != null) put(key, value) }
internal fun JsonObjectBuilder.known(key: String, value: Boolean?) { if (value != null) put(key, value) }
internal fun JsonObjectBuilder.words(key: String, values: Iterable<String>) = put(key, JsonArray(values.map(::JsonPrimitive)))
