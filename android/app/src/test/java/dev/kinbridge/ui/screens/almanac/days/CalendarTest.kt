package dev.kinbridge.ui.screens.almanac.days

import dev.kinbridge.ui.Beats
import dev.kinbridge.ui.Fixtures
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.on
import dev.kinbridge.ui.withSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlinx.collections.immutable.toImmutableSet

class CalendarTest {
    private val zone = Fixtures.zone
    private val today = Fixtures.today
    private val days = Fixtures.asked.first { it.route == "calendar" }.let { KinUiState().withSection(it.route, it.data(), Fixtures.now, it.query, zone).days }

    @Test fun aMonthIsSixWeeksFromMondayToSunday() {
        for (month in listOf(YearMonth.of(2026, 12), YearMonth.of(2027, 2), YearMonth.of(2024, 2), YearMonth.of(2027, 8))) {
            assertEquals(DayOfWeek.MONDAY, month.sheetStart().dayOfWeek)
            assertTrue(month.sheetStart() <= month.atDay(1) && month.atEndOfMonth() <= month.sheetEnd())
            assertEquals(month, monthAt(pageOf(month)))
        }
    }

    @Test fun aStretchIsCutWhereAWeekEndsAndOnlyItsRealEndsAreRound() {
        val start = YearMonth.of(2026, 12).sheetStart() // 30 November
        assertEquals(listOf(Piece(0, 1, 3, begins = true, ends = true)), piecesOf(start, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3)))
        assertEquals(
            listOf(Piece(3, 5, 6, begins = true, ends = false), Piece(4, 0, 1, begins = false, ends = true)), piecesOf(start, LocalDate.of(2026, 12, 26), LocalDate.of(2026, 12, 29)),
        )
        // What began before the sheet has no beginning on it.
        assertEquals(listOf(Piece(0, 0, 0, begins = false, ends = true)), piecesOf(start, LocalDate.of(2026, 11, 20), start))
        assertTrue(piecesOf(start, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 4)).isEmpty())
    }

    @Test fun anEndOfARibbonFollowsTheFingerButNeverPassesTheOther() {
        fun january(day: Int) = LocalDate.of(2027, 1, day)
        val ribbon = Stretch("a", january(1), january(3), isLoose = true)
        var left: Stretch? = null
        val pull = RibbonPull { left = it; true }.apply { held = listOf(ribbon) }
        assertFalse("not at an end", pull.take(january(2), isLeft = true))
        assertTrue(pull.take(january(3), isLeft = true))
        assertTrue(pull.to(january(6)))
        assertFalse("still there", pull.to(january(6)))
        pull.letGo(isDone = true)
        assertEquals(ribbon.copy(last = january(6)), left)
        pull.forget()
        pull.take(january(1), isLeft = false)
        pull.to(january(9))
        assertEquals(ribbon.copy(from = january(3)), pull.pulled)
        // Taken away from the finger it goes back.
        pull.letGo(isDone = false)
        assertNull(pull.pulled)
    }

    @Test fun everyEntryHasItsPlaceAndASignOfItsOwn() {
        val notes = notesOf(days.items, days.cycles, today, zone)
        assertTrue(days.items.isNotEmpty())
        for (item in days.items) {
            val day = requireNotNull(item.firstDay(zone)) { item.title }
            assertTrue("${item.kind}", item in days.on(day, zone))
            assertTrue("${item.kind}", (notes.counts[day] ?: 0) > 0)
        }
        assertTrue(notes.marks.values.flatten().toSet().containsAll(setOf(Mark.YOURS, Mark.HERS)))
        // Several days have a ribbon and no dot.
        assertTrue(notes.stretches.isNotEmpty() && notes.stretches.all { it.from < it.last })
    }

    @Test fun aPeriodThatIsStillToComeIsOnlyLikely() {
        val tides = tidesOf(days.cycles, today)
        assertTrue(tides.any { it.isLikely } && tides.any { !it.isLikely })
        assertTrue(tides.filter { it.isLikely }.all { it.last >= today })
        assertTrue(tides.filterNot { it.isLikely }.all { it.from <= today })
        assertTrue(tidesOf(days.cycles.map { it.copy(resting = true) }, today).none { it.isLikely })
    }

    /** 1 December last quarter, 9 new, 17 first quarter, 24 full, 31 last quarter again, as the almanacs have them for this zone. */
    @Test fun theMoonStandsOnlyWhereItsQuarterChanges() {
        val start = YearMonth.of(2026, 12).sheetStart()
        val moons = moonsOf(YearMonth.of(2026, 12), zone).mapKeys { start.plusDays(it.key.toLong()) }.filterKeys { it.monthValue == 12 }
        assertEquals(listOf(0.75f, 0f, 0.25f, 0.5f, 0.75f), moons.toSortedMap().values.toList())
        for ((day, told) in listOf(1 to 0.75f, 9 to 0f, 17 to 0.25f, 24 to 0.5f, 31 to 0.75f)) {
            val near = (day - 1..day + 1).mapNotNull { n -> LocalDate.of(2026, 12, 1).plusDays(n - 1L).let(moons::get) }
            assertEquals("$day", listOf(told), near)
        }
    }

    @Test fun whatIsWrittenAnewKeepsWhatWasSaid() {
        val own = days.items.filter { it.isOwn }
        assertTrue(own.isNotEmpty())
        for (item in own) {
            val open = item.opened(zone)
            assertNotNull(item.title, open)
            assertEquals(item.title, open!!.text)
            assertEquals(item.firstDay(zone), open.day)
            assertEquals(open, Draft.Kept.run { restore(androidx.compose.runtime.saveable.SaverScope { true }.save(open)!!) })
        }
        assertTrue(days.items.filterNot { it.isOwn }.all { it.cycle != null || it.opened(zone) == null })
    }

    /** Now is Wednesday, 11:31. */
    @Test fun whatIsFixedComesAgainTodayOnlyWhileItsHourIsAhead() {
        fun next(hour: Int, vararg days: DayOfWeek) = Beats(LocalTime.of(hour, 0), days.toList().toImmutableSet()).nextDay(Fixtures.now, zone)
        assertEquals(today, next(20))
        assertEquals(today.plusDays(1), next(8))
        assertEquals(LocalDate.of(2027, 1, 3), next(20, DayOfWeek.SUNDAY))
        assertEquals(today.plusDays(7), next(8, DayOfWeek.WEDNESDAY))
    }

    @Test fun aSentenceIsOnlyBrokenAfterAComma() {
        val said = "她自己的，每周日 20:00，下次周日"
        val set = inPhrases(said)
        assertEquals(said, set.replace("\u2060", "").replace('\u00A0', ' '))
        assertEquals(listOf("她自己的，", "每周日 20:00，", "下次周日").map { it.length }, set.split(Regex("(?<=，)(?!\u2060)")).map { it.replace("\u2060", "").length })
    }

    @Test fun aNewLineLooksForAFreeHour() {
        assertEquals(LocalTime.of(9, 0), freeTime(today.plusDays(1), today, LocalTime.of(15, 10), emptyList()))
        assertEquals(LocalTime.of(11, 0), freeTime(today.plusDays(1), today, LocalTime.of(15, 10), listOf(9 * 60, 10 * 60 + 15)))
        assertEquals(LocalTime.of(16, 0), freeTime(today, today, LocalTime.of(15, 10), emptyList()))
        assertEquals(LocalTime.of(17, 0), freeTime(today, today, LocalTime.of(15, 40), emptyList()))
        assertEquals(LocalTime.of(23, 59), freeTime(today, today, LocalTime.of(23, 50), emptyList()))
        assertNull(Draft(DraftKind.DAILY, "", today).minute)
    }
}
