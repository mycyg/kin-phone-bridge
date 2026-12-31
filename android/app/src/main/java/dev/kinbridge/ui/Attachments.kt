package dev.kinbridge.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import dev.kinbridge.network.KinRelayClient
import dev.kinbridge.network.networkResult
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.MenuItem
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal const val uploadLimit = 4 * 1024 * 1024

internal data class Receipt(val id: String, val type: String, val name: String, val session: String) {
    fun wire() = buildJsonObject { put("type", type); put("receiptId", id) }
}

internal class Attachments(
    private val scope: CoroutineScope, private val resolver: ContentResolver, private val cache: File,
    private val relay: KinRelayClient, private val session: suspend () -> String?,
) {
    var ready by mutableStateOf(emptyList<Receipt>())
        private set
    var progress by mutableIntStateOf(0)
        private set
    var uploading by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null
    private var source: Uri? = null
    private var capture: File? = null
    private fun releaseSource() {
        capture?.delete()
        capture = null
        source = null
    }
    val blocked get() = uploading || problem != null

    fun cancel() {
        job?.cancel()
        progress = 0
        uploading = false
        problem = null
        releaseSource()
    }
    fun clear() { cancel(); ready = emptyList() }
    fun retry() { source?.let(::upload) }
    fun remove(file: Receipt) { ready = ready - file }

    fun pick(uri: Uri, photo: File? = null) {
        cancel()
        source = uri
        capture = photo
        upload(uri)
    }

    private fun upload(uri: Uri) {
        problem = null
        progress = 0
        uploading = true
        job = scope.launch {
            networkResult {
                val sid = session() ?: throw IOException("没有会话")
                withContext(Dispatchers.IO) {
                    val tmp = File.createTempFile("kin-upload", ".part", cache)
                    try {
                        var name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }?.substringAfterLast('/') ?: "附件"
                        var mime = resolver.getType(uri) ?: "application/octet-stream"
                        resolver.openInputStream(uri)?.use { input ->
                            tmp.outputStream().use { out ->
                                val chunk = ByteArray(65536)
                                while (tmp.length() <= uploadLimit) {
                                    ensureActive()
                                    val count = input.read(chunk)
                                    if (count < 0) break
                                    out.write(chunk, 0, count)
                                }
                            }
                        } ?: throw IOException("读不到文件")
                        if (tmp.length() > uploadLimit && mime.startsWith("image/")) {
                            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                                val scale = (2048.0 / maxOf(info.size.width, info.size.height)).coerceAtMost(1.0)
                                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                            }
                            try {
                                for (quality in listOf(88, 72, 55)) {
                                    ensureActive()
                                    tmp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)) }
                                    if (tmp.length() <= uploadLimit) break
                                }
                            } finally { bitmap.recycle() }
                            mime = "image/jpeg"
                            name = name.substringBeforeLast('.') + ".jpg"
                        }
                        if (tmp.length() > uploadLimit) throw TooLarge()
                        val sending = coroutineContext[Job]
                        val response = payload(relay.uploadAttachment(tmp, name, mime, sid, UUID.randomUUID().toString()) {
                            if (sending?.isActive == true) progress = it
                        })
                        if (response.str("sessionId") != sid) throw IOException("会话已切换")
                        Receipt(response.str("receiptId") ?: throw IOException("没有回执"),
                            if (response["image"] is JsonObject || mime.startsWith("image/") && response["file"] !is JsonObject) "image" else "file", name, sid)
                    } finally { tmp.delete() }
                }
            }.onSuccess { ready = ready + it; releaseSource() }
                .onFailure { problem = if (it is TooLarge) "文件超过了 4 MB" else "没传过去" }
            uploading = false
        }
    }
    private class TooLarge : IOException()
}

@Composable
internal fun attachmentMenu(files: Attachments): List<MenuItem> {
    val context = androidx.compose.ui.platform.LocalContext.current
    var pending by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    fun notice(message: String) = android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
    fun uri(file: File) = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        pending?.let { path ->
            val file = File(path)
            try {
                if (taken && file.length() > 0) files.pick(uri(file), file) else file.delete()
            } catch (e: RuntimeException) {
                file.delete()
                android.util.Log.w("KinCamera", "没读到照片", e)
                notice("没读到这张照片，请重新拍摄")
            }
        }
        pending = null
    }
    fun takePhoto() {
        try {
            val folder = File(context.cacheDir, "camera").apply { mkdirs() }
            val file = File.createTempFile("kin-", ".jpg", folder)
            pending = file.path
            camera.launch(uri(file))
        } catch (e: Exception) {
            pending?.let { File(it).delete() }
            pending = null
            android.util.Log.w("KinCamera", "相机没打开", e)
            notice("相机没打开，试试从相册选一张")
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) takePhoto() else notice("拍照需要允许 Kin 使用相机")
    }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { uri -> files.pick(uri) } }
    val doc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> files.pick(uri) } }
    return listOf(
        MenuItem("拍一张") {
            val cameraPermission = android.Manifest.permission.CAMERA
            if (context.checkSelfPermission(cameraPermission) == android.content.pm.PackageManager.PERMISSION_GRANTED) takePhoto()
            else permission.launch(cameraPermission)
        },
        MenuItem("选照片") { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        MenuItem("选文件") { doc.launch(arrayOf("*/*")) },
    )
}

@Composable
internal fun AttachmentStrip(files: Attachments) {
    if (files.ready.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())) {
        files.ready.forEach { item -> LivingGlassButton(item.name.take(18) + "  ×", { files.remove(item) }) }
    }
    if (files.blocked) Row(Modifier.horizontalScroll(rememberScrollState())) {
        LivingGlassButton(if (files.uploading) "正在上传 ${files.progress}% · 取消" else "取消", files::cancel)
        files.problem?.let { LivingGlassButton("$it，再试一次", files::retry) }
    }
}
