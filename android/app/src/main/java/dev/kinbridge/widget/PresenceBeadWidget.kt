package dev.kinbridge.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.times
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.TextAlign

class PresenceBeadWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = PresenceBeadWidget()
}

/** She herself: her bead with the place and the time in it, and one word for how she is. A touch speaks to her. */
class PresenceBeadWidget : KinWidget(hasBead = true) {
    @Composable
    override fun Content(picture: WidgetPicture) {
        val size = LocalSize.current
        val bead = ImageProvider(picture.bead ?: return)
        val snapshot = picture.snapshot
        val look = picture.look
        val isWide = size.width > size.height * 1.5f
        if (isWide) Row(GlanceModifier.fillMaxSize().opens("dialogue").padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            BeadWithTime(bead, (size.height - 16.dp).coerceAtMost(180.dp))
            Spacer(GlanceModifier.width(14.dp))
            Column {
                snapshot.feeling?.let { Spoken(it, look.ink, 2, size = 17f) }
                snapshot.place?.let { Small(it, look.ink2, GlanceModifier.padding(top = 3.dp)) }
            }
        } else Column(GlanceModifier.fillMaxSize().opens("dialogue").padding(8.dp), Alignment.CenterVertically, Alignment.CenterHorizontally) {
            val larger = largerWords
            val word = snapshot.feeling?.let { oneWord(it, (size.width.value - 20f) / larger) }
            BeadWithTime(bead, min(size.width - 16.dp, size.height - 16.dp - if (word == null) 0.dp else 24.dp * larger).coerceAtMost(220.dp))
            if (word != null) {
                Spacer(GlanceModifier.height(2.dp))
                Spoken(word, look.ink, 1, size = 14f, align = TextAlign.Center)
            }
        }
    }
}

/** As much of how she is as has [room] on one line: 安静、专注, else 安静, else nothing. Never half a word. */
internal fun oneWord(feeling: String, room: Float, size: Float = 14f): String? =
    listOf(feeling, feeling.substringBefore('、'), feeling.substringBefore('而')).firstOrNull { it.isNotBlank() && it.length * size <= room }
