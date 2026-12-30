package dev.kinbridge.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import dev.kinbridge.R

class SeasonWindowWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = SeasonWindowWidget()
}

/** A window to where she is: what she thinks, how it is outside, and two ways to say something. */
class SeasonWindowWidget : KinWidget() {
    @Composable
    override fun Content(picture: WidgetPicture) {
        val snapshot = picture.snapshot
        val look = picture.look
        val context = LocalContext.current
        val larger = largerWords
        val room = innerHeight
        val keys = if (room < 100.dp) 36.dp else 42.dp
        val line = 18.dp * larger
        val spoken = 21.dp * larger
        val words = snapshot.thought ?: snapshot.feeling
        val holdsPlace = snapshot.place != null && room > keys + line + spoken + 10.dp
        val left = room - keys - (if (holdsPlace) line else 0.dp) - 12.dp
        val lines = if (left < spoken * 2) 1 else 2
        // What comes next only stands here when the window was made larger; it is not what this window is for.
        val next = listOfNotNull(snapshot.nextWhen, snapshot.nextReminder).joinToString("  ").takeIf { snapshot.nextReminder != null && left > spoken * 2 + line + 10.dp }
        Column(GlanceModifier.fillMaxSize().opens("presence").padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (holdsPlace) Small(snapshot.place.orEmpty(), look.ink2)
            Column(GlanceModifier.defaultWeight().fillMaxWidth(), Alignment.CenterVertically) {
                if (words != null) Spoken(words, look.ink, lines)
                if (next != null) Small(next, look.ink2, GlanceModifier.padding(top = 5.dp))
            }
            Row(GlanceModifier.fillMaxWidth()) {
                Key(context.getString(R.string.widget_say), look.ink, keys, GlanceModifier.defaultWeight().opens("dialogue"))
                Spacer(GlanceModifier.width(8.dp))
                Key(context.getString(R.string.widget_voice), look.ink, keys, GlanceModifier.defaultWeight().opens("voice"))
            }
        }
    }
}
