package dev.kinbridge.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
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

/** A window to where she is: what she thinks, how it is outside, fresh letters/creations, and two ways to say something. */
class SeasonWindowWidget : KinWidget() {
    @Composable
    override fun Content(picture: WidgetPicture) {
        val snapshot = picture.snapshot
        val look = picture.look
        val context = LocalContext.current
        val words = snapshot.thought ?: snapshot.feeling
        val next = listOfNotNull(snapshot.nextWhen, snapshot.nextReminder).joinToString("  ").takeIf { snapshot.nextReminder != null }
        val budget = planWindowLayout(
            innerHeightDp = innerHeight.value,
            fontScale = largerWords,
            hasPlace = snapshot.place != null,
            hasNextReminder = next != null,
            hasFreshHighlight = snapshot.freshNote != null,
        )
        val keys = budget.buttonHeightDp.dp
        Column(GlanceModifier.fillMaxSize().opens("presence").padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (budget.showPlace && snapshot.place != null) Small(snapshot.place, look.ink2)
            Column(GlanceModifier.defaultWeight().fillMaxWidth(), Alignment.CenterVertically) {
                if (words != null) Spoken(words, look.ink, budget.spokenMaxLines)
                if (budget.showFreshHighlight && snapshot.freshNote != null) {
                    Small(snapshot.freshNote, look.warm, GlanceModifier.padding(top = 5.dp))
                }
                if (budget.showNextReminder && next != null) {
                    Small(next, look.ink2, GlanceModifier.padding(top = 4.dp))
                }
            }
            Row(GlanceModifier.fillMaxWidth()) {
                Key(context.getString(R.string.widget_say), look.ink, keys, GlanceModifier.defaultWeight().opens("dialogue"))
                Spacer(GlanceModifier.width(8.dp))
                Key(context.getString(R.string.widget_voice), look.ink, keys, GlanceModifier.defaultWeight().opens("voice"))
            }
        }
    }
}
