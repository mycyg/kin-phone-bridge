package dev.kinbridge.widget

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.network.networkResult
import dev.kinbridge.ui.glass.computeRimAngleDeg
import dev.kinbridge.ui.parseAmbient
import dev.kinbridge.ui.payload
import dev.kinbridge.ui.withSection
import dev.kinbridge.ui.theme.weather35ToSlug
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
            prefs.manualWeatherSlug, System.currentTimeMillis(), ZoneId.systemDefault(),
            readPages = { dao.get("pagesPreview")?.jsonPayload }, revision = prefs.lastHotScreenRev)
    }

    internal suspend fun refreshFrom(
        readSection: suspend (String) -> String?, sceneId: String, followLocation: Boolean,
        followWeather: Boolean, manualWeatherSlug: String, nowMs: Long, zoneId: ZoneId,
        readPages: (suspend () -> String?)? = null, revision: Long = 0,
    ) = lock.withLock {
        val ambient = readSection("ambient")
        val place = (WidgetPrivacyFilter.clean(payload(ambient)) as kotlinx.serialization.json.JsonObject)
            .parseAmbient().takeIf { followLocation }
        val snapshot = buildWidgetSnapshot(readSection("presence"), ambient, readSection("calendar7d"),
            readSection("studioActive"), sceneId, nowMs, place?.lat, place?.lon, zoneId,
            pagesPreviewJson = readPages?.invoke()).copy(revision = revision)
        // Held weather changes the look of the window; the words keep to what it is like outside.
        val summary = if (followWeather) snapshot else snapshot.copy(weatherSlug = weather35ToSlug(manualWeatherSlug))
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

/** What a window shows, with everything that takes a moment to paint. */
internal class WidgetPicture(val snapshot: WidgetSnapshot, val look: WidgetLook, val rimAngleDeg: Float, val bead: Bitmap?)

/**
 * One of the three windows: quiet glass in the colours of the hour, as large as the launcher lets it be.
 *
 * @param hasBead her bead is in it, with the place outside.
 */
abstract class KinWidget(private val hasBead: Boolean = false) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    @Composable internal abstract fun Content(picture: WidgetPicture)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = painted(context, WidgetUpdater.read(context))
        provideContent {
            val latest by WidgetUpdater.latest.collectAsState()
            var picture by remember { mutableStateOf(first) }
            LaunchedEffect(latest) {
                val cached = latest ?: return@LaunchedEffect
                if (cached != picture.snapshot) picture = painted(context, cached)
                // Load only for an installed widget, after the cached view, outside chat synchronization.
                val live = withContext(Dispatchers.IO) { supplement(context, cached) }
                if (live != cached) picture = painted(context, live)
            }
            Window(picture)
        }
    }

    private suspend fun supplement(context: Context, cached: WidgetSnapshot): WidgetSnapshot {
        if (this !is SwarmNowWidget && this !is SeasonWindowWidget) return cached
        val app = KinBridgeApp.from(context).container
        if (!app.prefs.isConfigured() || !app.connectivityMonitor.state.value.isValidatedInternet) return cached
        val dao = app.database.snapshotDao()
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        return networkResult {
            if (this is SwarmNowWidget) {
                val hot = payload(dao.get("studioActive")?.jsonPayload)
                val work = payload(app.relayClient.getJson("work", mapOf("limit" to "40")))
                val state = dev.kinbridge.ui.KinUiState().withSection("studioActive", widgetWork(hot, work), now, zone = zone)
                cached.copy(task = projectStudioTask(state, now))
            } else {
                val hot = payload(dao.get("pagesPreview")?.jsonPayload)
                val pages = widgetPages(hot, payload(app.relayClient.getJson("creations")))
                val presence = WidgetPrivacyFilter.clean(payload(dao.get("presence")?.jsonPayload)) as kotlinx.serialization.json.JsonObject
                cached.copy(freshNote = projectFreshNote(presence, pages.toString(), now, zone))
            }
        }.onFailure { Log.w("KinWidgets", "桌面组件暂时使用缓存", it) }.getOrDefault(cached)
    }

    /** Glance composes on the main thread: the bead is painted before, on another. */
    internal suspend fun painted(context: Context, snapshot: WidgetSnapshot): WidgetPicture = withContext(Dispatchers.Default) {
        val look = WidgetLook(snapshot)
        val rim = computeRimAngleDeg(snapshot.solarX, snapshot.solarY)
        WidgetPicture(snapshot, look, rim, if (hasBead) WidgetBead.render(context, look, rim) else null)
    }

    @Composable
    internal fun Window(picture: WidgetPicture) {
        val size = LocalSize.current
        val glass = remember(picture, size) { WidgetBackdropRenderer.render(picture.look, picture.rimAngleDeg, size.width.value, size.height.value) }
        Box(GlanceModifier.fillMaxSize().background(ImageProvider(glass), ContentScale.FillBounds)) { Content(picture) }
    }
}
