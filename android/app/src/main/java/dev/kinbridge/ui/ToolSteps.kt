package dev.kinbridge.ui

import dev.kinbridge.network.ToolCallRecord
import kotlinx.collections.immutable.toImmutableList

internal fun String.stepStatus() = when (this) {
    "running" -> ToolStepStatus.RUNNING
    "error" -> ToolStepStatus.ERROR
    "done" -> ToolStepStatus.DONE
    else -> null
}

internal fun List<ToolStepUi>.overallStatus() = when {
    any { it.status == ToolStepStatus.RUNNING } -> ToolStepStatus.RUNNING
    any { it.status == ToolStepStatus.ERROR } -> ToolStepStatus.ERROR
    else -> ToolStepStatus.DONE
}

internal fun List<ToolCallRecord>.toToolSteps() = map { call ->
    val status = call.status?.stepStatus() ?: ToolStepStatus.DONE
    val raw = listOfNotNull(call.arguments?.takeIf { it.isNotEmpty() }?.toString(), call.detail,
        call.durationMs?.let { "耗时 $it 毫秒" }).joinToString("\n")
    ToolStepUi(
        call.id?.let { displayText(it, emptyMap()) }, displayText(call.name, emptyMap()),
        Words.toolStepSummary(call.name, call.arguments ?: emptyObject, call.summary, status, call.count),
        status, call.count, raw.takeIf { it.isNotBlank() }?.let { Verbatim(displayText(it, emptyMap())) },
    )
}.toImmutableList()
