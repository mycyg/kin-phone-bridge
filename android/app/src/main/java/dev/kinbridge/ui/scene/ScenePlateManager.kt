package dev.kinbridge.ui.scene

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ScenePlates internal constructor(
    val id: SceneId,
    private val layers: Array<Bitmap?>,
    val seeds: Bitmap?,
) {
    operator fun get(layer: PlateLayer): Bitmap? = layers[layer.ordinal]

    val isRecycled: Boolean
        get() = layers.any { it?.isRecycled == true }

    internal fun recycle() {
        for (bitmap in layers) bitmap?.recycle()
        seeds?.recycle()
    }
}

/** Where the pictures come from: assets, a cache on disk, a download. */
fun interface PlateFetcher {
    /**
     * Decodes one layer, away from the main thread. Returns a bitmap nobody else holds, since it will
     * be recycled, or null when there is none.
     *
     * @param allowHardware false when the pixels have to be read back: then not Bitmap.Config.HARDWARE.
     */
    suspend fun fetch(scene: SceneId, layer: PlateLayer, allowHardware: Boolean): Bitmap?
    suspend fun fetchSharedSeeds(allowHardware: Boolean): Bitmap? = null
}

/** The unpacked assets/scenes tree. GL uploads and software Canvas both need readable pixels. */
class AssetPlateFetcher(private val assets: AssetManager, private val root: String = "scenes") : PlateFetcher {
    override suspend fun fetch(scene: SceneId, layer: PlateLayer, allowHardware: Boolean) =
        decode("$root/mobile/${scene.slug}/${layer.fileName}")

    override suspend fun fetchSharedSeeds(allowHardware: Boolean) = decode("$root/shared/seeds.webp")

    private fun decode(path: String): Bitmap? = try {
        assets.open(path).use { BitmapFactory.decodeStream(it) }
    } catch (_: FileNotFoundException) {
        null
    }
}

/**
 * Holds the two scenes used last, and no more. A scene pushed out by a third may still be fading from
 * the screen, so its bitmaps are only recycled a little after the crossfade has settled.
 *
 * @param scope outlives any one page; pending recycling runs in it.
 */
class ScenePlateManager(
    private val fetcher: PlateFetcher,
    private val scope: CoroutineScope,
    private val allowHardware: Boolean = false,
    private val recycleDelayMs: Long = 1_200L,
) {
    /** Compared by identity: a scene that comes back and leaves again is a new entry. */
    private class Retired(val plates: ScenePlates)

    private val loading = Mutex()

    // Everything below is guarded by this lock.
    private val lock = Any()
    private val held = LinkedHashMap<SceneId, ScenePlates>(4, 0.75f, true)
    private val retired = ArrayList<Retired>()
    private var onScreen: Set<SceneId> = emptySet()
    private var generation = 0

    /** The scene's plates, from memory or from the fetcher. Null when any required layer is missing. */
    suspend fun load(id: SceneId): ScenePlates? {
        recall(id)?.let { return it }
        return loading.withLock {
            // Someone else may have fetched it while this call was waiting.
            recall(id) ?: withContext(Dispatchers.IO) { fetchAndKeep(id) }
        }
    }

    /** Two scenes are about to share the screen. Neither may be recycled until this has settled. */
    fun beginCrossfade(from: SceneId?, to: SceneId) {
        synchronized(lock) { onScreen = setOfNotNull(from, to) }
    }

    /** Only [current] is on screen now. What was pushed out is recycled 1.2 seconds from here. */
    fun onCrossfadeSettled(current: SceneId?) {
        val due = synchronized(lock) {
            onScreen = setOfNotNull(current)
            ArrayList(retired)
        }
        if (due.isEmpty()) return
        scope.launch {
            delay(recycleDelayMs)
            synchronized(lock) {
                for (entry in due) {
                    if (entry.plates.id !in onScreen && retired.remove(entry)) entry.plates.recycle()
                }
            }
        }
    }

    /** Lets go of everything at once. Call it only when nothing that draws the scene is left on screen. */
    fun clear() {
        synchronized(lock) {
            generation++
            onScreen = emptySet()
            for (plates in held.values) plates.recycle()
            held.clear()
            for (entry in retired) entry.plates.recycle()
            retired.clear()
        }
    }

    /** From memory only. A scene waiting to be recycled is taken back rather than fetched again. */
    private fun recall(id: SceneId): ScenePlates? = synchronized(lock) {
        held[id] ?: retired.firstOrNull { it.plates.id == id }?.let { entry ->
            retired.remove(entry)
            keep(entry.plates)
            entry.plates
        }
    }

    private suspend fun fetchAndKeep(id: SceneId): ScenePlates? {
        val startedIn = synchronized(lock) { generation }
        val layers = arrayOfNulls<Bitmap>(PlateLayer.entries.size)
        var seeds: Bitmap? = null
        var isComplete = false
        try {
            // One after another: decoding five large pictures at once would need five buffers at once.
            for (layer in PlateLayer.entries) {
                if (!layer.required && id != SceneId.WINTER_1) continue
                val image = fetcher.fetch(id, layer, allowHardware)
                if (image == null && layer.required) return null
                layers[layer.ordinal] = image
            }
            if (id == SceneId.SPRING_1 || id == SceneId.SPRING_2) {
                seeds = fetcher.fetchSharedSeeds(allowHardware)
            }
            isComplete = true
        } finally {
            if (!isComplete) for (bitmap in layers) bitmap?.recycle()
        }
        val plates = ScenePlates(id, layers, seeds)
        return synchronized(lock) {
            if (generation == startedIn) {
                keep(plates)
                plates
            } else {
                // Cleared while this was loading: nobody is waiting for it any more.
                plates.recycle()
                null
            }
        }
    }

    /** Call with the lock held. */
    private fun keep(plates: ScenePlates) {
        held[plates.id] = plates
        while (held.size > CAPACITY) {
            val leaving = held.keys.first()
            held.remove(leaving)?.let { retired.add(Retired(it)) }
        }
    }

    private companion object {
        const val CAPACITY = 2
    }
}

/**
 * The part of a [plateW] x [plateH] picture that a [viewW] x [viewH] screen shows: the picture covers
 * the screen, and in portrait it is slid sideways by [aimX] as far as its edge allows. The same
 * arithmetic as `plateCoord` in ScenePlateAgsl.
 */
internal fun aimCrop(plateW: Int, plateH: Int, viewW: Int, viewH: Int, aimX: Float): Rect {
    val cover = max(viewW.toFloat() / plateW, viewH.toFloat() / plateH)
    val seenX = .994f * min(1f, viewW / (plateW * cover))
    val seenY = .994f * min(1f, viewH / (plateH * cover))
    val room = 0.5f * (1f - seenX)
    val middle = 0.5f + (.994f * PlateMath.aim(aimX, viewW.toFloat() / viewH)).coerceIn(-room, room)
    val left = ((middle - seenX / 2f) * plateW).roundToInt().coerceIn(0, plateW - 1)
    val right = ((middle + seenX / 2f) * plateW).roundToInt().coerceIn(left + 1, plateW)
    val top = ((0.5f - seenY / 2f) * plateH).roundToInt().coerceIn(0, plateH - 1)
    val bottom = ((0.5f + seenY / 2f) * plateH).roundToInt().coerceIn(top + 1, plateH)
    return Rect(left, top, right, bottom)
}
