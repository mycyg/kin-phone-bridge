package dev.kinbridge.ui.screens.almanac.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.network.networkResult
import dev.kinbridge.ui.Sticker
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.parsePreview
import dev.kinbridge.ui.payload
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.math.roundToInt

/** Where a picture lies on the computer at home. */
@Immutable
internal data class PictureAt(val route: String, val query: Map<String, String> = emptyMap())

internal val Sticker.picture get() = image.raw.let { if ('?' in it || '/' in it) PictureAt(it.substringAfter("api/kin/")) else PictureAt("media", mapOf("file" to it)) }
internal val WorkFile.picture get() = PictureAt("creations/file", mapOf("path" to ref.raw))

/** The bytes of a picture and whether it is one that is drawn from words. */
internal class RawPicture(val bytes: ByteArray, mime: String) {
    val isDrawn = "svg" in mime || bytes.decodeToString(0, minOf(bytes.size, 256)).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        .let { it.startsWith("<svg") || it.startsWith("<?xml") && "<svg" in it }
}

/**
 * The pictures on the shelf, read through the relay and kept in memory in the size they are shown in.
 * What cannot be read or drawn is null; whoever shows it then has something of its own to show.
 */
internal class PaperPictures(private val context: Context, private val read: suspend (PictureAt) -> String) {
    private class Shown(val image: ImageBitmap)

    private val kept = object : LruCache<String, Shown>(24 * 1024) {
        override fun sizeOf(key: String, value: Shown) = (value.image.width * value.image.height / 256).coerceAtLeast(1)
    }
    private val atOnce = Semaphore(3)
    private val pen = SvgPen(context)

    fun known(at: PictureAt, side: Int): ImageBitmap? = kept[name(at, side)]?.image

    suspend fun picture(at: PictureAt, side: Int): ImageBitmap? = known(at, side) ?: atOnce.withPermit {
        known(at, side) ?: raw(at)?.let { raw -> draw(raw, side) }?.also { kept.put(name(at, side), Shown(it)) }
    }

    /** One that moves, for the open page. */
    suspend fun moving(at: PictureAt): Drawable? = raw(at)?.takeIf { !it.isDrawn }?.let { raw ->
        withContext(Dispatchers.Default) { runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(raw.bytes))) }.getOrNull() }
    }

    private suspend fun raw(at: PictureAt): RawPicture? = networkResult {
        val answer = read(at)
        withContext(Dispatchers.Default) {
            val file = payload(answer).parsePreview(at.route)
            RawPicture(if (file.base64) Base64.getMimeDecoder().decode(file.content.substringAfter("base64,")) else file.content.toByteArray(), file.mime)
        }
    }.getOrNull()?.takeIf { it.bytes.isNotEmpty() }

    private suspend fun draw(raw: RawPicture, side: Int): ImageBitmap? = if (raw.isDrawn) pen.draw(raw.bytes, side) else withContext(Dispatchers.Default) {
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(raw.bytes))) { decoder, info, _ ->
                val scale = side / maxOf(info.size.width, info.size.height).toFloat()
                if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
            }.asImageBitmap()
        }.getOrNull()
    }

    private fun name(at: PictureAt, side: Int) = "$side ${at.route} ${at.query}"

    companion object {
        @SuppressLint("StaticFieldLeak") // It holds the application, which is there as long as this is.
        @Volatile private var shared: PaperPictures? = null

        fun of(context: Context): PaperPictures = shared ?: synchronized(this) {
            shared ?: KinBridgeApp.from(context).let { app -> PaperPictures(app) { app.container.relayClient.getPreview(it.route, it.query) } }.also { shared = it }
        }
    }
}

/** Draws a picture that is written down as SVG. The platform can only do that in a page: one page, out of sight, without scripts or a network. */
private class SvgPen(private val context: Context) {
    private val turn = Mutex()
    private var page: WebView? = null

    suspend fun draw(svg: ByteArray, side: Int): ImageBitmap? = turn.withLock {
        withContext(Dispatchers.Main) {
            runCatching {
                val sheet = page ?: blank().also { page = it }
                withTimeoutOrNull(4_000) { sheet.shows(svg, side) }
            }.getOrNull()
        }
    }

    private fun blank() = WebView(context).apply {
        settings.javaScriptEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        setBackgroundColor(Color.TRANSPARENT)
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    private suspend fun WebView.shows(svg: ByteArray, side: Int): ImageBitmap? {
        val exactly = View.MeasureSpec.makeMeasureSpec(side, View.MeasureSpec.EXACTLY)
        measure(exactly, exactly)
        layout(0, 0, side, side)
        val loaded = CompletableDeferred<Unit>()
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) { loaded.complete(Unit) }
        }
        val data = Base64.getEncoder().encodeToString(svg)
        loadDataWithBaseURL(
            null, "<body style='margin:0;background:transparent'><img style='display:block;width:100vw;height:100vh;object-fit:contain' src='data:image/svg+xml;base64,$data'>",
            "text/html", "utf-8", null,
        )
        loaded.await()
        // The page is laid out before it is painted; how long that takes nobody tells.
        repeat(12) {
            delay(50)
            val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            draw(Canvas(bitmap))
            if (bitmap.hasInk()) return bitmap.asImageBitmap()
            bitmap.recycle()
        }
        return null
    }

    private fun Bitmap.hasInk(): Boolean {
        val step = (width / 12).coerceAtLeast(1)
        return (step / 2 until width step step).any { x -> (step / 2 until height step step).any { y -> Color.alpha(getPixel(x, y)) > 8 } }
    }
}

/** The picture at [at], as large as [side] asks for; null until it is there, and where there is none. */
@Composable
internal fun rememberPicture(at: PictureAt?, side: Dp): State<ImageBitmap?> {
    val pictures = PaperPictures.of(LocalContext.current)
    val px = with(LocalDensity.current) { side.roundToPx() }
    val picture = remember(at, px) { mutableStateOf(at?.let { pictures.known(it, px) }) }
    LaunchedEffect(at, px) { if (at != null && picture.value == null) picture.value = pictures.picture(at, px) }
    return picture
}

/** A sticker that moves, moving; its first picture for those who want things to stand still. */
@Composable
internal fun MovingPicture(at: PictureAt, about: String, modifier: Modifier = Modifier) {
    val pictures = PaperPictures.of(LocalContext.current)
    val isStill = LocalReducedMotion.current
    var drawable by remember(at) { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(at) { drawable = pictures.moving(at) }
    AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, modifier) { view ->
        view.contentDescription = about
        view.setImageDrawable(drawable)
        (drawable as? AnimatedImageDrawable)?.run { if (isStill) stop() else start() }
    }
}
