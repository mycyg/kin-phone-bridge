package dev.kinbridge.widget

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.layout.*
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.ui.*
import dev.kinbridge.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

object WidgetUpdater {
    private val lock = Mutex()
    internal val latest = MutableStateFlow<WidgetSnapshot?>(null)

    // Rebuild on process start. No widget payload, coordinates or private chat goes to preferences.
    internal suspend fun read(context: Context) = withContext(Dispatchers.IO) {
        val container = KinBridgeApp.from(context).container
        val prefs = container.prefs
        val dao = container.database.snapshotDao()
        refreshFrom({ dao.get(it)?.jsonPayload }, prefs.sceneId, prefs.followLocation, prefs.followWeather,
            prefs.manualWeatherSlug, System.currentTimeMillis(), ZoneId.systemDefault())
    }

    internal suspend fun refreshFrom(
        readSection: suspend (String) -> String?, sceneId: String, followLocation: Boolean,
        followWeather: Boolean, manualWeatherSlug: String, nowMs: Long, zoneId: ZoneId,
    ) = lock.withLock {
        val ambient = readSection("ambient")
        val place = (WidgetPrivacyFilter.clean(payload(ambient)) as kotlinx.serialization.json.JsonObject)
            .parseAmbient().takeIf { followLocation }
        val snapshot = buildWidgetSnapshot(readSection("presence"), ambient, readSection("calendar7d"),
            readSection("studioActive"), sceneId, nowMs, place?.lat, place?.lon, zoneId)
        val summary = if (followWeather) snapshot else weather35ToSlug(manualWeatherSlug).let {
            snapshot.copy(weatherSlug = it, weather35 = slugToWeather35(it))
        }
        latest.value = summary
        summary
    }

    suspend fun updateAll(context: Context) {
        read(context)
        for (widget in listOf(PresenceBeadWidget(), SeasonWindowWidget(), SwarmNowWidget())) {
            try {
                widget.updateAll(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("KinWidgets", "桌面组件暂时无法刷新", e)
            }
        }
    }
}

abstract class KinWidget(private val compact: Boolean = false) : GlanceAppWidget() {
    @Composable abstract fun Content(snapshot: WidgetSnapshot)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = WidgetUpdater.read(context)
        suspend fun render(snapshot: WidgetSnapshot) = withContext(Dispatchers.IO) {
            WidgetBackdropRenderer.render(context, snapshot, compact)
        }
        val initialBitmap = render(initial)
        provideContent {
            val latest by WidgetUpdater.latest.collectAsState()
            val snapshot = latest ?: initial
            val bitmap by produceState(initialBitmap, snapshot.sceneSlug, snapshot.hourBucket, snapshot.weatherSlug) {
                value = if (snapshot === initial) initialBitmap else render(snapshot)
            }
            Box(GlanceModifier.fillMaxSize().background(ImageProvider(bitmap), ContentScale.FillBounds)) {
                Content(snapshot)
            }
        }
    }
}

@Composable internal fun GlanceModifier.open(target: String, taskId: String? = null): GlanceModifier =
    clickable(actionStartActivity(openKinIntent(LocalContext.current, target, taskId)))

@Composable internal fun Line(value: String, size: Int = 12, bold: Boolean = false,
                               modifier: GlanceModifier = GlanceModifier, lines: Int = 1) {
    Text(value, modifier, style = TextStyle(color = ColorProvider(Color(0xFFF8F5EF)), fontSize = size.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal), maxLines = lines)
}
