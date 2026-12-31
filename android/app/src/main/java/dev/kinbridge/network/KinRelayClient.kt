package dev.kinbridge.network

import dev.kinbridge.data.AppPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.random.Random
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.resumeWithException

/** What it says is for a log; a screen asks [dev.kinbridge.ui.Words.sayError]. */
sealed class RelayException(message: String) : IOException(message) {
    class MacOffline(val lastSeenSec: Double? = null) : RelayException("The computer at home is offline")
    class Conflict(val body: String) : RelayException("Somebody else was faster")
    class Forbidden(val detail: String) : RelayException("Not allowed")
    class HttpError(val code: Int, val body: String, val retryAfterMs: Long? = null) : RelayException("HTTP $code")
}

internal fun JsonObject.hotScreenRev() = this["rev"]?.jsonPrimitive?.longOrNull

sealed interface HotScreenFetchResult {
    data object NotModified : HotScreenFetchResult
    data object Empty : HotScreenFetchResult
    data class Updated(val rev: Long, val etag: String?, val rawJson: String, val source: String) : HotScreenFetchResult
}

data class DownloadResult(val file: File, val etag: String?, val bytesDownloaded: Long)

internal suspend inline fun <T> networkResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

// Consume and close the body on OkHttp's dispatcher, including cancellation during a long poll.
internal suspend fun <T> Call.awaitBody(read: (Response) -> T): T = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) {
            cont.resumeWith(runCatching { response.use(read) })
        }
    })
}

internal class UploadBody(private val file: File, private val mime: String, private val progress: (Int) -> Unit) : okhttp3.RequestBody() {
    override fun contentLength() = file.length()
    override fun contentType() = mime.toMediaType()
    override fun writeTo(sink: okio.BufferedSink) {
        file.inputStream().use { source ->
            val buffer = ByteArray(64 * 1024)
            var sent = 0L
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                sink.write(buffer, 0, count)
                sent += count
                progress((sent * 100 / contentLength()).toInt())
            }
        }
    }
}

internal fun attachmentQuery(name: String, mime: String, session: String) =
    mapOf("sessionId" to session, "filename" to name, "mimeType" to mime,
        "type" to if (mime.startsWith("image/")) "image" else "file")

internal class RelayGate {
    private val slots = Semaphore(4)

    suspend fun <T> run(request: Request, operation: Boolean = false, send: suspend () -> T): T {
        val route = request.url.encodedPath.substringAfter("/kin/", "")
        // Only these asynchronous operations also send the id in the body for host deduplication.
        val safe = request.method == "GET" || request.method == "POST" &&
            (route == "recall" || operation && route in longRoutes && !request.header("X-Client-Request-Id").isNullOrBlank())
        var attempt = 0
        while (true) {
            try {
                return slots.withPermit { currentCoroutineContext().ensureActive(); send() }
            } catch (error: RelayException.HttpError) {
                if (!safe || attempt >= 2 || error.code != 503) throw error
                val body = error.body.trim()
                val response = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                val code = ((response?.get("detail") as? JsonObject ?: response)?.get("error") as? JsonPrimitive)?.content
                if (body != "relay_busy" && code != "relay_busy") throw error
                delay((if (attempt++ == 0) 250L else 650L) + Random.nextLong(100))
            }
        }
    }
}

class KinRelayClient(
    private val prefs: AppPrefs,
    private val clientProvider: PinnedHttpClientProvider = PinnedHttpClientProvider.shared,
) {
    val sensitiveRefResolver = SensitiveRefResolver(this)
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun request(
        path: String,
        query: Map<String, String> = emptyMap(),
        requestId: String? = null,
        ephemeral: Boolean = false,
    ): Request.Builder {
        if (!prefs.isConfigured()) throw IOException("No relay is set up")
        val url = "${prefs.baseUrl}/api/v1/app/".toHttpUrl().newBuilder().addPathSegments(path.substringBefore('?'))
        if ('?' in path) url.encodedQuery(path.substringAfter('?'))
        query.forEach { (key, value) -> url.addQueryParameter(key, value) }
        return Request.Builder().url(url.build()).apply {
            header("Authorization", "Bearer ${prefs.phoneToken}")
            if (requestId != null) header("X-Client-Request-Id", requestId)
            if (ephemeral) header("X-Kin-Ephemeral", "1")
        }
    }

    private fun relayPath(subpath: String) = "kin/" + subpath.removePrefix("/api/v1/app/kin/").trimStart('/')

    private fun Response.checkSuccess() {
        if (isSuccessful) return
        val text = body?.string().orEmpty()
        val error = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
        val detail = error?.get("detail")
        val data = detail as? JsonObject ?: error
        val retry = header("Retry-After")?.let { raw ->
            raw.toLongOrNull()?.times(1000) ?: runCatching {
                java.time.ZonedDateTime.parse(raw, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli() - System.currentTimeMillis()
            }.getOrNull()
        }?.coerceAtLeast(0L)
        throw when (code) {
            409 -> RelayException.Conflict(text)
            403 -> RelayException.Forbidden((detail as? JsonPrimitive)?.contentOrNull ?: text)
            503 -> if ((data?.get("error") as? JsonPrimitive)?.contentOrNull == "mac_offline") {
                RelayException.MacOffline((data?.get("mac_last_seen_sec") as? JsonPrimitive)?.doubleOrNull)
            } else RelayException.HttpError(code, text, retry)
            else -> RelayException.HttpError(code, text, retry)
        }
    }

    suspend fun fetchHotScreen(sinceRev: Long? = null, ifNoneMatch: String? = null): HotScreenFetchResult {
        val query = if (sinceRev == null) emptyMap() else mapOf("sinceRev" to sinceRev.toString())
        val builder = request("hot-screen", query)
        if (ifNoneMatch != null) builder.header("If-None-Match", ifNoneMatch)
        return clientProvider.clientFor(prefs).newCall(builder.build()).awaitBody { response ->
            when (response.code) {
                304 -> HotScreenFetchResult.NotModified
                204, 404 -> HotScreenFetchResult.Empty
                else -> {
                    response.checkSuccess()
                    val raw = response.body?.string().orEmpty()
                    val obj = Json.parseToJsonElement(raw).jsonObject
                    val rev = obj.hotScreenRev() ?: return@awaitBody HotScreenFetchResult.Empty
                    val source = if (response.header("X-Kin-Source").equals("live", true)) "LIVE" else "VPS_EPHEMERAL"
                    HotScreenFetchResult.Updated(rev, response.header("ETag") ?: obj["etag"]?.jsonPrimitive?.contentOrNull, raw, source)
                }
            }
        }
    }

    /** The relay waits half a minute for the computer at home. Waiting a little longer than that, one learns why there is no answer. */
    private val gate = RelayGate()

    private suspend fun jsonResponse(request: Request, timeout: Long = 35L, operation: Boolean = false) = gate.run(request, operation) {
        clientProvider.clientFor(prefs, timeout, timeout).newCall(request).awaitBody {
            it.checkSuccess()
            it.code to it.body?.string().orEmpty()
        }
    }

    private suspend fun execute(builder: Request.Builder, timeout: Long = 35L): String =
        jsonResponse(builder.build(), timeout).second

    suspend fun getJson(
        subpath: String,
        query: Map<String, String> = emptyMap(),
        clientRequestId: String? = null,
    ): String = execute(request(relayPath(subpath), query, clientRequestId))

    internal suspend fun getBytes(subpath: String, query: Map<String, String>, limit: Int): Pair<String, ByteArray> {
        val request = request(relayPath(subpath), query).build()
        return clientProvider.clientFor(prefs, 5).newBuilder().followRedirects(false).build()
            .newCall(request).awaitBody { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body ?: throw IOException("No file in the answer")
                val source = body.source()
                if (body.contentLength() > limit || source.request(limit + 1L)) throw IOException("File too large")
                (body.contentType()?.toString()?.substringBefore(';') ?: "application/octet-stream") to source.readByteArray()
            }
    }

    // Preserve binary previews and speech in memory. JSON responses already describe their encoding.
    suspend fun getPreview(subpath: String, query: Map<String, String>, bodyJson: String? = null): String {
        val builder = request(relayPath(subpath), query)
        if (bodyJson != null) builder.post(bodyJson.toRequestBody(jsonMedia))
        return clientProvider.clientFor(prefs, 60).newCall(builder.build()).awaitBody { response ->
            response.checkSuccess()
            val body = response.body ?: throw IOException("No file in the answer")
            val type = body.contentType()
            if (type?.subtype?.contains("json") == true) return@awaitBody body.string()
            kotlinx.serialization.json.buildJsonObject {
                put("mime", JsonPrimitive(type?.toString() ?: "application/octet-stream"))
                if (type?.type == "text") put("content", JsonPrimitive(body.string()))
                else put("base64", JsonPrimitive(java.util.Base64.getEncoder().encodeToString(body.bytes())))
            }.toString()
        }
    }

    suspend fun postJson(
        subpath: String,
        bodyJson: String,
        clientRequestId: String? = null,
        ephemeral: Boolean = false,
    ): String {
        val path = relayPath(subpath)
        if (path == "kin/wechat-archive/purge") sensitiveRefResolver.clear()
        if (path.removePrefix("kin/") in longRoutes) {
            val body = Json.parseToJsonElement(bodyJson).jsonObject
            val route = path.removePrefix("kin/")
            val person = body["personId"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val supplied = clientRequestId ?: body["requestId"]?.jsonPrimitive?.contentOrNull
            prefs.operations.pendingFor(route, person, supplied)?.let { (key, operation) ->
                return resumeOperation(key, operation).toString()
            }
            val id = supplied ?: java.util.UUID.randomUUID().toString()
            val key = "$route|$id|$person"
            val asyncBody = JsonObject(body + mapOf("async" to JsonPrimitive(true), "requestId" to JsonPrimitive(id)))
            val req = request(path, requestId = id).post(asyncBody.toString().toRequestBody(jsonMedia)).build()
            val (status, raw) = jsonResponse(req, operation = true)
            val operation = acceptedOperation(status, raw) ?: return raw
            prefs.operation(key, operation)
            return resumeOperation(key, operation).toString()
        }
        return execute(
            request(path, requestId = clientRequestId, ephemeral = ephemeral)
                .post(bodyJson.toRequestBody(jsonMedia)),
        )
    }

    private val polling = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    internal suspend fun resumeOperation(key: String, operation: String): JsonObject {
        if (!polling.add(key)) throw IOException("正在处理")
        try {
            val result = awaitOperation(operation) { Json.parseToJsonElement(getJson(it)).jsonObject }
            prefs.operation(key, null)
            return result
        } catch (e: RelayException.HttpError) {
            if (e.code in setOf(400, 404, 410)) prefs.operation(key, null)
            throw e
        } finally {
            polling.remove(key)
        }
    }

    internal fun pendingOperations() = prefs.operations.filterKeys { it !in polling }

    fun streamNdjson(
        subpath: String,
        bodyJson: String,
        clientRequestId: String? = null,
        ephemeral: Boolean = false,
    ): Flow<String> = channelFlow {
        val req = request(relayPath(subpath), requestId = clientRequestId, ephemeral = ephemeral)
            .header("Accept", if (ephemeral) "application/x-ndjson, text/event-stream" else "application/x-ndjson")
            .post(bodyJson.toRequestBody(jsonMedia)).build()
        val call = clientProvider.clientFor(prefs, 60).newCall(req)
        launch {
            call.execute().use { response ->
                response.checkSuccess()
                val source = response.body?.source() ?: throw IOException("No answer")
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (line.isNotBlank()) send(line)
                }
            }
            close()
        }
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    suspend fun uploadAttachment(file: File, name: String, mime: String, session: String, id: String, progress: (Int) -> Unit): String =
        execute(request("kin/app/chat/upload", attachmentQuery(name, mime, session), id)
            .post(UploadBody(file, mime, progress)), timeout = 60)

    suspend fun uploadBinary(
        subpath: String,
        file: File,
        contentType: String,
        clientRequestId: String? = null,
    ): String = execute(
        request(relayPath(subpath), requestId = clientRequestId)
            .post(file.asRequestBody(contentType.toMediaType())),
        timeout = 60,
    )

    suspend fun downloadResumable(
        subpath: String,
        partFile: File,
        targetFile: File,
        existingEtag: String? = null,
        validate: (File) -> Boolean = { true },
        onEtag: (String?) -> Unit = {},
    ): DownloadResult {
        val offset = partFile.length()
        val req = request(relayPath(subpath)).header("Accept-Encoding", "identity")
        if (offset == 0L && existingEtag != null && targetFile.isFile) req.header("If-None-Match", existingEtag)
        if (offset > 0) {
            req.header("Range", "bytes=$offset-")
            if (existingEtag != null) req.header("If-Range", existingEtag)
        }
        return clientProvider.clientFor(prefs, 60).newCall(req.build()).awaitBody { response ->
            if (response.code == 304 && targetFile.isFile) return@awaitBody DownloadResult(targetFile, existingEtag, targetFile.length())
            response.checkSuccess()
            val append = response.code == 206
            val body = response.body ?: throw IOException("Nothing to download")
            val range = response.header("Content-Range")
            if (append && range?.startsWith("bytes $offset-") != true) throw IOException("The download goes on at another place")
            if (!append && response.code != 200) throw IOException("An odd answer to a download")
            val etag = response.header("ETag") ?: existingEtag?.takeIf { append }
            onEtag(etag)
            partFile.parentFile?.mkdirs()
            FileOutputStream(partFile, append).use { body.byteStream().copyTo(it) }
            val total = if (append) range?.substringAfter('/')?.toLongOrNull() else body.contentLength()
            if (total != null && total >= 0 && partFile.length() != total) throw IOException("The download was cut short")
            if (!validate(partFile)) {
                partFile.delete()
                throw IOException("图片不完整")
            }
            if (!partFile.renameTo(targetFile)) throw IOException("The download could not be kept")
            DownloadResult(targetFile, etag, targetFile.length())
        }
    }
}
