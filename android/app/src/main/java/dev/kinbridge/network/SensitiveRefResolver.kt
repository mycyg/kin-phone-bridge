package dev.kinbridge.network

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

private const val PREFIX = "@kin-ref:"
val KIN_REF_REGEX = Regex("@kin-ref:[0-9a-fA-F]{32}")

/** Hand only complete tokens to the resolver, keeping a possible suffix until the next chunk. */
class StreamingRefBuffer {
    private var pending = ""
    val hasPending get() = pending.isNotEmpty()

    fun append(chunk: String): String {
        val text = pending + chunk
        val start = text.lastIndexOf('@')
        val tail = if (start < 0) "" else text.substring(start)
        pending = when {
            PREFIX.startsWith(tail) -> tail
            tail.startsWith(PREFIX) && tail.length < PREFIX.length + 32 &&
                tail.drop(PREFIX.length).all { it in "0123456789abcdefABCDEF" } -> tail
            else -> ""
        }
        return text.dropLast(pending.length)
    }

    fun flush(): String = pending.also { pending = "" }
}

/** Display only. Resolved values must never be copied to Room, preferences or an outbox. */
class SensitiveRefResolver(private val resolve: suspend (List<String>) -> Map<String, String>) {
    constructor(relay: KinRelayClient) : this({ refs ->
        val body = Json.encodeToString(mapOf("refs" to refs))
        val response = Json.parseToJsonElement(relay.postJson("sensitive-ref", body)).jsonObject
        response.getValue("resolved").jsonObject.mapValues { it.value.jsonPrimitive.content }
    })

    @Volatile private var cache = ConcurrentHashMap<String, String>()

    suspend fun resolveAll(refs: Collection<String>): Map<String, String> {
        val current = cache
        val keys = refs.filter { KIN_REF_REGEX.matches(it) }.distinct()
        val missing = keys.filterNot(current::containsKey)
        if (missing.isNotEmpty()) {
            val values = resolve(missing)
            if (current !== cache) return emptyMap()
            for (key in missing) values[key]?.let { current[key] = it }
        }
        return keys.mapNotNull { key -> current[key]?.let { key to it } }.toMap()
    }

    fun clear() {
        // A response from before the purge must not refill the active cache.
        val old = cache
        cache = ConcurrentHashMap()
        old.clear()
    }
}
