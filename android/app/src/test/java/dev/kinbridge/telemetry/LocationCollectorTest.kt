package dev.kinbridge.telemetry

import dev.kinbridge.data.AppPrefs
import dev.kinbridge.data.LocationMode
import dev.kinbridge.network.httpFixture
import dev.kinbridge.network.inMemoryPreferences
import kotlinx.coroutines.test.runTest
import dev.kinbridge.network.BridgeClient
import dev.kinbridge.network.DeviceStateDto
import dev.kinbridge.network.LocationStateDto
import dev.kinbridge.telemetry.LocationCollector.geocodeCellKey
import dev.kinbridge.telemetry.LocationCollector.isGeoCacheValid
import dev.kinbridge.telemetry.LocationCollector.resolveEffectiveWantFine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class LocationCollectorTest {
    private val now = 1_700_000_000_000L
    private val fields = GeocodeFields("示例市", "示例区", "示例路88号", "示例园区")

    private fun shape(fine: Boolean, provider: String? = "network", time: Long = now) =
        LocationCollector.shapeLocationDto(12.345678, -23.456789, provider, 20, time, now, fine, fields, "UTC")

    @Test fun switchingOffTelemetryRevokesBothAndStopsLiveHrEvenWhenIndividualSettingsStayOn() = runTest {
        val storage = inMemoryPreferences()
        storage.edit().putString("phone_token", "t".repeat(32)).apply()
        val prefs = AppPrefs(storage).apply {
            baseUrl = "https://bridge.test"
            locationMode = LocationMode.FINE
            shareHeartRate = true
            telemetryEnabled = false
        }
        val requests = mutableListOf<okhttp3.Request>()
        val client = BridgeClient(prefs, httpFixture { requests += it; 200 to "{}" })
        client.revokeSharing(location = true, health = true).getOrThrow()
        client.pollToy(null, bleConnected = true, bleName = null, liveHrBpm = 78)
        assertNull(requests.last().url.queryParameter("live_hr"))
        val revoke = requests.first()
        assertEquals("/api/v1/telemetry/revoke", revoke.url.encodedPath)
        val body = okio.Buffer().apply { requireNotNull(revoke.body).writeTo(this) }.readUtf8()
        assertEquals(Json.parseToJsonElement("""{"location_mode":"off","health_shared":false}"""), Json.parseToJsonElement(body))
        prefs.telemetryEnabled = true
        client.revokeSharing(location = true, health = true).getOrThrow()
        assertEquals(2, requests.size)
        client.pollToy(null, bleConnected = true, bleName = null, liveHrBpm = 78)
        assertEquals("78", requests.last().url.queryParameter("live_hr"))
    }

    @Test fun contextUsesLocalPlacesAndSendsOnlyTheTagAlongsideThePermittedSnapshot() {
        val device = DeviceStateDto(80, false, "none", true, false, "normal", false, "wifi", false)
        val fix = checkNotNull(shape(false))
        val home = PlaceRadius(fix.lat, fix.lon, 500)
        val tag = dailyContext(device, 9, fix, home, null, false)
        assertEquals("home", tag)
        assertEquals("available", dailyContext(device, 9, null, home, null, false))
        assertEquals("busy", dailyContext(device.copy(dndActive = true), 9, fix, home, null, false))
        val sent = phoneSnapshot(fix.updatedAt, device, null, LocationMode.COARSE, true, fix).copy(contextTag = tag)
        val wire = Json.parseToJsonElement(BridgeClient.json.encodeToString(sent)).jsonObject
        assertEquals("home", wire.getValue("context_tag").jsonPrimitive.content)
        assertFalse(wire.toString().contains("ssid", ignoreCase = true))
        assertFalse(wire.toString().contains("metres"))
    }

    @Test fun uploadDistinguishesRevocationFromTemporaryMissingFix() {
        val device = DeviceStateDto(80, false, "none", true, false, "normal", false, "wifi", false)
        val fix = checkNotNull(shape(true))
        fun wire(mode: LocationMode, granted: Boolean, location: LocationStateDto?) = Json.parseToJsonElement(
            BridgeClient.json.encodeToString(phoneSnapshot(fix.updatedAt, device, null, mode, granted, location)),
        ).jsonObject
        val off = wire(LocationMode.OFF, true, fix)
        val denied = wire(LocationMode.FINE, false, fix)
        assertEquals("off", off.getValue("location_status").jsonPrimitive.content)
        assertEquals("permission_denied", denied.getValue("location_status").jsonPrimitive.content)
        assertFalse("location" in off || "location" in denied)
        assertEquals("unavailable", wire(LocationMode.COARSE, true, null).getValue("location_status").jsonPrimitive.content)
        val on = wire(LocationMode.FINE, true, fix)
        assertEquals("available", on.getValue("location_status").jsonPrimitive.content)
        assertEquals(fix.street, on.getValue("location").jsonObject.getValue("street").jsonPrimitive.content)
    }

    @Test
    fun coarseFixIsRoundedAndStripsStreetAndPoiEvenForRichAddress() {
        val dto = checkNotNull(shape(false))
        assertEquals(12.35, dto.lat, 0.0)
        assertEquals(-23.46, dto.lon, 0.0)
        assertEquals("coarse", dto.precisionMode)
        assertEquals(fields.city, dto.city)
        assertEquals(fields.district, dto.district)
        assertNull(dto.street)
        assertNull(dto.poi)
    }

    @Test
    fun fineFixUsesFiveDecimalsAndWireTimestampIsTheTimeOfTheFix() {
        val dto = checkNotNull(shape(true, "gps", now - 1_000))
        assertEquals(12.34568, dto.lat, 0.0)
        assertEquals(-23.45679, dto.lon, 0.0)
        assertEquals(fields.street, dto.street)
        assertEquals(fields.poi, dto.poi)
        val json = Json.parseToJsonElement(Json.encodeToString(dto)).jsonObject
        assertEquals("fine", json.getValue("precision_mode").jsonPrimitive.content)
        assertEquals("20", json.getValue("accuracy_m").jsonPrimitive.content)
        val updated = OffsetDateTime.parse(json.getValue("updated_at").jsonPrimitive.content)
        assertEquals(now - 1_000, updated.toInstant().toEpochMilli())
    }

    @Test
    fun geocoderCleansMunicipalityAndRemovesDuplicateOrNumericFeatures() {
        fun address(feature: String, fine: Boolean = true) = LocationCollector.extractAddressFields(
            null, " 示例市 ", null, "示例区", "示例路", "88号", feature, fine,
        )
        assertEquals(fields, address("示例园区"))
        assertEquals(GeocodeFields("示例市", "示例区"), address("示例园区", false))
        for (feature in listOf("88", "88号", "示例路88号", "示例市", "示例区", "示例路")) {
            assertNull(address(feature).poi)
        }
    }

    @Test
    fun permissionAndPowerConditionsDemoteFineWithoutChangingThePreference() {
        val fine = LocationMode.FINE
        assertFalse(resolveEffectiveWantFine(fine, true, 15, false, false))
        assertTrue(resolveEffectiveWantFine(fine, true, 16, false, false))
        assertTrue(resolveEffectiveWantFine(fine, true, 12, true, false))
        assertFalse(resolveEffectiveWantFine(fine, true, 95, true, true))
        assertFalse(resolveEffectiveWantFine(fine, false, 95, false, false))
        assertFalse(resolveEffectiveWantFine(LocationMode.COARSE, true, 95, false, false))
        assertFalse(resolveEffectiveWantFine(LocationMode.OFF, true, 95, false, false))
        assertEquals(LocationMode.OFF, LocationMode.fromWire(null))
    }

    @Test
    fun staleFixesAreDroppedAndProvidersAreNormalized() {
        assertNull(shape(false, time = now - 6L * 3600_000L - 1))
        assertEquals("network", shape(false, time = now - 6L * 3600_000L)?.provider)
        for (provider in listOf("gps", "network", "passive", "fused")) {
            assertEquals(provider, shape(true, provider)?.provider)
        }
        assertEquals("unknown", shape(false, "other")?.provider)
        assertEquals("unknown", shape(false, null)?.provider)
    }

    @Test
    fun geocodeCacheIsScopedToPrecisionCellAndSixHours() {
        val coarse = geocodeCellKey("coarse", 12.345678, 23.456789)
        val fine = geocodeCellKey("fine", 12.345678, 23.456789)
        assertEquals("coarse:12.35,23.46", coarse)
        assertEquals("fine:12.346,23.457", fine)
        assertTrue(isGeoCacheValid(coarse, now - 21_599_999, coarse, now))
        assertFalse(isGeoCacheValid(coarse, now - 21_600_000, coarse, now))
        assertFalse(isGeoCacheValid(coarse, now, fine, now))
        assertFalse(isGeoCacheValid(null, now, fine, now))
    }
}
