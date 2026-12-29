package dev.kinbridge.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.layout.*

class SeasonWindowWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = SeasonWindowWidget()
}

class SeasonWindowWidget : KinWidget() {
    @Composable override fun Content(snapshot: WidgetSnapshot) = with(snapshot) {
        Column(GlanceModifier.fillMaxSize().open("presence").padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Line("$city  $weather35 $temperature    ↑$sunrise  ↓$sunset  $moonPhase", 11)
            Line(latestThought, 14, true)
            Line("提醒 · $nextReminder", 11)
            Row(GlanceModifier.fillMaxWidth()) {
                Line("说一句", 13, true, GlanceModifier.defaultWeight().open("dialogue").padding(vertical = 7.dp))
                Line("语音", 13, true, GlanceModifier.defaultWeight().open("voice").padding(vertical = 7.dp))
            }
        }
    }
}
