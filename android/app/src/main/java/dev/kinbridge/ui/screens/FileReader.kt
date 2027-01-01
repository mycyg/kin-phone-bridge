package dev.kinbridge.ui.screens

import android.graphics.BitmapFactory
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.kinbridge.ui.FilePreviewUi
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.fadesAtItsSides
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.screens.studio.CodeWell
import dev.kinbridge.ui.screens.studio.FileView
import dev.kinbridge.ui.screens.studio.PatchLine
import dev.kinbridge.ui.screens.studio.PatchedFile
import dev.kinbridge.ui.screens.studio.Prose
import dev.kinbridge.ui.screens.studio.Table
import dev.kinbridge.ui.screens.studio.changesOf
import dev.kinbridge.ui.screens.studio.isPatch
import dev.kinbridge.ui.screens.studio.tableOf
import dev.kinbridge.ui.screens.studio.viewOf
import dev.kinbridge.ui.theme.withNumerals
import java.util.Base64
import java.net.URI
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val CreationAssetLimit = 4 * 1024 * 1024
private const val Origin = "https://kin.creation.local/"
private typealias AssetLoader = suspend (String) -> Pair<String, ByteArray>?

private fun cleanPath(path: String) = path.none { it == '\\' || it == '%' || it.isISOControl() } &&
    path.split('/').none { it.isBlank() || it == "." || it == ".." }

internal fun resolveCreationAssetPath(entryPath: String, requestUrl: String): String? {
    val entry = entryPath.removePrefix("/")
    if (!cleanPath(entry) || '/' !in entry) return null
    val uri = runCatching { URI(requestUrl) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.rawAuthority != "kin.creation.local") return null
    val path = uri.path.removePrefix("/")
    return path.takeIf { cleanPath(it) && it.startsWith(entry.substringBeforeLast('/') + "/") }
}

internal fun FilePreviewUi.isPage() = viewOf(path.substringAfterLast('/'), mime) == FileView.PAGE

/** A file on a pane of its own. */
@Composable
internal fun FileReaderSheet(file: FilePreviewUi, close: () -> Unit, loadAsset: AssetLoader? = null) =
    Sheet(file.path.substringAfterLast('/'), close, scroll = !file.isPage()) { FileContent(file, loadAsset) }

/** What is in a file, shown as what it is: a patch as changes, a table as a table, a text as something to read. */
@Composable
internal fun FileContent(file: FilePreviewUi, loadAsset: AssetLoader? = null) {
    val name = file.path.substringAfterLast('/')
    val view = remember(file) { viewOf(name, file.mime) }
    if (view == FileView.PAGE) return PageInside(file, loadAsset)
    if (view == FileView.PICTURE) return Base64Image(file.content)
    val text = remember(file) { if (file.base64) runCatching { decode(file.content).decodeToString() }.getOrNull() else file.content }
    when {
        view == FileView.NONE || text == null -> Empty("请在电脑端打开此文件")
        text.isBlank() -> Empty("文件为空")
        else -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            ProgressiveText(text) { chunk -> SelectionContainer { Readable(name, chunk, view) } }
        }
    }
}

/** Bound both dense logs and long individual lines, keeping surrogate pairs together. */
internal fun textChunks(text: String): List<String> = buildList {
    var start = 0
    while (start < text.length) {
        val limit = minOf(start + 4000, text.length)
        var end = start
        var lastBreak = start
        var lines = 0
        while (end < limit && lines < 60) {
            if (text[end++] == '\n') {
                lastBreak = end
                lines++
            }
        }
        if (end < text.length && lastBreak > start) end = lastBreak
        if (end < text.length && text[end - 1].isHighSurrogate()) end--
        add(text.substring(start, end))
        start = end
    }
}

@Composable
internal fun ProgressiveText(text: String, render: @Composable (String) -> Unit) {
    val chunks = remember(text) { textChunks(text) }
    if (chunks.size == 1) return render(chunks[0])
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(chunks.size) { index -> render(chunks[index]) }
    }
}

@Composable
private fun Readable(name: String, text: String, view: FileView) {
    val patch = remember(text) { if (isPatch(text)) changesOf(text) else emptyList() }
    val table = remember(name, text) { tableOf(name, text) }
    when {
        patch.isNotEmpty() -> Changes(patch)
        table != null && table.head.isEmpty() -> NamedValues(table)
        table != null -> Rows(table)
        view == FileView.PROSE -> Prose(text, type.voiceM)
        else -> CodeWell(text)
    }
}

/** What a patch changes, file by file: what comes stands in the light, what goes is dim. */
@Composable
private fun Changes(files: List<PatchedFile>) {
    val colors = glassColors
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp)) {
        files.forEach { file ->
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Words(file.name, Modifier.weight(1f).alignByBaseline(), type.body, lines = 1)
                    val changed = listOfNotNull(file.more.takeIf { it > 0 }?.let { "新增 $it 行" }, file.less.takeIf { it > 0 }?.let { "删除 $it 行" }).joinToString("，")
                    Words(changed, Modifier.alignByBaseline(), type.small.withNumerals(), colors.ink2, 1)
                }
                file.parts.forEach { part -> PartOfAFile(part.where, part.lines) }
            }
        }
    }
}

@Composable
private fun PartOfAFile(where: String, lines: List<PatchLine>) {
    val colors = glassColors
    val scroll = rememberScrollState()
    val style = type.small.copy(fontFamily = FontFamily.Monospace, lineHeight = 20.sp)
    Column(Modifier.fillMaxWidth().glassWell(colors, 14.dp).clip(RoundedCornerShape(14.dp)).padding(vertical = 10.dp)) {
        if (where.isNotBlank()) Text(where, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 5.dp), colors.ink3, style = style, maxLines = 1)
        Column(Modifier.horizontalScroll(scroll).width(IntrinsicSize.Max).widthIn(min = 320.dp)) {
            lines.forEach { line ->
                val light = if (line.sign == '+') colors.lum.copy(alpha = 0.17f) else Color.Transparent
                val about = if (line.sign == '+') "加上 " else if (line.sign == '-') "去掉 " else ""
                Text(
                    line.text.ifEmpty { " " },
                    Modifier.fillMaxWidth().background(light).padding(horizontal = 14.dp).semantics { contentDescription = about + line.text },
                    if (line.sign == '+') colors.ink else if (line.sign == '-') colors.ink3 else colors.ink2,
                    style = if (line.sign == '-') style.copy(textDecoration = TextDecoration.LineThrough) else style, softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun NamedValues(table: Table) {
    Column(Modifier.fillMaxWidth()) {
        table.rows.forEachIndexed { index, (name, value) ->
            if (index > 0) Hair()
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(16.dp)) {
                Words(name, Modifier.weight(0.42f), type.label, glassColors.ink2)
                Words(value, Modifier.weight(0.58f), type.body.withNumerals())
            }
        }
    }
}

@Composable
private fun Rows(table: Table) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fadesAtItsSides(scroll).horizontalScroll(scroll), Arrangement.spacedBy(20.dp)) {
            table.head.forEachIndexed { column, name ->
                Column(Modifier.widthIn(max = 220.dp), Arrangement.spacedBy(8.dp)) {
                    Words(name, style = type.label, color = glassColors.ink2, lines = 1)
                    table.rows.forEach { row -> Words(row.getOrElse(column) { "" }, style = type.body.withNumerals(), lines = 1) }
                }
            }
        }
        if (table.left > 0) Hint("还有 ${table.left} 行，请在电脑端查看")
    }
}

internal const val OfflineOrigin = "https://kin.invalid/"

private val htmlDoctype = Regex("""^\s*(?:<!--[^>]*-->\s*)*<!doctype\s+html\s*>""", RegexOption.IGNORE_CASE)

internal fun previewHtml(content: String, base64: Boolean, creation: Boolean): String {
    val policy = if (creation) {
        "default-src 'none'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; " +
            "script-src 'self' 'unsafe-inline'; font-src 'self' data:; media-src 'self'; " +
            "connect-src 'self'; base-uri 'none'; form-action 'none'"
    } else {
        "default-src 'none'; img-src data:; style-src 'unsafe-inline'; " +
            "script-src 'unsafe-inline'; font-src data:; base-uri 'none'; form-action 'none'"
    }
    val html = (if (base64) decode(content).decodeToString() else content).removePrefix("\uFEFF")
    // Only a leading doctype and plain comments may precede the policy. A later head can follow a script.
    val meta = """<meta http-equiv="Content-Security-Policy" content="$policy">"""
    val offset = htmlDoctype.find(html)?.value?.length ?: 0
    return html.replaceRange(offset, offset, meta)
}

@Composable
private fun PageInside(file: FilePreviewUi, loadAsset: AssetLoader?) {
    val drawing = file.path.endsWith(".svg", ignoreCase = true) || file.mime.startsWith("image/svg")
    val entry = file.path.removePrefix("/")
    val creation = !drawing && loadAsset != null && cleanPath(entry)
    androidx.compose.runtime.key(file, creation) {
        val page by produceState<String?>(null, file, creation) {
            value = withContext(Dispatchers.Default) {
                try {
                    if (!drawing) previewHtml(file.content, file.base64, creation)
                    else if (file.base64) file.content.substringAfter("base64,")
                    else Base64.getEncoder().encodeToString(file.content.toByteArray())
                } catch (_: IllegalArgumentException) { "" }
            }
        }
        val content = page
        if (content == null) Waiting(lines = 4)
        else if (content.isEmpty()) Empty("无法打开文件")
        else AndroidView(
            factory = { context ->
                WebView(context).apply {
                    loadPreview(entry, content, drawing, loadAsset.takeIf { creation })
                    setOnTouchListener { view, event ->
                        if (event.actionMasked == MotionEvent.ACTION_DOWN) view.parent?.requestDisallowInterceptTouchEvent(true)
                        false
                    }
                }
            },
            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)), onRelease = { it.destroy() },
        )
    }
}

internal fun WebView.loadPreview(entry: String, content: String, drawing: Boolean, loadAsset: AssetLoader?) {
    settings.apply {
        javaScriptEnabled = !drawing
        useWideViewPort = true
        loadWithOverviewMode = true
        builtInZoomControls = true
        displayZoomControls = false
        allowFileAccess = false
        allowContentAccess = false
        blockNetworkLoads = true
        domStorageEnabled = false
        setSupportMultipleWindows(false)
    }
    val base = if (loadAsset != null) Origin + URI(null, null, "/$entry", null).rawPath.drop(1) else OfflineOrigin
    webViewClient = CreationClient(entry, base, loadAsset)
    if (drawing) loadData(content, "image/svg+xml", "base64")
    else loadDataWithBaseURL(base, content, "text/html", "UTF-8", null)
}

private class CreationClient(private val entry: String, private val base: String, private val load: AssetLoader?) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val response = interceptPreview(entry, base, request.url.toString(), request.isForMainFrame, request.method, load)
            ?: return null
        return if (response.status == 403)
            WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), response.stream)
        else WebResourceResponse(response.mime, null, 200, "OK", mapOf("Cache-Control" to "no-store"), response.stream)
    }
}

internal data class PreviewResponse(val status: Int, val mime: String, val stream: java.io.ByteArrayInputStream)

internal fun interceptPreview(entry: String, base: String, url: String, main: Boolean, method: String, load: AssetLoader?): PreviewResponse? {
    fun blocked() = PreviewResponse(403, "text/plain", ByteArray(0).inputStream())
    if (method != "GET") return blocked()
    if (url.startsWith("data:") || url == "about:blank" || (main && url == base)) return null
    if (main || load == null) return blocked()
    val path = resolveCreationAssetPath(entry, url) ?: return blocked()
    val (type, data) = try {
        runBlocking { withTimeoutOrNull(5000) { load.invoke(path) } }
    } catch (e: Exception) {
        android.util.Log.w("KinCreation", "作品里的文件没读到", e)
        null
    } ?: return blocked()
    if (data.size > CreationAssetLimit) return blocked()
    val mime = when (path.substringAfterLast('.').lowercase()) {
        "css" -> "text/css"
        "js", "mjs" -> "application/javascript"
        else -> type.substringBefore(';')
    }
    return PreviewResponse(200, mime, data.inputStream())
}

private fun decode(value: String) = Base64.getMimeDecoder().decode(value.substringAfter("base64,"))

/** What became of the bytes of a picture. */
private sealed interface Seen {
    data object Not : Seen
    data object Coming : Seen
    class There(val picture: ImageBitmap) : Seen
}

@Composable
internal fun Base64Image(value: String) {
    val seen by produceState<Seen>(Seen.Coming, value) {
        this.value = withContext(Dispatchers.Default) {
            runCatching { decode(value).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()?.let { Seen.There(it.asImageBitmap()) } ?: Seen.Not
        }
    }
    when (val now = seen) {
        is Seen.There -> Image(now.picture, "图片", Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.FillWidth)
        Seen.Coming -> Waiting(lines = 4)
        Seen.Not -> Box(Modifier.fillMaxWidth(), Alignment.Center) { Empty("无法打开图片") }
    }
}
