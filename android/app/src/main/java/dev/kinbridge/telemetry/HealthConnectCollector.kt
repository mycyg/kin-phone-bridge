package dev.kinbridge.telemetry

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import dev.kinbridge.network.networkResult
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassTheme
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.*

class HealthRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LivingGlassTheme {
                Column(Modifier.fillMaxSize().background(LivingGlassTheme.colors.canvas).systemBarsPadding()
                    .verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp)) {
                    Words("同步日常健康", style = type.title2)
                    Words("Kin 会通过中继将今天的步数，以及近 24 小时的睡眠、静息心率、心率、血氧和运动记录同步到电脑。", style = type.body)
                    Words("你可以选择授权项目。后台同步需要允许后台读取。你可以在「${HousePage.PHONE.label}」中关闭同步，或在 Health Connect 中撤销权限。", style = type.body)
                    LivingGlassButton("知道了", { finish() })
                }
            }
        }
    }
}

internal class HealthConnectPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("kin_health_connect", Context.MODE_PRIVATE)
    // Permission names only. A reduced set invalidates the previous server snapshot
    // even when there are no remaining readings to replace it.
    var readGrants: Set<String>
        get() = prefs.getStringSet("read_grants", emptySet()).orEmpty()
        set(value) = prefs.edit().putStringSet("read_grants", value).apply()
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(value) = prefs.edit().putBoolean("enabled", value).apply()
}

internal data class Reading(val value: Double, val time: Instant)
internal data class HealthPeriod(val start: Instant, val end: Instant)

internal fun healthSnapshotJson(
    now: Instant, date: LocalDate, steps: Long? = null, sleep: HealthPeriod? = null,
    restingHeartRate: Reading? = null, heartRate: Reading? = null, oxygenSaturation: Reading? = null,
    activity: HealthPeriod? = null, kind: String? = null,
): String? {
    val metrics = buildJsonObject {
        if (steps != null) putJsonObject("steps") {
            put("value", steps)
            put("sampledAt", now.toString())
            put("date", date.toString())
        }
        if (sleep != null) putJsonObject("sleep") {
            put("start", sleep.start.toString())
            put("end", sleep.end.toString())
            put("durationMinutes", Duration.between(sleep.start, sleep.end).toMinutes())
            put("sampledAt", sleep.end.toString())
        }
        fun reading(key: String, sample: Reading?) {
            if (sample != null) putJsonObject(key) {
                put("value", sample.value)
                put("sampledAt", sample.time.toString())
            }
        }
        reading("restingHeartRate", restingHeartRate)
        reading("heartRate", heartRate)
        reading("oxygenSaturation", oxygenSaturation)
        if (activity != null && kind != null) putJsonObject("activity") {
            put("start", activity.start.toString())
            put("end", activity.end.toString())
            put("kind", kind)
        }
    }
    if (metrics.isEmpty()) return null
    return buildJsonObject {
        put("captured_at", now.toString())
        put("source", "health_connect")
        put("payload", metrics)
    }.toString()
}

internal class DailySnapshot(val json: String, val stillPermitted: suspend () -> Boolean)

internal object HealthConnectCollector {
    fun available(status: () -> Int): Boolean = try {
        status() == HealthConnectClient.SDK_AVAILABLE
    } catch (_: Exception) { false } catch (_: LinkageError) { false }

    fun client(context: Context): HealthConnectClient? = runCatching {
        if (available { HealthConnectClient.getSdkStatus(context) }) HealthConnectClient.getOrCreate(context) else null
    }.getOrNull()

    @OptIn(androidx.health.connect.client.feature.ExperimentalFeatureAvailabilityApi::class)
    fun permissions(client: HealthConnectClient) = buildSet {
        for (type in listOf(StepsRecord::class, SleepSessionRecord::class, RestingHeartRateRecord::class,
            HeartRateRecord::class, OxygenSaturationRecord::class, ExerciseSessionRecord::class)) {
            add(HealthPermission.getReadPermission(type))
        }
        if (runCatching {
                client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND)
            }.getOrNull() == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE) {
            add(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
        }
    }

    suspend fun collectIfReady(context: Context, onRevoked: suspend () -> Unit): DailySnapshot? {
        val prefs = HealthConnectPrefs(context)
        if (!prefs.enabled) return null
        val client = client(context)
        return networkResult {
            val granted = client?.permissionController?.getGrantedPermissions().orEmpty()
            val reads = granted - HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
            val previous = prefs.readGrants
            if (!reads.containsAll(previous)) onRevoked()
            if (previous != reads) prefs.readGrants = reads
            if (client == null || reads.isEmpty()) return@networkResult null
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val today = now.atZone(zone).toLocalDate()
            val day = TimeRangeFilter.between(today.atStartOfDay(zone).toInstant(), now)
            val recent = TimeRangeFilter.between(now.minus(Duration.ofDays(1)), now)
            val steps = if (HealthPermission.getReadPermission(StepsRecord::class) in granted) {
                networkResult {
                    client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), day))[StepsRecord.COUNT_TOTAL]
                }.getOrNull()
            } else null
            suspend fun <T : androidx.health.connect.client.records.Record> latest(type: kotlin.reflect.KClass<T>): T? {
                if (HealthPermission.getReadPermission(type) !in granted) return null
                return networkResult {
                    client.readRecords(ReadRecordsRequest(type, recent, ascendingOrder = false, pageSize = 1)).records.firstOrNull()
                }.getOrNull()
            }
            val exercise = latest(ExerciseSessionRecord::class)
            healthSnapshotJson(now, today, steps,
                latest(SleepSessionRecord::class)?.let { HealthPeriod(it.startTime, it.endTime) },
                latest(RestingHeartRateRecord::class)?.let { Reading(it.beatsPerMinute.toDouble(), it.time) },
                latest(HeartRateRecord::class)?.samples?.maxByOrNull { it.time }?.let { Reading(it.beatsPerMinute.toDouble(), it.time) },
                latest(OxygenSaturationRecord::class)?.let { Reading(it.percentage.value, it.time) },
                exercise?.let { HealthPeriod(it.startTime, it.endTime) },
                exercise?.let { exerciseKind(it.exerciseType) })?.let { json ->
                DailySnapshot(json) {
                    client.permissionController.getGrantedPermissions().containsAll(granted)
                }
            }
        }.onFailure { android.util.Log.w("KinHealth", "暂时读不到日常健康记录", it) }.getOrNull()
    }

    private fun exerciseKind(type: Int) = when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "walking"
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> "running"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> "cycling"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "swimming"
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "yoga"
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "strength_training"
        else -> "other"
    }
}
