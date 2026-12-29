package dev.kinbridge.widget

import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.*
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.layout.*
import dev.kinbridge.R
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.sceneFromSlug

class PresenceBeadWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = PresenceBeadWidget()
}

class PresenceBeadWidget : KinWidget(compact = true) {
    @Composable override fun Content(snapshot: WidgetSnapshot) = with(snapshot) {
        val bead = when (sceneFromSlug(sceneSlug).season) {
            Season.SPRING -> R.drawable.ic_launcher_fg_spring
            Season.SUMMER -> R.drawable.ic_launcher_fg_summer
            Season.AUTUMN -> R.drawable.ic_launcher_fg_autumn
            Season.WINTER -> R.drawable.ic_launcher_fg_winter
        }
        Column(GlanceModifier.fillMaxSize().open("presence").padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(ImageProvider(bead), "和 Kin 说一句", GlanceModifier.size(32.dp).open("dialogue"))
                AndroidRemoteViews(RemoteViews(LocalContext.current.packageName, R.layout.widget_clock))
                if (hasWarning || pendingAsks > 0) Line(" ●", 10)
            }
            Line("Kin · $feeling", 13, true, GlanceModifier.fillMaxWidth().open("dialogue"))
            Line("$temperature $weather35  $celestialLabel", 10)
            Line(nextThink, 10)
        }
    }
}
