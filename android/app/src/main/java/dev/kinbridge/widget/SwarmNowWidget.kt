package dev.kinbridge.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import dev.kinbridge.ui.TaskGroup
import dev.kinbridge.ui.word

class SwarmNowWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = SwarmNowWidget()
}

/** The one thing of the studio: what waits for a word and from whom, what is being done, or what just finished. A touch goes there. */
class SwarmNowWidget : KinWidget() {
    @Composable
    override fun Content(picture: WidgetPicture) {
        val look = picture.look
        val task = picture.snapshot.task
        if (task == null) return Box(GlanceModifier.fillMaxSize().opens("studio"), Alignment.Center) { Spoken("暂无进行中的任务", look.ink2, 1) }
        val footer = studioCountsFooter(task)
        val scale = androidx.glance.LocalContext.current.resources.configuration.fontScale.coerceAtLeast(1f)
        val statusHeight = maxOf(WidgetLayoutMetrics.STUDIO_STATUS_ROW_DP * scale, if (task.letter != null) 26f else 0f)
        val showStatus = innerHeight.value >= statusHeight + 6f + WidgetLayoutMetrics.STUDIO_HEADLINE_LINE_DP * scale
        // The letter and the actual 6/4/4 dp gaps take more space than plain text rows.
        val extra = statusHeight - WidgetLayoutMetrics.STUDIO_STATUS_ROW_DP * scale + 4f +
            (if (task.line != null) 2f else 0f) + (if (footer != null) 2f else 0f)
        val budget = planStudioLayout(
            innerHeightDp = innerHeight.value - extra,
            fontScale = scale,
            hasDetail = task.line != null,
            hasFooterCounts = footer != null,
        )
        Column(GlanceModifier.fillMaxSize().opens("studio", task.taskId).padding(horizontal = 16.dp, vertical = 12.dp), Alignment.CenterVertically) {
            if (showStatus) Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (task.letter != null) {
                    Letter(task.letter, look.ink)
                    Spacer(GlanceModifier.width(9.dp))
                }
                val state = when {
                    task.waits -> TaskGroup.NEEDS_YOU.word
                    task.completed -> TaskGroup.DONE.word
                    else -> TaskGroup.UNDER_WAY.word
                }
                if (task.waits) {
                    WaitingPoint(state)
                    Spacer(GlanceModifier.width(6.dp))
                }
                Small(state, if (task.waits) look.warm else look.ink2)
            }
            Spoken(task.text, look.ink, budget.headlineMaxLines, GlanceModifier.padding(top = if (showStatus) 6.dp else 0.dp))
            if (task.line != null && budget.detailMaxLines > 0) {
                Small(task.line, look.ink2, GlanceModifier.padding(top = 4.dp), budget.detailMaxLines)
            }
            if (footer != null && budget.showFooterCounts) {
                Small(footer, look.ink2, GlanceModifier.padding(top = 4.dp), 1)
            }
        }
    }
}

internal fun studioCountsFooter(task: WidgetTask): String? {
    val parts = buildList {
        if (task.activeTaskCount > 1) add("${task.activeTaskCount} 项任务进行中")
        if (task.activeSpecialistCount > 0) add("${task.activeSpecialistCount} 位帮手在忙")
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
