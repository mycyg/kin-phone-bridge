package dev.kinbridge.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.layout.*

class SwarmNowWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = SwarmNowWidget()
}

class SwarmNowWidget : KinWidget() {
    @Composable override fun Content(snapshot: WidgetSnapshot) = with(snapshot) {
        Column(GlanceModifier.fillMaxSize().open("studio").padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(GlanceModifier.fillMaxWidth()) {
                Line("蜂群 · $activeTasks 项任务 · $workerCount 位专家", 12, true, GlanceModifier.defaultWeight())
                Line("● $pendingAsks 待确认", 11)
            }
            Line(approvalSummary, 14, true, GlanceModifier.fillMaxWidth().open("studio", taskId).padding(vertical = 6.dp), 2)
            Line("提醒 · $nextReminder", 11)
        }
    }
}
