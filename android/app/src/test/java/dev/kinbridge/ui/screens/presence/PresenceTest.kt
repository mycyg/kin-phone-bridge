package dev.kinbridge.ui.screens.presence

import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DayKind
import dev.kinbridge.ui.DaysState
import dev.kinbridge.ui.Fixtures
import dev.kinbridge.ui.Fixtures.now
import dev.kinbridge.ui.Fixtures.today
import dev.kinbridge.ui.Fixtures.zone
import dev.kinbridge.ui.MoodGroup
import dev.kinbridge.ui.NowState
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.SkyHour
import dev.kinbridge.ui.SkyNow
import dev.kinbridge.ui.TaskGroup
import dev.kinbridge.ui.WorkState
import dev.kinbridge.ui.theme.WeatherSlug
import java.time.Instant
import kotlin.math.abs
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the page makes of what the host says. */
class PresenceTest {
    private val state = Fixtures.everything()
    private fun at(time: String) = Instant.parse("${time}Z").toEpochMilli() - 8 * HourMs
    private fun item(id: String, time: String, kind: DayKind = DayKind.DAILY, allDay: Boolean = false) = DayItem(Ref(id), kind, "带伞", at(time), null, allDay)

    @Test fun herSentenceBecomesATitleAndOneSmallLine() {
        assertEquals(HerWords("安静而清醒", "有点惦记温室传感器的补丁"), herWords("安静而清醒，有点惦记温室传感器的补丁", "别的"))
        assertEquals("short enough to stand alone", HerWords("安静，清醒", "惦记着补丁"), herWords("安静，清醒。", "惦记着补丁"))
        assertEquals("no place to cut", HerWords("今天从早上开始就一直在想那件没做完的事", null), herWords("今天从早上开始就一直在想那件没做完的事", null))
        assertNull(herWords("  ", "惦记着补丁"))
    }

    @Test fun theRowRestsWithTheFirstAtTheLeftAndTheLastAtTheRight() {
        val stops = restingPlaces(count = 4, width = 393f, card = 319f, gap = 10f, edge = 14f)
        assertEquals(0f, stops.first(), 0f)
        assertEquals("the last ends as far from the side as the first begins", 393f - 14f, 14f + 3 * 329f + 319f - stops.last(), 0.01f)
        for (i in 1..2) assertEquals("card $i in the middle", 393f / 2, 14f + i * 329f - stops[i] + 319f / 2, 0.01f)
        val wide = restingPlaces(count = 4, width = 1000f, card = 423f, gap = 10f, edge = 14f)
        assertEquals("where two fit, a card stands at the left", 433f, wide[1], 0.01f)
        assertTrue(wide.toList().zipWithNext().all { (a, b) -> b >= a })
    }

    @Test fun theRingTellsTodayAndLeadsOn() {
        val marks = state.days.marks(now, zone)
        assertTrue(marks.isNotEmpty())
        assertTrue("in the order of the day", marks.zipWithNext().all { (a, b) -> a.hour <= b.hour })
        assertTrue("no two of a kind touch", marks.zipWithNext().all { (a, b) -> a.isDone != b.isDone || b.hour - a.hour >= 8f / 60f })
        assertTrue("filled lies behind, hollow ahead", marks.all { if (it.isDone) it.hour <= 11.6f else it.hour >= 11.5f })
        assertEquals(AlmanacTab.DAYS, marks.first { !it.isDone }.door?.tab)
        val close = DaysState(items = listOf(item("a", "2026-12-30T16:00:00"), item("b", "2026-12-30T16:03:00")).toImmutableList()).marks(now, zone)
        assertEquals("还有「带伞」", close.single().more)
    }

    @Test fun eachRoundIsToldOnce() {
        val ahead = state.days.ahead(now, zone)
        val all = listOfNotNull(ahead.next) + ahead.today + ahead.later
        assertEquals("cal_2", ahead.next?.ref?.raw)
        assertEquals(all.map { it.ref }.distinct(), all.map { it.ref })
        assertEquals(1, all.count { it.handles.cycle != null })
        assertTrue(ahead.today.all { it.start!! >= now } && ahead.later.none { it.ref == ahead.next?.ref })
    }

    @Test fun theDialCountsInOneUnit() {
        fun figure(item: DayItem) = item.countdown(now, zone)?.figure?.let { "${it.n} ${it.unit}" }
        assertEquals("28 分钟", figure(item("a", "2026-12-30T12:00:00")))
        assertEquals("4 小时", figure(item("a", "2026-12-30T16:00:00")))
        assertEquals("a whole day counts in days", "1 天", figure(item("a", "2026-12-31T00:00:00", allDay = true)))
        assertNull(DayItem(Ref("a"), DayKind.DAILY, "带伞", null, null, false).countdown(now, zone))
        for (one in state.days.items) one.countdown(now, zone)?.let { assertTrue(it.left in 0f..1f) }
    }

    @Test fun aDayIsNotSaidTwice() {
        assertEquals("4 小时后，今天 16:00", item("a", "2026-12-30T16:00:00").wholeStory(now, zone))
        assertEquals("明天 18:30", item("a", "2026-12-31T18:30:00").wholeStory(now, zone))
        for (one in state.days.items) assertFalse(Regex("(明天|后天|今天)，\\1").containsMatchIn(one.wholeStory(now, zone)))
    }

    @Test fun whatIsHeldCanBeLetGoOneByOne() {
        val held = SettingsState(manualHour = 17.5f, followWeather = false, manualWeatherSlug = WeatherSlug.LIGHT_SNOW)
        assertEquals(listOf(HeldThing.HOUR, HeldThing.WEATHER), held.held().lines.map { it.first })
        assertTrue(held.held().line.orEmpty().isNotBlank())
        assertEquals(listOf(HeldThing.WEATHER), held.without(setOf(HeldThing.HOUR)).held().lines.map { it.first })
        assertNull(held.without(HeldThing.entries.toSet()).held().line)
        assertNull(SettingsState().held().line)
    }

    @Test fun theBandOfTheSkyHasRoomForItsWords() {
        val hours = (0..30).map { SkyHour(now + it * HourMs, it % 24f, null, "多云", 12.0 + it % 12, null) }
        val points = pointsAhead(hours, now)
        assertEquals("one day and no more", 25, points.size)
        assertTrue(points.all { it.x in 0f..1f && it.y in 0.4f..0.82f })
        val said = worthSaying(points)
        assertEquals(points.first(), said.first())
        for (a in said) for (b in said) if (a !== b) assertTrue(abs(a.x - b.x) > 0.14f)
        assertEquals("a still day is a still line", 1, pointsAhead(hours.map { it.copy(temp = 15.0) }, now).map { it.y }.distinct().size)
        assertTrue(pointsAhead(emptyList(), now).isEmpty())
        val quarters = quartersAhead(now, zone)
        assertNull(quarters.first().second)
        assertEquals(listOf(18, 0, 6), quarters.drop(1).map { (_, ms) -> Instant.ofEpochMilli(ms!!).atZone(zone).hour })
        assertTrue(quarters.zipWithNext().all { (a, b) -> b.first - a.first > 0.12f })
    }

    @Test fun whatWarnsStaysInOnePiece() {
        val sky = state.now.sky!!
        assertTrue("5–6 is not torn apart", skyTitle(sky, now, zone).contains("5\u2060–\u20606"))
        assertEquals("天色", skyTitle(null, now, zone))
        assertFalse(skyTitle(sky.copy(warnings = emptyList<Nothing>().toImmutableList()), now, zone).contains("，，"))
    }

    @Test fun nothingIsSaidOfAThoughtThatIsLongOverdue() {
        fun first(next: Long?, asleep: Boolean = false) = factsOf(NowState(nextThought = next), asleep, now).firstOrNull()?.second
        assertEquals("25 分钟后", first(now + 25 * 60_000))
        assertNull(first(now - 10 * 60_000))
        assertNull("a computer that sleeps thinks of nothing", first(now + 25 * 60_000, asleep = true))
    }

    @Test fun thePaneOfHerMoodIsAboutWhatItGrewOutOf() {
        val her = state.now
        assertEquals(her.feeling.takeIf { it!!.length <= 22 } ?: "她的心情", her.moodTitle(isHerWords = true))
        assertEquals(her.moodSentence, her.moodTitle(isHerWords = false))
        assertEquals("她的心情", NowState().moodTitle(isHerWords = false))
    }

    @Test fun herDrivesStandWithTheirFamily() {
        val groups = state.now.moodGroups
        val more = groups.withDrives(intimacy = 47, energy = 76, boredom = 28)
        assertEquals(groups.map { it.name }, more.map { it.name })
        assertTrue(more.single { group -> group.lines.any { it.key.raw == "closeness" } }.lines.any { it.name == "依恋" && it.value == 47 && it.usual == null })
        assertEquals(listOf("精力", "无聊"), more.last().lines.map { it.name }.takeLast(2))
        assertEquals("what is told as a mood is not told twice", more, more.withDrives(1, 2, 3))
        assertEquals(listOf("依恋"), emptyList<MoodGroup>().withDrives(47, null, null).single().lines.map { it.name })
        assertEquals(groups, groups.withDrives(null, null, null))
    }

    @Test fun thePageKnowsWhatItsCardsAndPanesSay() {
        fun page(drives: Drives = Drives(47, null, 28)) = Page(state.now, state.days, state.work, state.house.health, drives, now, zone)
        val names = page().moods.flatMap { it.lines }.map { it.name }
        assertTrue("her energy comes from the story of the day", "精力" in names)
        assertEquals(12, page(Drives(null, 12, null)).moods.flatMap { it.lines }.single { it.name == "精力" }.value)
        assertTrue(page().isRead && page().since.orEmpty().isNotBlank())
        val empty = Page(NowState(), DaysState(), WorkState(), null, Drives(null, null, null), now, zone)
        assertFalse(empty.isRead || empty.areDaysRead)
        assertNull(empty.since)
        assertNull(empty.ahead.next)
    }

    @Test fun onlyWhatIsAliveIsInTheBar() {
        val tasks = state.work.underWay()
        assertTrue(tasks.isNotEmpty() && tasks.all { it.group == TaskGroup.NEEDS_YOU || it.group == TaskGroup.UNDER_WAY })
        assertTrue("what waits for a word comes first", tasks.first().needsYou)
    }

    @Test fun nothingOfTheMachineIsWrittenHere() {
        val said = state.days.items.map { it.wholeStory(now, zone) } + state.days.marks(now, zone).flatMap { listOfNotNull(it.title, it.more) } +
            factsOf(state.now, false, now).flatMap { listOf(it.first, it.second) } + skyTitle(state.now.sky, now, zone) + state.days.stories[today]?.upsAndDowns(24f).orEmpty().map { it.words }
        assertTrue(said.size > 20)
        val raw = Regex("""[{}]|\d{4}-\d{2}-\d{2}|\b\w+_\w+\b|\bnull\b|—|暂无|\b[a-z]{4,}\b""")
        for (text in said) assertFalse("raw: $text", raw.containsMatchIn(text))
    }
}
