package dev.kinbridge.telemetry

import dev.kinbridge.network.DeviceStateDto
import dev.kinbridge.network.LocationStateDto
import kotlin.math.*

internal data class PlaceRadius(val lat: Double, val lon: Double, val metres: Int) {
    fun includes(fix: LocationStateDto): Boolean {
        val north = (lat - fix.lat) * 111320
        val east = (lon - fix.lon) * 111320 * cos(Math.toRadians(lat))
        return hypot(north, east) <= metres
    }
}

internal fun dailyContext(device: DeviceStateDto, hour: Int, fix: LocationStateDto?,
                          home: PlaceRadius?, office: PlaceRadius?, moving: Boolean): String = when {
    device.locked && device.charging && (hour >= 22 || hour < 6) -> "sleep-prep"
    device.dndActive -> "busy"
    moving -> "commute"
    fix != null && home?.includes(fix) == true -> "home"
    fix != null && office?.includes(fix) == true -> "office"
    else -> "available"
}
