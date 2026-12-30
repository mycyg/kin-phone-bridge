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
import kotlinx.coroutines.flow.first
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
    private val scope: CoroutineScope,
    private val own: PlateFetcher? = AssetPlateFetcher(context.assets),
) : PlateFetcher {
    private val root = File(context.cacheDir, "scenes")

    override suspend fun fetch(scene: SceneId, layer: PlateLayer, allowHardware: Boolean) =
        local(scene, layer.fileName) { own?.fetch(scene, layer, allowHardware) }

    override suspend fun fetchSharedSeeds(allowHardware: Boolean) =
        local(null, "seeds.webp") { own?.fetchSharedSeeds(allowHardware) }

    private suspend fun local(scene: SceneId?, name: String, bundled: suspend () -> Bitmap?): Bitmap? =
        withContext(Dispatchers.IO) {
            val id = scene?.slug ?: "shared"
            val key = if (scene == null) "shared/$name" else "mobile/$id/$name"
            val target = File(root, key)
            val cached = if (target.isFile) BitmapFactory.decodeFile(target.path) else null
            val image = cached ?: bundled()
            suspend fun refresh() {
                val net = connectivity.state.value
                if (!net.isValidatedInternet || !prefs.isConfigured()) return
                if (net.isMetered && (prefs.meterSaveMode || scene != null && id != prefs.sceneId)) return
                disk.withLock {
                    val part = File(root, "$key.part")
                    try {
                        val old = dao.get(key)
                        val tag = old?.etag?.takeIf { cached != null && old.complete && old.totalBytes == target.length() }
                        // A partial response may refer to another version. Never append it to the live image.
                        if (part.exists() && !part.delete()) throw IOException("场景缓存暂时无法更新")
                        val result = relay.downloadResumable(platePath(scene?.slug, name), part, target, tag, validate = { file ->
                            BitmapFactory.decodeFile(file.path)?.let { it.recycle(); true } ?: false
                        })
                        val now = System.currentTimeMillis()
                        target.setLastModified(now)
                        dao.upsert(ScenePlateCacheEntity(key, id, name, "mobile", result.etag, key,
                            result.bytesDownloaded, result.bytesDownloaded, true, now))
                        prune()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("ScenePlates", "场景更新失败，继续使用本地画面", e)
                    }
                }
            }
            if (image == null) {
                refresh()
                if (target.isFile) BitmapFactory.decodeFile(target.path) else null
            } else {
                scope.launch(Dispatchers.IO) {
                    connectivity.state.first { it.isValidatedInternet }
                    refresh()
                }
                image
            }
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
