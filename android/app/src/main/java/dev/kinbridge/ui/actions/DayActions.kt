package dev.kinbridge.ui.actions

import dev.kinbridge.ui.*
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/** How an offer names it. */
internal val Cycle.about get() = "cycle/${ref.raw}"

/** 日历册 › 日子: what is planned, what is fixed, and the period. */
class DayActions internal constructor(private val desk: Desk) {
    private fun month(day: LocalDate) = DayRequests.month(YearMonth.from(day), desk.zone)
    private val shown get() = month(desk.state.almanac.selectedDate)
    /** What a change to a day touches: the month one looks at, and today where that is another. */
    private fun touched(vararg days: LocalDate?) = (listOf(desk.state.almanac.selectedDate) + days.filterNotNull()).map(::month).distinct()

    fun read(month: YearMonth) = desk.read(DayRequests.month(month, desk.zone))
    fun readAhead() = desk.read(DayRequests.ahead(desk.today, desk.zone))

    fun add(draft: DayDraft, onDone: () -> Unit = {}): Job? {
        if (draft.text.isBlank() || isOver(draft)) return null
        val stand = draft.item(Ref("new-${desk.now}"))
        return desk.act(Deed("calendar/${stand.ref.raw}", DayRequests.add(draft, desk.zone), touched(draft.day), Words.Doing.SAVE, done = { onDone() }) {
            it.withItem(stand)
        })
    }
    /** A reminder stays a reminder: false when the draft is of another kind than the entry. */
    fun change(item: DayItem, draft: DayDraft, onDone: () -> Unit = {}): Boolean {
        if (draft.text.isBlank() || isOver(draft)) return false
        val ask = DayRequests.change(item.handles, draft, desk.zone, item) ?: return false.also { desk.outdated() }
        val fresh = draft.item(item.ref).let { if (draft is DayDraft.Reminder) it.copy(end = item.endFor(draft, desk.zone)) else it }
        desk.act(Deed(item.about, ask, touched(draft.day, item.day), Words.Doing.SAVE, done = { onDone() }) { state ->
            state.withDay(item) { known ->
                val placed = known.copy(title = fresh.title, start = fresh.start, end = fresh.end, allDay = fresh.allDay, remindBefore = draft.early ?: known.remindBefore)
                if (draft.whom == null) placed else placed.copy(whom = fresh.whom, forWhom = fresh.forWhom, forHerself = fresh.forHerself)
            }
        })
        return true
    }
    /** To another day, another hour, or both. Something that lasts keeps its length. */
    fun move(item: DayItem, to: LocalDate, at: LocalTime? = item.time): Boolean {
        if (item.handles.reminder != null && at != null && isOver(to, at)) return false
        val isSpan = item.handles.span != null
        val start = ms(to, at.takeUnless { isSpan })
        val end = item.endAfter(start, desk.zone)
        val ask = DayRequests.move(item.handles, to, at, end?.takeIf { isSpan || it != item.end }?.let { DayRequests.ended(it, desk.zone) }, desk.zone) ?: return false.also { desk.outdated() }
        desk.act(Deed(item.about, ask, touched(to, item.day), Words.Doing.SAVE) { state -> state.withDay(item) { it.copy(start = start, end = end, allDay = isSpan || at == null) } })
        return true
    }
    /** Nobody can be reminded of what is over. */
    private fun isOver(draft: DayDraft) = draft is DayDraft.Reminder && isOver(draft.day, draft.time)
    private fun isOver(day: LocalDate, time: LocalTime) = (ms(day, time) <= desk.now).also { if (it) desk.refuse(Words.timeOver) }
    fun finish(item: DayItem, done: Boolean = !item.done) {
        val daily = item.handles.daily ?: return desk.outdated()
        desk.act(Deed(item.about, DayRequests.finish(daily, done), touched(item.day)) { state -> state.withDay(item) { it.copy(done = done) } })
    }
    fun remove(item: DayItem) {
        if (item.kind == DayKind.ROUTINE) return item.handles.schedule?.let(::routine)?.let(::removeRoutine) ?: desk.outdated()
        val ask = DayRequests.remove(item.handles) ?: return desk.outdated()
        desk.later(Deed(item.about, ask, touched(item.day)) { state -> state.withDay { items -> items.filterNot { it.sameAs(item) } } }, Words.deleted)
    }

    // What is fixed

    private fun routine(schedule: Ref) = desk.state.days.routines.find { it.ref == schedule }
    private fun routine(one: Routine, ask: Ask, change: (Routine) -> Routine) =
        desk.act(Deed("routine/${one.ref.raw}", ask, listOf(shown)) { it.withRoutine(one.ref, change) })

    fun addRoutine(title: String, beat: Beats, whom: Ref? = null, onDone: () -> Unit = {}): Job {
        val rule = DayRequests.rule(beat)
        val stand = Routine(Ref("new-${desk.now}"), title, Words.ruleSays(rule), null, desk.state.nameOf(whom), on = true, skipped = false, frozen = false, whom = whom, beat = beat)
        return desk.act(Deed("routine/${stand.ref.raw}", DayRequests.addRoutine(title, beat, whom), listOf(shown), Words.Doing.SAVE, done = { onDone() }) { state ->
            if (state.days.routines.any { it.title == title }) state else state.copy(days = state.days.copy(routines = (state.days.routines + stand).toImmutableList()))
        })
    }
    /** What is null stays as it is. */
    fun changeRoutine(one: Routine, title: String? = null, beat: Beats? = null, whom: Ref? = null) = routine(one, DayRequests.changeRoutine(one.ref, title, beat, whom)) {
        it.copy(title = title ?: it.title, beat = beat ?: it.beat, rhythm = beat?.let { set -> Words.ruleSays(DayRequests.rule(set)) } ?: it.rhythm,
            whom = whom ?: it.whom, forWhom = if (whom == null) it.forWhom else desk.state.nameOf(whom))
    }
    fun runRoutine(one: Routine, on: Boolean) = routine(one, DayRequests.runRoutine(one.ref, on)) { it.copy(on = on) }
    /** Leaves the next time out, or takes that back. */
    fun skip(one: Routine, skip: Boolean = !one.skipped) = routine(one, DayRequests.skipRoutine(one.ref, skip)) { it.copy(skipped = skip) }
    fun removeRoutine(one: Routine) {
        desk.later(Deed("routine/${one.ref.raw}", DayRequests.removeRoutine(one.ref), listOf(shown)) { state ->
            state.withDay { items -> items.filterNot { it.handles.schedule == one.ref } }
                .let { it.copy(days = it.days.copy(routines = it.days.routines.filterNot { old -> old.ref == one.ref }.toImmutableList())) }
        }, Words.deleted)
    }

    // The period, and what else comes round

    fun addCycle(start: CycleChange, last: LocalDate? = null, onDone: () -> Unit = {}) =
        desk.act(Deed("cycle/new", DayRequests.addCycle(start, last), listOf(shown), Words.Doing.SAVE, done = { onDone() }))
    /** 今天来了, or another day it came. The host has no way back, so it hears of it only after six seconds; the ring itself offers 撤销. */
    fun log(cycle: Cycle, day: LocalDate = desk.today) {
        if (day > desk.today || day in cycle.history) return
        desk.later(Deed(cycle.about, DayRequests.logCycle(cycle.ref, day), listOf(shown)) { it.withCycle(cycle.ref) { known -> known.began(day) } }, Words.noted, onTheSpot = true)
    }
    fun changeCycle(cycle: Cycle, change: CycleChange) = desk.act(Deed(cycle.about, DayRequests.changeCycle(cycle.ref, change), listOf(shown), Words.Doing.SAVE) { state ->
        state.withCycle(cycle.ref) { known -> known.copy(name = change.name?.let(Words::cycleName) ?: known.name, isPeriod = change.name?.let(Words::isPeriod) ?: known.isPeriod,
            usual = change.length ?: known.usual, lasts = change.lasts ?: known.lasts, whom = change.whom ?: known.whom,
            forWhom = if (change.whom == null) known.forWhom else state.nameOf(change.whom),
            leadDays = when (val lead = change.lead) { null -> known.leadDays; Lead.Hers -> null; is Lead.Days -> lead.days },
            remindAt = change.at?.let { Words.sayTime(it.toString()) } ?: known.remindAt, note = change.note?.ifBlank { null } ?: known.note.takeIf { change.note == null }) }
    })
    fun restCycle(cycle: Cycle, resting: Boolean) =
        desk.act(Deed(cycle.about, DayRequests.restCycle(cycle.ref, resting), listOf(shown)) { it.withCycle(cycle.ref) { known -> known.copy(resting = resting) } })
    fun removeCycle(cycle: Cycle) {
        desk.later(Deed(cycle.about, DayRequests.removeCycle(cycle.ref), listOf(shown)) { state ->
            state.withDay { items -> items.filterNot { it.handles.cycle == cycle.ref } }
                .let { it.copy(days = it.days.copy(cycles = it.days.cycles.filterNot { old -> old.ref == cycle.ref }.toImmutableList())) }
        }, Words.deleted)
    }

    /** Puts a wish of hers away. */
    fun letGo(wish: Ref) {
        desk.later(Deed("wish/${wish.raw}", DayRequests.letGo(wish), listOf(reads("home")), says = { Words.wishHeld.takeIf { _ -> it.str("state") == "deferred" } }) {
            it.withoutWish(wish.raw, desk.now)
        }, Words.letGo)
    }

    private fun KinUiState.withDay(item: DayItem, change: (DayItem) -> DayItem) = withDay { items -> items.map { if (it.sameAs(item)) change(it) else it } }
    private val DayItem.about get() = "calendar/${(handles.daily ?: handles.reminder ?: handles.span ?: handles.schedule ?: ref).raw}"
    private fun DayItem.sameAs(other: DayItem) = ref == other.ref && handles == other.handles
    private fun dateOf(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(desk.zone).toLocalDate()
    private val DayItem.day get() = start?.let(::dateOf)
    private val DayItem.time get() = start?.takeUnless { allDay }?.let { java.time.Instant.ofEpochMilli(it).atZone(desk.zone).toLocalTime() }
    private fun ms(day: LocalDate, time: LocalTime? = null) = (time?.let(day::atTime) ?: day.atStartOfDay()).atZone(desk.zone).toInstant().toEpochMilli()
    private val DayDraft.day get() = when (this) { is DayDraft.Daily -> day; is DayDraft.Reminder -> day; is DayDraft.Span -> from }
    private fun DayDraft.item(ref: Ref): DayItem {
        val (kind, start, end) = when (this) {
            is DayDraft.Daily -> Triple(DayKind.DAILY, ms(day, time), null)
            is DayDraft.Reminder -> Triple(DayKind.REMINDER, ms(day, time), until?.let { ms(it) })
            is DayDraft.Span -> Triple(DayKind.SPAN, ms(from), ms(to))
        }
        val whom = whom ?: if (this is DayDraft.Daily) DayRequests.herself else DayRequests.you
        return DayItem(ref, kind, text, start, end, allDay = this is DayDraft.Span || this is DayDraft.Daily && time == null, author = Author.YOU, remindBefore = early?.takeIf { it > 0 },
            forWhom = desk.state.nameOf(whom), forHerself = whom == DayRequests.herself, whom = whom)
    }
}

private fun KinUiState.withDay(change: (List<DayItem>) -> List<DayItem>) =
    copy(days = days.copy(items = change(days.items).sortedBy { it.start ?: Long.MAX_VALUE }.toImmutableList()))
private fun KinUiState.withItem(item: DayItem) = withDay { items -> if (items.any { it.title == item.title && it.start == item.start }) items else items + item }
private fun KinUiState.withRoutine(ref: Ref, change: (Routine) -> Routine) =
    copy(days = days.copy(routines = days.routines.map { if (it.ref == ref) change(it) else it }.toImmutableList()))
private fun KinUiState.withCycle(ref: Ref, change: (Cycle) -> Cycle) =
    copy(days = days.copy(cycles = days.cycles.map { if (it.ref == ref) change(it) else it }.toImmutableList()))
private fun KinUiState.nameOf(whom: Ref?): String? = when (whom) {
    null, DayRequests.you -> null
    DayRequests.herself -> Words.herself
    else -> days.recipients.find { it.ref == whom }?.name
}

/** It came on [day]: until the host has worked out the next one, the usual length has to do. */
internal fun Cycle.began(day: LocalDate): Cycle {
    if (day in history) return this
    return begunOn((history + day).sorted())
}

/** The same with these beginnings, and what follows from them. */
internal fun Cycle.begunOn(days: List<LocalDate>): Cycle {
    val start = days.lastOrNull() ?: return copy(history = persistentListOf(), next = null, from = null, to = null, unconfirmed = false)
    val length = length.takeIf { it > 0 } ?: usual
    val off = spread?.toLong() ?: 0
    val coming = start.takeIf { length > 0 }?.plusDays(length.toLong())
    return copy(history = days.toImmutableList(), next = coming ?: next, from = coming?.minusDays(off) ?: from, to = coming?.plusDays(off) ?: to, unconfirmed = false)
}

/** The wish is gone, on the old pages as well. */
internal fun KinUiState.withoutWish(id: String, now: Long): KinUiState {
    val gone = almanac.desires.filter { it.id == id }
    return copy(
        presence = presence.copy(laterDays = presence.laterDays.filterNot { it.kind == "desire" && it.id == id }.toImmutableList(),
            activeDesire = presence.activeDesire?.takeUnless { title -> gone.any { it.text == title || it.title == title } }),
        almanac = almanac.copy(desires = almanac.desires.filterNot { it.id == id }.toImmutableList()),
        days = days.copy(wishes = days.wishes.filterNot { it.ref.raw == id }.toImmutableList()),
    ).withUpcoming(now)
}
