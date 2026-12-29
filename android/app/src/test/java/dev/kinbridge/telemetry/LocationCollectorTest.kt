package dev.kinbridge.telemetry

import dev.kinbridge.data.LocationMode
import dev.kinbridge.telemetry.LocationCollector.HARD_STALE_DROP_MS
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
        assertNull(shape(false, time = now - HARD_STALE_DROP_MS - 1))
        assertEquals("network", shape(false, time = now - HARD_STALE_DROP_MS)?.provider)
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
