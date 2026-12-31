package dev.kinbridge.telemetry

import dev.kinbridge.data.AppPrefs
import dev.kinbridge.network.BridgeClient
import dev.kinbridge.network.httpFixture
import dev.kinbridge.network.inMemoryPreferences
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class HealthConnectCollectorTest {
    private val now = Instant.parse("2026-12-31T01:00:00Z")
    private val date = LocalDate.parse("2026-12-31")

    @Test fun serverContract() {
        val snapshot = healthSnapshotJson(now, date, 6420, HealthPeriod(now.minusSeconds(430 * 60L), now),
            Reading(62.0, now), Reading(74.0, now), Reading(98.0, now), HealthPeriod(now.minusSeconds(60), now), "walking")
        val expected = """{"captured_at":"$now","source":"health_connect","payload":{
            "steps":{"value":6420,"sampledAt":"$now","date":"2026-12-31"},
            "sleep":{"start":"2026-12-30T17:50:00Z","end":"$now","durationMinutes":430,"sampledAt":"$now"},
            "restingHeartRate":{"value":62.0,"sampledAt":"$now"},
            "heartRate":{"value":74.0,"sampledAt":"$now"},
            "oxygenSaturation":{"value":98.0,"sampledAt":"$now"},
            "activity":{"start":"2026-12-31T00:59:00Z","end":"$now","kind":"walking"}}}"""
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(snapshot!!))
    }

    @Test fun emptyIsSkippedButZeroStepsAreReal() {
        assertNull(healthSnapshotJson(now, date))
        assertEquals("""{"captured_at":"$now","source":"health_connect","payload":{"steps":{"value":0,"sampledAt":"$now","date":"$date"}}}""",
            healthSnapshotJson(now, date, steps = 0))
    }

    @Test fun revokingDailyHealthWithWatchStillOnRemovesThePreviousSnapshot() = runTest {
        val storage = inMemoryPreferences()
        val token = "t".repeat(32)
        storage.edit().putString("phone_token", token).apply()
        val prefs = AppPrefs(storage).apply { baseUrl = "https://bridge.test"; shareHeartRate = true }
        val requests = mutableListOf<okhttp3.Request>()
        var enabled = true
        val client = BridgeClient(prefs, httpFixture { requests += it; 200 to "{}" }) { enabled }
        suspend fun upload(check: suspend () -> Boolean) =
            client.uploadHealthSnapshot(prefs.baseUrl, token, "", healthSnapshotJson(now, date, 42)!!, check).getOrThrow()
        upload { false }
        prefs.telemetryEnabled = false
        upload { true }
        prefs.telemetryEnabled = true
        upload { enabled = false; true }
        upload { true }
        assertTrue(requests.isEmpty())
        client.revokeSharing(false, false, daily = true).getOrThrow()
        assertEquals("/api/v1/telemetry/revoke", requests.single().url.encodedPath)
        assertEquals("""{"health_shared":false}""", okio.Buffer().apply { requests.single().body!!.writeTo(this) }.readUtf8())
        enabled = true
        client.revokeSharing(false, false, daily = true).getOrThrow()
        upload { true }
        assertEquals(2, requests.size)
        assertEquals("/api/v1/telemetry/health", requests.last().url.encodedPath)
        client.revokeSharing(false, false, permissionLost = true).getOrThrow()
        assertEquals("/api/v1/telemetry/revoke", requests.last().url.encodedPath)
    }

    @Test fun missingProviderDoesNotBreakTelemetry() {
        assertFalse(HealthConnectCollector.available { 1 })
        assertFalse(HealthConnectCollector.available { throw SecurityException() })
        assertFalse(HealthConnectCollector.available { throw NoClassDefFoundError() })
    }
}
