package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/** A letter can wait for a year at the most. */
internal const val YearAhead = 365

/** Hours of daylight on [date], from how high the sun gets there. */
internal fun daylightOn(date: LocalDate, latitude: Double): Double {
    val tilt = 0.4091 * sin(2 * PI * (date.dayOfYear - 1 - 79.7) / 365.24)
    val north = Math.toRadians(latitude.coerceIn(-89.0, 89.0))
    val half = (sin(-0.01454) - sin(north) * sin(tilt)) / (cos(north) * cos(tilt))
    return 24 / PI * acos(half.coerceIn(-1.0, 1.0))
}

/** A turning of the sun: its month, and the constant of the usual rule of thumb for this century. */
private class Turning(val name: String, val month: Int, private val constant: Double) {
    fun on(year: Int): Int = (year % 100 * 0.2422 + constant).toInt() - year % 100 / 4
}

private val turnings = listOf(Turning("春分", 3, 20.646), Turning("夏至", 6, 21.37), Turning("冬至", 12, 21.94))

/** Days of the moon are written down: reckoned out they are a day off when the new moon falls on midnight, as in 2027. */
private val ofTheMoon: Map<LocalDate, String> = buildMap {
    fun name(name: String, vararg days: String) = days.forEach { put(LocalDate.parse(it), name) }
    name("春节", "2027-02-06", "2028-01-26", "2029-02-13", "2030-02-03", "2031-01-23", "2032-02-11", "2033-01-31", "2034-02-19", "2035-02-08", "2036-01-28")
    name("中秋", "2027-09-15", "2028-10-03", "2029-09-22", "2030-09-12", "2031-10-01", "2032-09-19", "2033-09-08", "2034-09-27", "2035-09-16", "2036-10-04")
}

/** A day with a name, so many days [ahead]. */
@Immutable
internal data class NamedDay(val date: LocalDate, val name: String, val ahead: Int)

/** What the year after [today] has: 春节, 春分, 夏至, 中秋, 冬至, as they come. */
internal fun namedDays(today: LocalDate): ImmutableList<NamedDay> = (1..YearAhead).mapNotNull { ahead ->
    val date = today.plusDays(ahead.toLong())
    val name = ofTheMoon[date] ?: turnings.firstOrNull { it.month == date.monthValue && it.on(date.year) == date.dayOfMonth }?.name
    name?.let { NamedDay(date, it, ahead) }
}.toImmutableList()
