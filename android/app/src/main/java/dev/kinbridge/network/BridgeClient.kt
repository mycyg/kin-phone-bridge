package dev.kinbridge.network

import dev.kinbridge.ble.ChannelCaps
import dev.kinbridge.ble.PatternSpec
import dev.kinbridge.ble.ToyType
import dev.kinbridge.ble.ViotecStateDto
import dev.kinbridge.data.AppPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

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
data class PhoneTelemetryDto(
    @SerialName("captured_at") val capturedAt: String,
    val device: DeviceStateDto,
    val usage: UsageSummaryDto? = null,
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

class BridgeClient(private val prefs: AppPrefs) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    // Explicit-null serializer for manual deltas so `"vibe": null` can explicitly clear a pattern slot
    private val jsonWithNulls = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = true
    }

    @Volatile private var activePollCall: Call? = null

    private fun buildClient(readTimeoutSec: Long): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)

        val pin = prefs.tlsPinSha256
        if (pin.isNotBlank()) {
            val pinned = PinnedTlsFactory.create(pin)
            builder.sslSocketFactory(pinned.socketFactory, pinned.trustManager)
            builder.hostnameVerifier(pinned.hostnameVerifier)
        }
        return builder.build()
    }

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

    suspend fun healthCheck(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = requireBaseUrl()
            val req = Request.Builder().url("$base/healthz").get().build()
            buildClient(10).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                "连接成功（TLS 校验通过，HTTP ${resp.code}）"
            }
        }
    }

    suspend fun uploadPhoneTelemetry(payload: PhoneTelemetryDto): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            postJson("/api/v1/telemetry/phone", json.encodeToString(payload))
            Unit
        }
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
            val body = postJson("/api/v1/toy/state", jsonWithNulls.encodeToString(delta))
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
            if (liveHrBpm != null && liveHrBpm in 25..240) {
                append("&live_hr=").append(liveHrBpm)
            }
        }
        val req = Request.Builder()
            .url("$base/api/v1/toy/poll$qs")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        val call = buildClient(waitSec + 12L).newCall(req)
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
        buildClient(10).newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${text.take(160)}")
            return text
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
