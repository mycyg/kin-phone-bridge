package dev.kinbridge.network

import dev.kinbridge.ui.str
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*

internal val longRoutes = setOf("impressions/refresh", "traits/consolidate", "memory/sleep/run", "wechat-archive/sync", "health/check")

// A retry without a caller-supplied ID must resume the accepted job, not submit it again.
internal fun Map<String, String>.pendingFor(route: String, person: String, requestId: String?) =
    entries.firstOrNull { (key, _) ->
        key.substringBefore('|') == route && key.substringAfterLast('|') == person &&
            (requestId == null || key == "$route|$requestId|$person")
    }

private fun validId(id: String): String {
    if (id.isBlank() || id.any { !it.isLetterOrDigit() && it !in "_-" }) throw IOException("操作编号无效")
    return id
}

internal fun acceptedOperation(status: Int, raw: String): String? {
    if (status != 202) return null
    val accepted = Json.parseToJsonElement(raw) as? JsonObject ?: throw IOException("还没收到回执")
    if (accepted["accepted"] != JsonPrimitive(true)) throw IOException("还没收到回执")
    return validId(accepted.str("operationId") ?: throw IOException("还没收到回执"))
}

internal suspend fun awaitOperation(id: String, read: suspend (String) -> JsonObject): JsonObject {
    validId(id)
    var wait = 500L
    while (true) {
        val row = read("operations/$id")
        if (row.str("operationId")?.let { it != id } == true) throw IOException("操作不匹配")
        when (row.str("state")) {
            "queued", "running" -> {
                delay(wait)
                wait = (wait * 2).coerceAtMost(4000)
            }
            "completed" -> return row["result"] as? JsonObject ?: row
            "partial" -> return JsonObject((row["result"] as? JsonObject ?: row) + ("state" to JsonPrimitive("partial")))
            "failed", "cancelled" -> throw RelayException.HttpError(400, row.toString())
            else -> throw IOException("还没核对到结果")
        }
    }
}
