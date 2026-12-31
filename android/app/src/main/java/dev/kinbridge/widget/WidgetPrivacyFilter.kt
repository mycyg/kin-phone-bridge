package dev.kinbridge.widget

import dev.kinbridge.network.KIN_REF_REGEX
import dev.kinbridge.network.isShutter
import dev.kinbridge.ui.*
import kotlinx.serialization.json.*

object WidgetPrivacyFilter {
    fun containsSensitiveRef(text: String?): Boolean =
        text != null && (KIN_REF_REGEX.containsMatchIn(text) || text.contains("@kin-ref:", ignoreCase = true))

    fun redactText(text: String?, tainted: Boolean, fallback: String): String =
        if (tainted || text.isNullOrBlank() || containsSensitiveRef(text)) fallback else text.trim()

    fun redactStudioTitle(title: String?, tainted: Boolean) =
        if (tainted) "工作室有一项私密任务等待审批" else redactText(title, false, "有一项任务等待审批")

    // Drop private branches before flattening labels, so a parent flag also protects every child.
    internal fun clean(node: JsonElement): JsonElement = when (node) {
        is JsonArray -> JsonArray(node.map(::clean))
        is JsonObject -> when {
            node.isShutter() || node.str("purpose") in setOf("period", "cycle") ||
                node.str("kind") in setOf("period", "cycle") || node.field("cycleId", "cycle", "cycleState") != null -> emptyObject
            node.isTainted() || node.flag("sensitive") -> buildJsonObject {
                put("tainted", true)
                for (key in listOf("status", "state", "generation", "needsApproval", "needs_approval", "pendingApprovalCount", "pending_approval_count", "ended", "endedAt", "finishedAt", "archivedAt", "archived")) {
                    (node[key] as? JsonPrimitive)?.let { put(key, it) }
                }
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
