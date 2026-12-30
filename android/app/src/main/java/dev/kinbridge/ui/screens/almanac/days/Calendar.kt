package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.kinbridge.ui.Beats
import dev.kinbridge.ui.Cycle
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DayKind
import dev.kinbridge.ui.scene.OfflineAstronomy
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.floor
import kotlinx.coroutines.delay

/** The clock, once a minute, when the minute turns. */
@Composable
internal fun rememberMinute(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

internal fun dayOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
internal fun minuteOf(ms: Long, zone: ZoneId): Int = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().let { it.hour * 60 + it.minute }
internal fun timeOf(minute: Int): LocalTime = LocalTime.of(minute.coerceIn(0, 1439) / 60, minute.coerceIn(0, 1439) % 60)
internal val LocalTime.minuteOfDay: Int get() = hour * 60 + minute

/**
 * What kind of line an entry is. YOURS: you planned it. HERS: something of her own. DATE: a day one keeps. SPAN: several days with one
 * name. CYCLE: what comes round again. ROUTINE: what is fixed.
 */
internal enum class Family { YOURS, HERS, DATE, SPAN, CYCLE, ROUTINE }

private val written = setOf(DayKind.DAILY, DayKind.REMINDER, DayKind.SPAN)

internal fun DayItem.firstDay(zone: ZoneId): LocalDate? = start?.let { dayOf(it, zone) }
internal fun DayItem.lastDay(zone: ZoneId): LocalDate? = (end ?: start)?.let { dayOf(it, zone) }

internal fun DayItem.family(zone: ZoneId): Family = when {
    cycle != null -> Family.CYCLE
    end != null && lastDay(zone) != firstDay(zone) -> Family.SPAN
    kind == DayKind.ANNIVERSARY -> Family.DATE
    kind == DayKind.ROUTINE -> Family.ROUTINE
    kind in written -> Family.YOURS
    else -> Family.HERS
}

/** The minute it has on [day]; null for the whole day. A dream is known by its night, not by a minute. */
internal fun DayItem.minuteOn(day: LocalDate, zone: ZoneId): Int? =
    start?.takeIf { !allDay && kind != DayKind.DREAM && dayOf(it, zone) == day }?.let { minuteOf(it, zone) }

/** The one name of an entry that stays when its hour or its words change. */
internal val DayItem.id: String get() = (handles.daily ?: handles.reminder ?: handles.span ?: ref).raw

/** The next day on which something fixed comes, where the host did not say. */
internal fun Beats.nextDay(now: Long, zone: ZoneId): LocalDate {
    val here = Instant.ofEpochMilli(now).atZone(zone)
    val from = if (at > here.toLocalTime()) here.toLocalDate() else here.toLocalDate().plusDays(1)
    return (0L..6L).map(from::plusDays).first { days.isEmpty() || it.dayOfWeek in days }
}

/** What the calendar lets one change: a plan, a reminder, a stretch of days. */
internal val DayItem.isOwn: Boolean get() = cycle == null && (handles.daily != null || handles.reminder != null || handles.span != null)

// A month as six weeks

internal const val SheetDays = 42

/** The Monday on or before the first. */
internal fun YearMonth.sheetStart(): LocalDate = atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
internal fun YearMonth.sheetEnd(): LocalDate = sheetStart().plusDays(SheetDays - 1L)

private val FirstMonth = YearMonth.of(1970, 1)
internal const val MonthCount = 12 * 160
internal fun pageOf(month: YearMonth): Int = ChronoUnit.MONTHS.between(FirstMonth, month).toInt().coerceIn(0, MonthCount - 1)
internal fun monthAt(page: Int): YearMonth = FirstMonth.plusMonths(page.toLong())

/** Part of a stretch of days that lies in one week. */
@Immutable
internal data class Piece(val row: Int, val from: Int, val last: Int, val begins: Boolean, val ends: Boolean)

/** A stretch of days on the sheet that begins with [start], cut where a week ends. */
internal fun piecesOf(start: LocalDate, from: LocalDate, last: LocalDate): List<Piece> {
    val a = ChronoUnit.DAYS.between(start, from).toInt()
    val b = ChronoUnit.DAYS.between(start, last).toInt()
    return (0 until SheetDays / 7).mapNotNull { row ->
        val first = maxOf(a, row * 7)
        val end = minOf(b, row * 7 + 6)
        if (first > end) null else Piece(row, first - row * 7, end - row * 7, begins = first == a, ends = end == b)
    }
}

/** Several days with one name. [isLoose]: its ends can be pulled. */
@Immutable
internal data class Stretch(val id: String, val from: LocalDate, val last: LocalDate, val isLoose: Boolean, val isDraft: Boolean = false)

/** Days of a period: those on which it was here, and those on which it is likely. */
@Immutable
internal data class Tide(val from: LocalDate, val last: LocalDate, val isLikely: Boolean)

internal enum class Mark { YOURS, HERS, DATE }

/** All that a sheet shows beside its numbers. */
@Immutable
internal data class MonthNotes(
    val marks: Map<LocalDate, List<Mark>> = emptyMap(), val counts: Map<LocalDate, Int> = emptyMap(), val stretches: List<Stretch> = emptyList(),
    val tides: List<Tide> = emptyList(),
) {
    fun has(mark: Mark, month: YearMonth) = marks.any { (day, all) -> mark in all && day in month.sheetStart()..month.sheetEnd() }
    fun hasTide(month: YearMonth) = tides.any { it.from <= month.sheetEnd() && it.last >= month.sheetStart() }
}

/** Something without a sensible end must not be counted for ever. */
private const val LongestCounted = 1_100L

/** Several days have their ribbon, a period its own colour, and what comes every day is no news on any. */
internal fun notesOf(items: List<DayItem>, cycles: List<Cycle>, today: LocalDate, zone: ZoneId): MonthNotes {
    val marks = HashMap<LocalDate, MutableSet<Mark>>()
    val counts = HashMap<LocalDate, Int>()
    val stretches = ArrayList<Stretch>()
    for (item in items) {
        val first = item.firstDay(zone) ?: continue
        val last = item.lastDay(zone) ?: first
        val family = item.family(zone)
        if (family == Family.SPAN) stretches += Stretch(item.id, first, last, isLoose = item.handles.span != null)
        for (i in 0..ChronoUnit.DAYS.between(first, last).coerceAtMost(LongestCounted)) counts.merge(first.plusDays(i), 1, Int::plus)
        val mark = when (family) {
            Family.YOURS -> Mark.YOURS
            Family.HERS -> Mark.HERS
            Family.DATE -> Mark.DATE
            else -> null
        } ?: continue
        marks.getOrPut(first, ::HashSet) += mark
    }
    return MonthNotes(marks.mapValues { it.value.sorted() }, counts, stretches, tidesOf(cycles, today))
}

internal fun tidesOf(cycles: List<Cycle>, today: LocalDate): List<Tide> = cycles.filter { it.isPeriod }.flatMap { cycle ->
    val was = cycle.history.map { Tide(it, it.plusDays(cycle.stays - 1L), isLikely = false) }
    val from = cycle.from ?: cycle.next
    val to = cycle.to ?: cycle.next
    if (cycle.resting || from == null || to == null || to < today) was else was + Tide(from, to, isLikely = true)
}

/** The moons of a sheet, by the place of their day on it: on the four days of a month when it changes its quarter. 0 new, .25, .5 full, .75. */
internal fun moonsOf(month: YearMonth, zone: ZoneId): Map<Int, Float> {
    val dayBefore = month.sheetStart().minusDays(1)
    val phases = List(SheetDays + 2) { OfflineAstronomy.moonPhase(dayBefore.plusDays(it.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()).phase }
    return (0 until SheetDays).mapNotNull { i -> moonTurn(phases[i], phases[i + 1], phases[i + 2])?.let { i to it } }.toMap()
}

/** The quarter that begins nearest to [here], if that is not nearer to the noon before or after. */
private fun moonTurn(before: Double, here: Double, after: Double): Float? {
    fun quarter(of: Double) = floor(of * 4 + 1e-9) / 4
    fun whole(of: Double) = (of % 1 + 1) % 1
    val a = quarter(before)
    val b = quarter(here)
    val c = quarter(after)
    return when {
        a != b && whole(here - b) <= whole(b - before) -> b.toFloat()
        b != c && whole(c - here) < whole(after - c) -> c.toFloat()
        else -> null
    }
}
