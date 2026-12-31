package dev.kinbridge.telemetry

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

    @Test fun missingProviderDoesNotBreakTelemetry() {
        assertFalse(HealthConnectCollector.available { 1 })
        assertFalse(HealthConnectCollector.available { throw SecurityException() })
        assertFalse(HealthConnectCollector.available { throw NoClassDefFoundError() })
    }
}
