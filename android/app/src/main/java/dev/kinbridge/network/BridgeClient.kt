package dev.kinbridge.network

import dev.kinbridge.ble.ChannelCaps
import dev.kinbridge.ble.PatternSpec
import dev.kinbridge.ble.ToyType
import dev.kinbridge.ble.ViotecStateDto
import dev.kinbridge.data.AppPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import dev.kinbridge.data.LocationMode
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

@Serializable
data class DeviceStateDto(
    @SerialName("battery_pct") val batteryPct: Int,
    val charging: Boolean,
    @SerialName("charge_type") val chargeType: String,
    @SerialName("screen_on") val screenOn: Boolean,
    val locked: Boolean,
    @SerialName("ringer_mode") val ringerMode: String,
    @SerialName("dnd_active") val dndActive: Boolean,
    @SerialName("network_type") val networkType: String,
    @SerialName("bt_audio_connected") val btAudioConnected: Boolean,
    @SerialName("bt_audio_name") val btAudioName: String? = null,
    @SerialName("device_model") val deviceModel: String? = null,
)

@Serializable
data class ForegroundAppDto(
    val label: String,
    val category: String = "other",
)

@Serializable
data class AppUsageItemDto(
    val label: String,
    val minutes: Int,
    val category: String = "other",
)

@Serializable
data class RecentUsageItemDto(
    val label: String,
    val minutes: Int,
    @SerialName("last_used_at") val lastUsedAt: String,
)

@Serializable
data class UsageSummaryDto(
    val date: String,
    @SerialName("total_screen_time_min") val totalScreenTimeMin: Int,
    @SerialName("unlock_count_today") val unlockCountToday: Int,
    @SerialName("current_foreground_app") val currentForegroundApp: ForegroundAppDto? = null,
    @SerialName("top_apps_today") val topAppsToday: List<AppUsageItemDto> = emptyList(),
    @SerialName("recent_2h") val recent2h: List<RecentUsageItemDto> = emptyList(),
    @SerialName("late_night_minutes") val lateNightMinutes: Int = 0,
    @SerialName("usage_permission_granted") val usagePermissionGranted: Boolean = true,
)

@Serializable
data class LocationStateDto(
    val lat: Double,
    val lon: Double,
    @SerialName("precision_mode") val precisionMode: String,
    val provider: String,
    @SerialName("accuracy_m") val accuracyM: Int? = null,
    val city: String? = null,
    val district: String? = null,
    val street: String? = null,
    val poi: String? = null,
    val tz: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class AppStatusDto(
    @SerialName("vps_ok") val vpsOk: Boolean = true,
    @SerialName("mac_online") val macOnline: Boolean = false,
    @SerialName("mac_last_seen_sec") val macLastSeenSec: Double? = null,
    @SerialName("snapshot_rev") val snapshotRev: Long = 0L,
    @SerialName("latest_alert_id") val latestAlertId: String? = null,
)

@Serializable
data class AlertItemDto(
    @SerialName("alert_id") val alertId: String,
    val kind: String,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("title_hint") val titleHint: String? = null,
    @SerialName("target_id") val targetId: String? = null,
    val tainted: Boolean = false,
    @SerialName("received_at") val receivedAt: Double? = null,
    val purpose: String? = null,
    val cycleId: String? = null,
    @SerialName("cycle_id") val cycleIdSnake: String? = null,
)

@Serializable
data class AlertsResponseDto(
    val alerts: List<AlertItemDto> = emptyList(),
    @SerialName("latest_alert_id") val latestAlertId: String? = null,
)

@Serializable
data class PhoneTelemetryDto(
    @SerialName("captured_at") val capturedAt: String,
    val device: DeviceStateDto,
    val usage: UsageSummaryDto? = null,
    val location: LocationStateDto? = null,
    @SerialName("location_status") val locationStatus: String,
    @SerialName("context_tag") val contextTag: String? = null,
)

@Serializable
data class ToySessionStartDto(
    @SerialName("toy_type") val toyType: String = ToyType.SOSEXY.wireKey,
    @SerialName("ble_connected") val bleConnected: Boolean,
    @SerialName("ble_name") val bleName: String? = null,
    val caps: ChannelCaps,
    @SerialName("device_model") val deviceModel: String? = null,
    @SerialName("app_version") val appVersion: String? = null,
)

@Serializable
data class ToySessionStopDto(
    val reason: String = "user_stop",
)

@Serializable
data class ToyManualDeltaDto(
    @SerialName("toy_type") val toyType: String? = null,
    val suck: Int? = null,
    val vibe: Int? = null,
    val ems: Int? = null,
    val patterns: Map<String, PatternSpec?>? = null,
    val viotec: ViotecStateDto? = null,
    val caps: ChannelCaps? = null,
    @SerialName("ble_connected") val bleConnected: Boolean? = null,
    @SerialName("ble_name") val bleName: String? = null,
    @SerialName("live_hr_bpm") val liveHrBpm: Int? = null,
    val reason: String? = null,
)

@Serializable
data class DiagEventDto(
    val event: String,
    val detail: String = "",
)

@Serializable
data class ToyStateWireDto(
    @SerialName("toy_type") val toyType: String = ToyType.SOSEXY.wireKey,
    val suck: Int = 0,
    val vibe: Int = 0,
    val ems: Int = 0,
    val patterns: Map<String, PatternSpec?> = emptyMap(),
    val viotec: ViotecStateDto? = null,
    @SerialName("updated_at") val updatedAt: Double = 0.0,
    @SerialName("updated_by") val updatedBy: String = "system",
    @SerialName("expires_at") val expiresAt: Double? = null,
)

@Serializable
data class ToyPollResponseDto(
    @SerialName("server_now") val serverNow: Double = 0.0,
    @SerialName("session_active") val sessionActive: Boolean = false,
    @SerialName("toy_type") val toyType: String = ToyType.SOSEXY.wireKey,
    val rev: Int = 0,
    val state: ToyStateWireDto = ToyStateWireDto(),
)

internal fun pairRequest(url: String, code: String): Request {
    val origin = url.trimEnd('/').toHttpUrl()
    require(origin.isHttps && origin.username.isEmpty() && origin.password.isEmpty() && origin.query == null && origin.fragment == null)
    require(code.isNotBlank())
    return Request.Builder().url(origin.newBuilder().addPathSegments("api/v1/app/pair").build())
        .post(JsonObject(mapOf("code" to JsonPrimitive(code))).toString().toRequestBody("application/json".toMediaType())).build()
}

class BridgeClient(
    private val prefs: AppPrefs,
    private val clientProvider: PinnedHttpClientProvider = PinnedHttpClientProvider.shared,
    private val healthEnabled: () -> Boolean = { false },
) {
    @Volatile private var activePollCall: Call? = null

    private fun requireBaseUrl(): String {
        val url = prefs.baseUrl
        if (!url.startsWith("https://")) {
            throw IOException("请先在设置页填写 https:// 开头的 VPS 地址")
        }
        return url
    }

    private fun requireToken(): String {
        val token = prefs.phoneToken
        if (token.isBlank()) throw IOException("请先在设置页填写 Phone Token")
        return token
    }

    suspend fun redeemPair(url: String, pin: String, code: String): String {
        val request = pairRequest(url, code)
        return PinnedHttpClientProvider().clientFor(url, pin).newBuilder().followRedirects(false).build()
            .newCall(request).awaitBody { response ->
                if (!response.isSuccessful) throw IOException("配对码没通过")
                val obj = json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject
                (obj?.get("phoneToken") as? JsonPrimitive)?.content ?: throw IOException("没有收到手机密钥")
            }
    }

    suspend fun verifyPairing(url: String, token: String, pin: String): AppStatusDto {
        val request = Request.Builder().url("${url.trimEnd('/')}/api/v1/app/status")
            .header("Authorization", "Bearer $token").build()
        return PinnedHttpClientProvider().clientFor(url, pin).newBuilder().followRedirects(false).build()
            .newCall(request).awaitBody { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val raw = response.body?.string().orEmpty()
                if ((json.parseToJsonElement(raw) as? JsonObject)?.get("vps_ok") != JsonPrimitive(true)) throw IOException("中继状态不完整")
                json.decodeFromString<AppStatusDto>(raw).also { if (!it.vpsOk) throw IOException("中继不可用") }
            }
    }

    suspend fun fetchAppStatus(): Result<AppStatusDto> = networkResult {
        json.decodeFromString<AppStatusDto>(getApp("status"))
    }

    suspend fun fetchAlerts(since: String? = null): Result<AlertsResponseDto> = networkResult {
        json.decodeFromString<AlertsResponseDto>(getApp("alerts", since))
    }

    suspend fun pollAlerts(since: String? = null, waitSec: Int = 25): AlertsResponseDto =
        json.decodeFromString(getApp("alerts/poll", since, waitSec.coerceIn(0, 25)))

    private suspend fun getApp(path: String, since: String? = null, wait: Int? = null): String {
        val url = "${requireBaseUrl()}/api/v1/app/$path".toHttpUrl().newBuilder()
        if (since != null) url.addQueryParameter("since", since)
        if (wait != null) url.addQueryParameter("wait", wait.toString())
        val request = Request.Builder().url(url.build())
            .header("Authorization", "Bearer ${requireToken()}").build()
        val client = clientProvider.clientFor(prefs, wait?.plus(12L) ?: 10L)
        return client.newCall(request).awaitBody { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
    }

    suspend fun healthCheck(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = requireBaseUrl()
            val req = Request.Builder().url("$base/healthz").get().build()
            clientProvider.clientFor(prefs, 10).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                "连接成功（TLS 校验通过，HTTP ${resp.code}）"
            }
        }
    }

    private val sharesLocation get() = prefs.telemetryEnabled && prefs.locationMode != LocationMode.OFF
    private val sharesHeartRate get() = prefs.telemetryEnabled && prefs.shareHeartRate && prefs.enableWatchLiveHr

    private suspend fun share(block: suspend () -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        sharingLock.withLock { networkResult { block() } }
    }

    suspend fun revokeSharing(location: Boolean, health: Boolean, daily: Boolean = false, permissionLost: Boolean = false): Result<Unit> = share {
        val fields = buildMap<String, JsonPrimitive> {
            if (location && !sharesLocation) put("location_mode", JsonPrimitive("off"))
            if (permissionLost || (health && !sharesHeartRate) || (daily && !healthEnabled())) put("health_shared", JsonPrimitive(false))
        }
        if (fields.isNotEmpty()) postJson("/api/v1/telemetry/revoke", JsonObject(fields).toString())
    }

    suspend fun uploadHealthSnapshot(baseUrl: String, phoneToken: String, tlsPin: String, payloadJson: String,
                                     stillPermitted: suspend () -> Boolean): Result<Unit> = share {
        if (!prefs.telemetryEnabled || !healthEnabled() || !stillPermitted()) return@share
        // Permission lookup can suspend while the user switches off sharing.
        if (!prefs.telemetryEnabled || !healthEnabled()) return@share
        if (baseUrl != requireBaseUrl() || phoneToken != requireToken() || tlsPin != prefs.tlsPinForConnection()) return@share
        val request = Request.Builder().url("${baseUrl.trimEnd('/')}/api/v1/telemetry/health")
            .header("Authorization", "Bearer $phoneToken")
            .post(payloadJson.toRequestBody(JSON_MEDIA)).build()
        clientProvider.clientFor(baseUrl, tlsPin).newCall(request).execute().use {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
        }
    }

    suspend fun uploadHealthIfAvailable(): Result<Unit> = share {
        if (!sharesHeartRate) return@share
        val sample = dev.kinbridge.ble.HeartRateBroadcastClient.latest ?: return@share
        val (bpm, at) = sample
        val time = JsonPrimitive(at.toString())
        val heart = JsonObject(mapOf("value" to JsonPrimitive(bpm), "sampledAt" to time))
        val snapshot = JsonObject(mapOf("source" to JsonPrimitive("watch-ble"), "captured_at" to time,
            "payload" to JsonObject(mapOf("heartRate" to heart))))
        postJson("/api/v1/telemetry/health", snapshot.toString())
        if (dev.kinbridge.ble.HeartRateBroadcastClient.latest === sample) dev.kinbridge.ble.HeartRateBroadcastClient.latest = null
    }

    suspend fun uploadPhoneTelemetry(payload: PhoneTelemetryDto): Result<Unit> = share {
        if (!prefs.telemetryEnabled) return@share
        val current = if (!sharesLocation && payload.location != null)
            payload.copy(location = null, locationStatus = "off", contextTag = null) else payload
        postJson("/api/v1/telemetry/phone", json.encodeToString(current))
    }

    suspend fun startToySession(payload: ToySessionStartDto): Result<ToyPollResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val body = postJson("/api/v1/toy/session/start", json.encodeToString(payload))
            json.decodeFromString<ToyPollResponseDto>(body)
        }
    }

    suspend fun stopToySession(reason: String = "user_stop"): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            postJson("/api/v1/toy/session/stop", json.encodeToString(ToySessionStopDto(reason)))
            Unit
        }
    }

    suspend fun pushManualDelta(delta: ToyManualDeltaDto): Result<ToyPollResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val body = postJson("/api/v1/toy/state", json.encodeToString(delta))
            json.decodeFromString<ToyPollResponseDto>(body)
        }
    }

    suspend fun sendDiag(event: String, detail: String = "") = withContext(Dispatchers.IO) {
        runCatching {
            postJson("/api/v1/diag", json.encodeToString(DiagEventDto(event, detail)))
        }
    }

    suspend fun pollToy(
        sinceRev: Int?,
        waitSec: Int = 20,
        toyType: String = ToyType.SOSEXY.wireKey,
        bleConnected: Boolean,
        bleName: String?,
        liveHrBpm: Int?,
    ): ToyPollResponseDto = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val qs = buildString {
            append("?wait=").append(waitSec.coerceIn(0, 25))
            if (sinceRev != null) append("&since=").append(sinceRev)
            append("&toy_type=").append(java.net.URLEncoder.encode(toyType, "UTF-8"))
            append("&ble=").append(if (bleConnected) "1" else "0")
            if (!bleName.isNullOrBlank()) {
                append("&ble_name=").append(java.net.URLEncoder.encode(bleName, "UTF-8"))
            }
            if (liveHrBpm != null && liveHrBpm in 25..240 && sharesHeartRate) {
                append("&live_hr=").append(liveHrBpm)
            }
        }
        val req = Request.Builder()
            .url("$base/api/v1/toy/poll$qs")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        val call = clientProvider.clientFor(prefs, waitSec + 12L).newCall(req)
        activePollCall = call
        try {
            call.execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${text.take(120)}")
                json.decodeFromString<ToyPollResponseDto>(text)
            }
        } finally {
            if (activePollCall === call) activePollCall = null
        }
    }

    fun cancelActivePoll() {
        activePollCall?.cancel()
    }

    private fun postJson(path: String, jsonBody: String): String {
        val base = requireBaseUrl()
        val token = requireToken()
        val req = Request.Builder()
            .url("$base$path")
            .header("Authorization", "Bearer $token")
            .post(jsonBody.toRequestBody(JSON_MEDIA))
            .build()
        clientProvider.clientFor(prefs, 10).newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${text.take(160)}")
            return text
        }
    }

    companion object {
        // The worker and the settings page use separate clients. Finish in-flight uploads before revoking.
        private val sharingLock = Mutex()
        // Pattern high is required even at its default. Null map entries clear individual patterns.
        internal val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
