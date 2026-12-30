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

/** The one thing of the studio: what waits for a word and from whom, or what is being done. A touch goes there. */
class SwarmNowWidget : KinWidget() {
    @Composable
    override fun Content(picture: WidgetPicture) {
        val look = picture.look
        val task = picture.snapshot.task
        if (task == null) return Box(GlanceModifier.fillMaxSize().opens("studio"), Alignment.Center) { Spoken("工作室里很安静", look.ink2, 1) }
        // What is asked comes first, up to three lines of it; what it is about has the rest.
        val larger = largerWords
        val left = innerHeight.value - Head - Gaps
        val about = if (left >= (2 * SpokenLine + 2 * SmallLine) * larger) 2 else 1
        val lines = ((left - about * SmallLine * larger) / (SpokenLine * larger)).toInt().coerceIn(1, 3)
        Column(GlanceModifier.fillMaxSize().opens("studio", task.taskId).padding(horizontal = 16.dp, vertical = 12.dp), Alignment.CenterVertically) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (task.letter != null) {
                    Letter(task.letter, look.ink)
                    Spacer(GlanceModifier.width(9.dp))
                }
                val state = if (task.waits) TaskGroup.NEEDS_YOU.word else TaskGroup.UNDER_WAY.word
                if (task.waits) {
                    WaitingPoint(state)
                    Spacer(GlanceModifier.width(6.dp))
                }
                Small(state, if (task.waits) look.warm else look.ink2)
            }
            Spoken(task.text, look.ink, lines, GlanceModifier.padding(top = 6.dp))
            if (task.line != null) Small(task.line, look.ink2, GlanceModifier.padding(top = 4.dp), about)
        }
    }
}

/** Heights in dp, at the usual size of the letters. */
private const val Head = 26f
private const val Gaps = 10f
private const val SpokenLine = 21f
private const val SmallLine = 17f
