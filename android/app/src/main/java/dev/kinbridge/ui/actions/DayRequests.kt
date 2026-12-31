package dev.kinbridge.ui.actions

import dev.kinbridge.ui.Beats
import dev.kinbridge.ui.DayHandles
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.Ref
import kotlinx.serialization.json.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * What is written into the calendar. [text] says what it is, [whom] who is told of it, [early] how many minutes before. Where the last two are
 * null, something new gets what is usual, and something changed keeps what it has.
 */
sealed interface DayDraft {
    val text: String
    val whom: Ref?
    val early: Int?
    /** 要做的事: on a day, with or without an hour. */
    data class Daily(override val text: String, val day: LocalDate, val time: LocalTime? = null, override val whom: Ref? = null, override val early: Int? = null) : DayDraft
    /** 提醒: at one moment, and where it lasts, to the end of a day. */
    data class Reminder(override val text: String, val day: LocalDate, val time: LocalTime, val until: LocalDate? = null, override val whom: Ref? = null,
        override val early: Int? = null) : DayDraft
    /** 连着几天. */
    data class Span(override val text: String, val from: LocalDate, val to: LocalDate, override val whom: Ref? = null, override val early: Int? = null) : DayDraft
}

/** How long before she speaks of it: as she thinks best, or so many days, and at which hour. */
sealed interface Lead {
    data object Hers : Lead
    data class Days(val days: Int) : Lead
}
/** What a cycle can be told. What is null stays as it is. */
data class CycleChange(
    val name: String? = null, val whom: Ref? = null, val length: Int? = null, val lasts: Int? = null, val lead: Lead? = null, val at: LocalTime? = null,
    val note: String? = null,
)

/** Where it ends once its beginning has moved: as long after it as before, or so many days where it only has a day. */
internal fun DayItem.endAfter(from: Long, zone: ZoneId): Long? {
    fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)
    val began = start ?: return end
    val end = at(end ?: return null)
    if (end.toLocalTime() != LocalTime.MIDNIGHT) return end.toInstant().toEpochMilli() + from - began
    return end.toLocalDate().plusDays(ChronoUnit.DAYS.between(at(began).toLocalDate(), at(from).toLocalDate())).atStartOfDay(zone).toInstant().toEpochMilli()
}
/** The end a rewritten reminder has: the day that was chosen, or, left alone, as long after its beginning as before. */
internal fun DayItem.endFor(draft: DayDraft.Reminder, zone: ZoneId): Long? {
    fun day(ms: Long?) = ms?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    val last = day(end)?.takeIf { it != day(start) }
    return if (draft.until == last) endAfter(draft.day.atTime(draft.time).atZone(zone).toInstant().toEpochMilli(), zone) else draft.until?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
}

internal object DayRequests {
    val herself = Ref("own")
    val you = Ref("person:person_a")
    private val instant = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
    private val clock = DateTimeFormatter.ofPattern("HH:mm")
    private const val route = "calendar"

    /** The six weeks the page of a month shows, from the Monday on or before the first. */
    fun month(month: YearMonth, zone: ZoneId) = days(month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), 42, zone)
    /** Today and a week, with what is still to come of the fixed things. */
    fun ahead(today: LocalDate, zone: ZoneId) = days(today, 8, zone, "1")
    private fun days(from: LocalDate, count: Long, zone: ZoneId, ahead: String? = null) =
        reads(route, "from" to from.start(zone), "to" to from.plusDays(count).start(zone), "ahead" to ahead, "compact" to "0".takeIf { ahead == null })
    fun story(day: LocalDate) = reads("day-timeline", "date" to day.toString())
    private fun LocalDate.start(zone: ZoneId) = instant.format(atStartOfDay(zone))
    private fun moment(day: LocalDate, time: LocalTime, zone: ZoneId) = instant.format(day.atTime(time).atZone(zone))

    private fun JsonObjectBuilder.alert(draft: DayDraft) {
        put("recipient", (draft.whom ?: if (draft is DayDraft.Daily) herself else you).raw)
        put("remindBeforeMinutes", draft.early ?: 0)
    }
    fun add(draft: DayDraft, zone: ZoneId) = sends(route) {
        when (draft) {
            is DayDraft.Daily -> putJsonObject("daily") {
                put("day", draft.day.toString())
                known("time", draft.time?.format(clock))
                put("text", draft.text)
                alert(draft)
            }
            is DayDraft.Reminder -> {
                put("text", draft.text)
                put("at", moment(draft.day, draft.time, zone))
                put("until", draft.until?.toString())
                alert(draft)
            }
            is DayDraft.Span -> {
                put("text", draft.text)
                put("from", draft.from.toString())
                put("to", draft.to.toString())
                alert(draft)
            }
        }
    }
    private fun edit(id: Ref, kind: String, day: LocalDate, more: JsonObjectBuilder.() -> Unit) = sends(route) {
        put("kind", "edit")
        put("id", id.raw)
        put("entryKind", kind)
        put("date", day.toString())
        more()
    }
    private fun wallClock(day: LocalDate, time: LocalTime?) = time?.let { "${day}T${it.format(clock)}" }.orEmpty()

    /** As the host writes an end: a day, or a moment. */
    fun ended(end: Long, zone: ZoneId): String = Instant.ofEpochMilli(end).atZone(zone).let { if (it.toLocalTime() == LocalTime.MIDNIGHT) it.toLocalDate().toString() else instant.format(it) }

    /** Null where the entry is of another kind than the draft: a reminder does not become a plan. Of an end that stays where it [was] nothing is said. */
    fun change(entry: DayHandles, draft: DayDraft, zone: ZoneId, was: DayItem? = null): Ask? {
        fun JsonObjectBuilder.words() {
            put("title", draft.text)
            known("recipient", draft.whom?.raw)
            known("remindBeforeMinutes", draft.early)
        }
        return when (draft) {
            is DayDraft.Daily -> entry.daily?.let { id ->
                edit(id, "daily", draft.day) {
                    words()
                    put("at", wallClock(draft.day, draft.time))
                }
            }
            is DayDraft.Reminder -> entry.reminder?.let { id ->
                edit(id, "reminder", draft.day) {
                    words()
                    put("at", moment(draft.day, draft.time, zone))
                    val end = was?.endFor(draft, zone)
                    if (was == null || end != was.end) put("until", if (was == null) draft.until?.toString() else end?.let { ended(it, zone) })
                }
            }
            is DayDraft.Span -> entry.span?.let { id ->
                edit(id, "mark", draft.from) {
                    words()
                    put("to", draft.to.toString())
                }
            }
        }
    }
    /** Only the day and the hour; what it says stays with the host, in case the phone has read it less than whole. */
    fun move(entry: DayHandles, day: LocalDate, time: LocalTime?, end: String?, zone: ZoneId): Ask? = when {
        entry.daily != null -> edit(entry.daily, "daily", day) { put("at", wallClock(day, time)) }
        entry.reminder != null && time != null -> edit(entry.reminder, "reminder", day) {
            put("at", moment(day, time, zone))
            known("until", end)
        }
        entry.span != null -> edit(entry.span, "mark", day) { put("to", end ?: day.toString()) }
        else -> null
    }
    fun finish(daily: Ref, done: Boolean) = sends(route) {
        put("toggleDaily", daily.raw)
        put("done", done)
    }
    fun remove(entry: DayHandles): Ask? = with(entry) {
        daily?.let { "removeDaily" to it } ?: reminder?.let { "removeReminder" to it } ?: span?.let { "unmark" to it } ?: schedule?.let { "remove" to it }
    }?.let { (key, id) -> sends(route) { put(key, id.raw) } }

    // What is fixed

    private val days = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
    fun rule(beat: Beats): String {
        val time = ";BYHOUR=${beat.at.hour};BYMINUTE=${beat.at.minute}"
        return if (beat.days.isEmpty()) "FREQ=DAILY$time" else "FREQ=WEEKLY;BYDAY=" + beat.days.sorted().joinToString(",") { days[it.ordinal] } + time
    }
    private fun routine(action: String, id: Ref? = null, more: JsonObjectBuilder.() -> Unit = {}) = sends(route) {
        put("kind", "routine")
        put("action", action)
        known("id", id?.raw)
        more()
    }
    fun addRoutine(title: String, beat: Beats, whom: Ref?) = routine("create") {
        put("active", true)
        put("title", title)
        put("rule", rule(beat))
        put("recipient", (whom ?: you).raw)
    }
    fun changeRoutine(id: Ref, title: String?, beat: Beats?, whom: Ref?) = routine("update", id) {
        known("title", title)
        known("rule", beat?.let(::rule))
        known("recipient", whom?.raw)
    }
    fun runRoutine(id: Ref, on: Boolean) = routine("toggle", id) { put("active", on) }
    fun skipRoutine(id: Ref, skip: Boolean) = routine(if (skip) "skip-next" else "unskip-next", id)
    fun removeRoutine(id: Ref) = routine("delete", id)

    // The period, and what else comes round

    private fun cycle(action: String, id: Ref? = null, more: JsonObjectBuilder.() -> Unit = {}) = sends(route) {
        put("kind", "cycle")
        put("action", action)
        known("id", id?.raw)
        more()
    }
    private fun JsonObjectBuilder.fields(change: CycleChange) {
        known("title", change.name)
        known("recipient", change.whom?.raw)
        known("priorDays", change.length)
        known("durationDays", change.lasts)
        when (change.lead) {
            null -> Unit
            Lead.Hers -> put("leadDays", JsonNull)
            is Lead.Days -> put("leadDays", change.lead.days)
        }
        known("remindTime", change.at?.format(clock))
        known("note", change.note)
    }
    fun addCycle(start: CycleChange, last: LocalDate?) = cycle("create") {
        known("lastStart", last?.toString())
        fields(start.copy(whom = start.whom ?: you))
    }
    fun logCycle(id: Ref, day: LocalDate) = cycle("log", id) { put("date", day.toString()) }
    fun unlogCycle(cycleId: String, date: LocalDate) = cycle("unlog", Ref(cycleId)) { put("date", date.toString()) }
    fun changeCycle(id: Ref, change: CycleChange) = cycle("update", id) { fields(change) }
    fun restCycle(id: Ref, resting: Boolean) = cycle("update", id) { put("paused", resting) }
    fun removeCycle(id: Ref) = cycle("delete", id)

    /** A wish is put away; the host may put that off while something still works on it. */
    fun letGo(wish: Ref) = sends("desires/archive") { put("id", wish.raw) }
}
