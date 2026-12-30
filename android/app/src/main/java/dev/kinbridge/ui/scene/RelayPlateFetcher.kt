package dev.kinbridge.ui.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.data.local.ScenePlateCacheDao
import dev.kinbridge.data.local.ScenePlateCacheEntity
import dev.kinbridge.network.ConnectivityMonitor
import dev.kinbridge.network.KinRelayClient
import dev.kinbridge.network.RelayException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

internal fun platePath(id: String?, name: String) =
    if (id == null) "scene/shared/$name" else "scene/plate/$id/$name?tier=m"

class RelayPlateFetcher(
    context: Context,
    private val prefs: AppPrefs,
    private val dao: ScenePlateCacheDao,
    private val connectivity: ConnectivityMonitor,
    private val relay: KinRelayClient,
    private val fallback: PlateFetcher? = AssetPlateFetcher(context.assets),
) : PlateFetcher {
    private val root = File(context.cacheDir, "scenes")

    override suspend fun fetch(scene: SceneId, layer: PlateLayer, allowHardware: Boolean) =
        load(scene, layer.fileName) { fallback?.fetch(scene, layer, allowHardware) }

    override suspend fun fetchSharedSeeds(allowHardware: Boolean) =
        load(null, "seeds.webp") { fallback?.fetchSharedSeeds(allowHardware) }

    private suspend fun load(scene: SceneId?, name: String, asset: suspend () -> Bitmap?) =
        withContext(Dispatchers.IO) {
            disk.withLock {
                try {
                    cachedOrDownload(scene, name) ?: asset()
                } catch (e: IOException) {
                    Log.w("ScenePlates", "场景暂时不可用", e)
                    asset()
                } finally {
                    withContext(NonCancellable) { prune() }
                }
            }
        }

    private suspend fun cachedOrDownload(scene: SceneId?, name: String): Bitmap? {
        val id = scene?.slug ?: "shared"
        val key = if (scene == null) "shared/$name" else "mobile/$id/$name"
        val target = File(root, key)
        val part = File(root, "$key.part")
        val old = dao.get(key)
        var etag = old?.etag
        suspend fun record(complete: Boolean) {
            val file = if (complete) target else part
            val now = System.currentTimeMillis()
            file.setLastModified(now)
            dao.upsert(ScenePlateCacheEntity(key, id, name, "mobile", etag, key, file.length(),
                if (complete) file.length() else old?.totalBytes ?: 0L, complete, now))
        }
        if (target.exists()) {
            if (old == null || old.complete && old.totalBytes == target.length()) {
                BitmapFactory.decodeFile(target.path)?.let {
                    record(true)
                    return it
                }
            }
            target.delete()
            old?.let { dao.delete(it) }
        }
        val net = connectivity.state.value
        if (!net.isValidatedInternet || !prefs.isConfigured()) return null
        if (net.isMetered && (prefs.meterSaveMode || (scene != null && id != prefs.sceneId))) return null
        val path = platePath(scene?.slug, name)
        try {
            etag = relay.downloadResumable(path, part, target, etag) { etag = it }.etag
        } catch (e: RelayException.HttpError) {
            if (e.code != 416 || !part.delete()) throw e
            etag = relay.downloadResumable(path, part, target) { etag = it }.etag
        } catch (e: IllegalArgumentException) {
            throw IOException("请检查中继地址和证书指纹", e)
        } finally {
            if (part.exists()) withContext(NonCancellable) { record(false) }
        }
        val image = BitmapFactory.decodeFile(target.path)
        if (image == null) {
            target.delete()
            dao.get(key)?.let { dao.delete(it) }
        } else record(true)
        return image
    }

    // Serialize with downloads. Evict whole cold scenes before individual layers of an oversized scene.
    private suspend fun prune() {
        val files = root.walkTopDown().filter { it.isFile }.toList()
        var size = files.sumOf { it.length() }
        if (size <= CAP) return
        val groups = files.groupBy { it.parentFile }.values.sortedBy { group -> group.maxOf { it.lastModified() } }
        for (group in groups) {
            for (file in group.sortedBy { it.lastModified() }) {
                if (size <= CAP && group === groups.last()) return
                val bytes = file.length()
                if (!file.delete()) continue
                size -= bytes
                val key = file.relativeTo(root).path.removeSuffix(".part")
                dao.get(key)?.let { dao.delete(it) }
            }
            if (size <= CAP) return
        }
    }

    private companion object {
        const val CAP = 25L * 1024 * 1024
        val disk = Mutex()
    }
}
