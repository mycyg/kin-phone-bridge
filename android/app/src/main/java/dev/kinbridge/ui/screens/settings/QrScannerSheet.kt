package dev.kinbridge.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.payload
import dev.kinbridge.ui.screens.Sheet
import dev.kinbridge.ui.str
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun extractPairingPayload(raw: String): String? {
    val text = raw.trim()
    // The relay issues 24 random bytes encoded as unpadded URL-safe base64.
    if (!text.startsWith("{")) return text.takeIf { it.matches(Regex("[A-Za-z0-9_-]{32}")) }
    val config = payload(text)
    val url = config.str("url", "baseUrl")
    if (url != null && url.toHttpUrlOrNull()?.isHttps != true) return null
    val code = config.str("code", "pairingCode")
    val token = config.str("token", "phoneToken")
    return text.takeIf { !code.isNullOrBlank() || (token?.length ?: 0) >= dev.kinbridge.data.AppPrefs.MIN_PHONE_TOKEN_LENGTH }
}

internal fun decodeQrFromLuminance(source: LuminanceSource): String? = try {
    MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)),
        mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))).text
} catch (_: ReaderException) {
    null
}

// ZXing finds the QR orientation from its three finder patterns. Keep the sensor's Y plane unrotated.
internal fun decodeQrPlane(source: java.nio.ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int): String? {
    if (width <= 0 || height <= 0 || pixelStride <= 0 || rowStride <= 0) return null
    val rowBytes = (width - 1L) * pixelStride + 1
    if (rowBytes > rowStride || (height - 1L) * rowStride + rowBytes > source.remaining()) return null
    val buffer = source.duplicate()
    val pixels = ByteArray(width * height)
    for (row in 0 until height) {
        val offset = source.position() + row * rowStride
        if (pixelStride == 1) {
            buffer.position(offset)
            buffer.get(pixels, row * width, width)
        } else {
            for (x in 0 until width) pixels[row * width + x] = buffer.get(offset + x * pixelStride)
        }
    }
    return decodeQrFromLuminance(PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false))
}

private fun ImageProxy.readQr() = planes.firstOrNull()?.let {
    decodeQrPlane(it.buffer, width, height, it.rowStride, it.pixelStride)
}

@Composable
internal fun QrScannerSheet(close: () -> Unit, paired: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var message by remember { mutableStateOf("对准电脑上的配对二维码") }
    var finished by remember { mutableStateOf(false) }
    val accept by rememberUpdatedState<(String?) -> Unit> { raw ->
        if (!finished) {
            val config = raw?.let(::extractPairingPayload)
            if (config == null) message = if (raw == null) "没读到二维码，换一张清楚的试试" else "请选 Kin 的配对二维码"
            else {
                finished = true
                paired(config)
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (!it) message = "没有相机权限，可以从相册选图，或回去粘贴配对码"
    }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            accept(withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) + 2047) / 2048)
                    }
                    try {
                        val pixels = IntArray(bitmap.width * bitmap.height)
                        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                        decodeQrFromLuminance(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))
                    } finally { bitmap.recycle() }
                }.getOrNull()
            })
        }
    }
    Sheet("扫一扫配对", { finished = true; close() }) {
        if (granted) {
            val preview = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
            AndroidView({ preview }, Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(18.dp)))
            DisposableEffect(owner, preview) {
                val worker = Executors.newSingleThreadExecutor()
                val main = ContextCompat.getMainExecutor(context)
                var active = true
                var last = 0L
                var controller: LifecycleCameraController? = null
                fun unavailable() { if (active) message = "相机没打开，可以从相册选二维码" }
                try {
                    val camera = LifecycleCameraController(context)
                    controller = camera
                    camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                    camera.setImageAnalysisAnalyzer(worker) { image ->
                        try {
                            val now = SystemClock.elapsedRealtime()
                            if (now - last >= 220) {
                                last = now
                                image.readQr()?.let { main.execute { if (active) accept(it) } }
                            }
                        } catch (e: RuntimeException) {
                            android.util.Log.w("KinCamera", "扫码画面不可用", e)
                            main.execute { unavailable() }
                        } finally { image.close() }
                    }
                    preview.controller = camera
                    camera.bindToLifecycle(owner)
                    val ready = camera.initializationFuture
                    ready.addListener({ runCatching { ready.get() }.onFailure { unavailable() } }, main)
                } catch (_: Exception) { unavailable() }
                onDispose {
                    active = false
                    try {
                        controller?.clearImageAnalysisAnalyzer()
                        preview.controller = null
                        controller?.unbind()
                    } catch (e: RuntimeException) {
                        android.util.Log.w("KinCamera", "相机关闭异常", e)
                    } finally { worker.shutdown() }
                }
            }
        }
        Note(message)
        LivingGlassButton("从相册选二维码", { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
    }
}
