package dev.kinbridge.ui.screens.almanac.days

import dev.kinbridge.ui.Cycle
import dev.kinbridge.ui.CycleNote
import dev.kinbridge.ui.DayHandles
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DayKind
import dev.kinbridge.ui.DaysState
import dev.kinbridge.ui.Ref
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class StruckTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private fun day(text: String) = LocalDate.parse(text)
    private fun Cycle.with(vararg days: String) = copy(history = persistentListOf(*days.map(::day).toTypedArray()))
    private val period = Cycle(
        Ref("c"), "生理期", isPeriod = true, history = persistentListOf(day("2026-11-09"), day("2026-12-07")), next = day("2027-01-04"),
        from = day("2027-01-02"), to = day("2027-01-06"), length = 28, usual = 28, lasts = 5,
    )

    @Test fun aDayStruckOutCountsNoLonger() {
        val meant = period.with("2026-11-09", "2026-12-07", "2026-12-30").asMeant(setOf(Struck.nameOf(period.ref, day("2026-12-30"))))
        assertEquals(listOf(day("2026-11-09"), day("2026-12-07")), meant.history)
        assertEquals(listOf(day("2027-01-04"), day("2027-01-02"), day("2027-01-06")), listOf(meant.next, meant.from, meant.to))
    }

    @Test fun twoBeginningsCloseTogetherAreOne() {
        assertEquals(listOf(day("2026-11-09"), day("2026-12-07")), period.with("2026-11-09", "2026-12-07", "2026-12-09").asMeant(emptySet()).history)
        assertSame("nothing to correct", period, period.asMeant(emptySet()))
    }

    @Test fun whatTheCalendarWroteForItMovesAlong() {
        val told = period.with("2026-11-09", "2026-12-07", "2026-12-30").copy(next = day("2027-01-27"))
        val at = day("2027-01-25").atTime(9, 30).atZone(zone).toInstant().toEpochMilli()
        val line = DayItem(Ref("r"), DayKind.CYCLE, "生理期", at, null, allDay = false, cycle = CycleNote("生理期", true, told.next), handles = DayHandles(cycle = period.ref))
        val days = DaysState(items = persistentListOf(line), cycles = persistentListOf(told)).asMeant(setOf(Struck.nameOf(period.ref, day("2026-12-30"))))
        assertEquals(day("2027-01-04"), days.items.single().cycle?.expected)
        assertEquals(day("2027-01-02"), days.items.single().firstDay(zone))
        val never = DaysState(items = persistentListOf(line), cycles = persistentListOf(told.with("2026-12-30").copy(next = told.next))).asMeant(setOf(Struck.nameOf(period.ref, day("2026-12-30"))))
        assertEquals("nothing is foretold without a beginning", 0, never.items.size)
    }
}
