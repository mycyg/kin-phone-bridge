package dev.kinbridge.ui

import java.time.*

object DaylightBandMath {
    fun fraction(hour: Float) = (hour / 24f).coerceIn(0f, 1f)
    fun wrap(hour: Float) = ((hour % 24f) + 24f) % 24f
    fun scrub(x: Float, width: Float) = if (width > 0) wrap(24f * x / width) else 0f
    fun hour(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().toSecondOfDay() / 3600f

    fun hourAt(at: String?, date: LocalDate, zone: ZoneId): Float? {
        if (at == null) return null
        at.toFloatOrNull()?.takeIf { it in 0f..24f }?.let { return it }
        runCatching { LocalTime.parse(at) }.getOrNull()?.let { return it.toSecondOfDay() / 3600f }
        val local = at.toLongOrNull()?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
            ?: runCatching { OffsetDateTime.parse(at).atZoneSameInstant(zone).toLocalDateTime() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(at) }.getOrNull()
        return local?.takeIf { it.toLocalDate() == date }?.toLocalTime()?.toSecondOfDay()?.div(3600f)
    }

    data class Span(val left: Float, val right: Float)
    // A moon already above the horizon at midnight sets before it rises again.
    fun spans(rise: Float?, set: Float?, alwaysUp: Boolean = false): List<Span> {
        if (rise == null && set == null) return if (alwaysUp) listOf(Span(0f, 1f)) else emptyList()
        val a = fraction(rise ?: 0f)
        val b = fraction(set ?: 24f)
        return if (a <= b) listOf(Span(a, b)) else listOf(Span(0f, b), Span(a, 1f))
    }

    data class Cluster(val center: Float, val count: Int)
    fun cluster(hours: List<Float>, minGap: Float): List<Cluster> {
        val result = mutableListOf<Cluster>()
        for (hour in hours.sorted()) {
            val x = fraction(hour)
            val last = result.lastOrNull()
            if (last == null || x - last.center >= minGap) result += Cluster(x, 1)
            else result[result.lastIndex] = Cluster(last.center + (x - last.center) / (last.count + 1), last.count + 1)
        }
        return result
    }
}
