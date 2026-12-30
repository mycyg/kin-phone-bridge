package dev.kinbridge.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.data.LocationMode
import dev.kinbridge.network.DeviceStateDto
import dev.kinbridge.network.LocationStateDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt

@Serializable
data class GeocodeFields(
    val city: String? = null,
    val district: String? = null,
    val street: String? = null,
    val poi: String? = null,
)

object LocationCollector {
    const val HARD_STALE_DROP_MS = 6 * 3_600_000L
    private const val GEO_TTL_MS = 6 * 3_600_000L
    private const val FINE_REUSE_MAX_AGE_MS = 10 * 60_000L
    private const val FINE_MIN_ACTIVE_GAP_MS = 12 * 60_000L
    private const val FINE_MAX_ACCURACY_M = 120f
    private const val COARSE_MAX_AGE_MS = 45 * 60_000L

    fun roundCoord(value: Double, decimals: Int): Double {
        val scale = 10.0.pow(decimals)
        return round(value * scale) / scale
    }

    fun resolveEffectiveWantFine(
        mode: LocationMode,
        hasFinePerm: Boolean,
        batteryPct: Int,
        charging: Boolean,
        powerSaveMode: Boolean,
    ): Boolean = mode == LocationMode.FINE && hasFinePerm && (batteryPct > 15 || charging) && !powerSaveMode

    fun geocodeCellKey(precisionMode: String, lat: Double, lon: Double): String {
        val decimals = if (precisionMode == "fine") 3 else 2
        return "$precisionMode:${roundCoord(lat, decimals)},${roundCoord(lon, decimals)}"
    }

    fun isGeoCacheValid(cachedCell: String?, cachedAtMs: Long, targetCell: String, nowMs: Long): Boolean =
        cachedCell == targetCell && nowMs - cachedAtMs in 0 until GEO_TTL_MS

    fun extractAddressFields(
        locality: String?, adminArea: String?, subLocality: String?, subAdminArea: String?,
        thoroughfare: String?, subThoroughfare: String?, featureName: String?, fine: Boolean,
    ): GeocodeFields {
        fun clean(raw: String?) = raw?.trim()?.takeIf { it.isNotEmpty() }
        val city = clean(locality) ?: clean(adminArea)
        val district = clean(subLocality) ?: clean(subAdminArea)
        if (!fine) return GeocodeFields(city, district)
        val road = clean(thoroughfare)
        val number = clean(subThoroughfare)
        val street = listOfNotNull(road, number).joinToString("").ifEmpty { null }
        val poi = clean(featureName)?.takeUnless {
            it.all(Char::isDigit) || it in listOf(city, district, street, road, number)
        }
        return GeocodeFields(city, district, street, poi)
    }

    fun shapeLocationDto(
        rawLat: Double, rawLon: Double, rawProvider: String?, accuracyM: Int?,
        fixTimeMs: Long, nowMs: Long, effectiveFine: Boolean, geoFields: GeocodeFields?, tzId: String,
    ): LocationStateDto? {
        if (nowMs - fixTimeMs > HARD_STALE_DROP_MS) return null
        val decimals = if (effectiveFine) 5 else 2
        val provider = rawProvider?.lowercase()?.takeIf { it in setOf("fused", "gps", "network", "passive") }
        val timestamp = if (fixTimeMs > nowMs + 60_000L) nowMs else fixTimeMs
        return LocationStateDto(
            lat = roundCoord(rawLat, decimals),
            lon = roundCoord(rawLon, decimals),
            precisionMode = if (effectiveFine) "fine" else "coarse",
            provider = provider ?: "unknown",
            accuracyM = accuracyM?.coerceIn(0, 100_000),
            city = geoFields?.city?.take(80),
            district = geoFields?.district?.take(80),
            street = if (effectiveFine) geoFields?.street?.take(120) else null,
            poi = if (effectiveFine) geoFields?.poi?.take(120) else null,
            tz = tzId,
            updatedAt = Instant.ofEpochMilli(timestamp).atZone(ZoneId.of(tzId))
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
        )
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    suspend fun collect(
        context: Context,
        prefs: AppPrefs,
        device: DeviceStateDto,
        nowMs: Long = System.currentTimeMillis(),
        onMovement: (Boolean) -> Unit = {},
    ): LocationStateDto? {
        val mode = prefs.locationMode
        if (mode == LocationMode.OFF) return null
        if (!hasPermission(context)) return null
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        if (!LocationManagerCompat.isLocationEnabled(lm)) return null
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wantFine = resolveEffectiveWantFine(mode, fine, device.batteryPct, device.charging, power.isPowerSaveMode)
        val precise = if (wantFine) fineFix(lm, prefs, nowMs) else null
        val fix = precise ?: coarseFix(lm, nowMs) ?: return null
        if (nowMs - fix.time > HARD_STALE_DROP_MS) return null
        onMovement(fix.hasSpeed() && fix.speed >= 2f && nowMs - fix.time < FINE_REUSE_MAX_AGE_MS)
        val fields = geocode(context, prefs, fix, precise != null, nowMs)
        return shapeLocationDto(
            fix.latitude, fix.longitude, fix.provider,
            if (fix.hasAccuracy()) fix.accuracy.roundToInt() else null,
            fix.time, nowMs, precise != null, fields, ZoneId.systemDefault().id,
        )
    }

    @SuppressLint("MissingPermission")
    private fun cached(lm: LocationManager, provider: String): Location? =
        runCatching { lm.getLastKnownLocation(provider) }.getOrNull()

    private fun enabled(lm: LocationManager, provider: String) =
        runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)

    private suspend fun fineFix(lm: LocationManager, prefs: AppPrefs, now: Long): Location? {
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }
        (providers + LocationManager.NETWORK_PROVIDER).mapNotNull { cached(lm, it) }
            .filter {
                now - it.time <= FINE_REUSE_MAX_AGE_MS &&
                    (if (it.hasAccuracy()) it.accuracy <= FINE_MAX_ACCURACY_M else it.provider in providers)
            }
            .maxByOrNull { it.time }?.let { return it }
        val provider = providers.firstOrNull { enabled(lm, it) } ?: return null
        synchronized(this) {
            if (now - prefs.lastFineActiveAttemptMs < FINE_MIN_ACTIVE_GAP_MS) return null
            prefs.lastFineActiveAttemptMs = now
        }
        return requestSingleFix(lm, provider, 5_000L)
    }

    private suspend fun coarseFix(lm: LocationManager, now: Long): Location? {
        val recent = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { cached(lm, it) }
            .filter { now - it.time <= HARD_STALE_DROP_MS }
            .maxByOrNull { it.time }
        if (recent != null && now - recent.time <= COARSE_MAX_AGE_MS) return recent
        if (!enabled(lm, LocationManager.NETWORK_PROVIDER)) return recent
        return requestSingleFix(lm, LocationManager.NETWORK_PROVIDER, 3_000L) ?: recent
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun requestSingleFix(lm: LocationManager, provider: String, timeout: Long): Location? =
        withTimeoutOrNull(timeout) {
            val signal = androidx.core.os.CancellationSignal()
            try {
                suspendCancellableCoroutine<Location?> { cont ->
                    LocationManagerCompat.getCurrentLocation(lm, provider, signal, Dispatchers.IO.asExecutor()) {
                        cont.resume(it)
                    }
                }
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } finally {
                signal.cancel()
            }
        }

    private suspend fun geocode(
        context: Context, prefs: AppPrefs, fix: Location, fine: Boolean, now: Long,
    ): GeocodeFields? {
        val key = geocodeCellKey(if (fine) "fine" else "coarse", fix.latitude, fix.longitude)
        if (isGeoCacheValid(prefs.lastGeoCell, prefs.lastGeoAtMs, key, now)) {
            val json = prefs.lastGeoJson
            if (json != null) runCatching { Json.decodeFromString<GeocodeFields>(json) }.getOrNull()?.let { return it }
        }
        try {
            if (!Geocoder.isPresent()) return null
            val address = withTimeoutOrNull(2_500L) {
                val geocoder = Geocoder(context, Locale.SIMPLIFIED_CHINESE)
                lookup(geocoder, fix.latitude, fix.longitude)
            } ?: return null
            val fields = extractAddressFields(
                address.locality, address.adminArea, address.subLocality, address.subAdminArea,
                address.thoroughfare, address.subThoroughfare, address.featureName, fine,
            )
            if (fields == GeocodeFields()) return null
            prefs.lastGeoCell = key
            prefs.lastGeoJson = Json.encodeToString(fields)
            prefs.lastGeoAtMs = now
            return fields
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun lookup(geocoder: Geocoder, lat: Double, lon: Double): Address? =
        suspendCancellableCoroutine { cont ->
            if (Build.VERSION.SDK_INT >= 33) {
                geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) = cont.resume(addresses.firstOrNull())
                    override fun onError(errorMessage: String?) = cont.resume(null)
                })
            } else {
                // Legacy Geocoder can block past the timeout. A late answer is discarded.
                Dispatchers.IO.asExecutor().execute {
                    cont.resume(runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull())
                }
            }
        }
}
