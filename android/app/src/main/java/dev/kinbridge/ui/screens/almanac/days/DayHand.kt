package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.Beats
import dev.kinbridge.ui.Cycle
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DayKind
import dev.kinbridge.ui.DaysState
import dev.kinbridge.ui.DialogueDetent
import dev.kinbridge.ui.KinTab
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Offer
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Routine
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.CycleChange
import dev.kinbridge.ui.actions.about
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.MenuState
import dev.kinbridge.ui.glass.ToastHostState
import dev.kinbridge.ui.screens.Notices
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** What another part of the book would like to see opened on the shelf. The shelf opens it and sets this back to null. */
internal val LocalShelfWish: ProvidableCompositionLocal<MutableState<PageKind?>> = staticCompositionLocalOf { mutableStateOf(null) }

private val shelves = mapOf(
    DayKind.DIARY to PageKind.DIARY, DayKind.DREAM to PageKind.DREAM, DayKind.LETTER to PageKind.LETTER, DayKind.DARKROOM to PageKind.LETTER,
    DayKind.OUTING to PageKind.OUTING, DayKind.CREATION to PageKind.CREATION,
)

/** What one is doing on this page: the line that is open, the line that is lit, and everything that can be done with what stands here. */
@Stable
internal class DayHand(
    private val vm: KinViewModel, private val menus: MenuState, private val notices: ToastHostState, private val scope: CoroutineScope, private val zone: ZoneId,
    private val wish: MutableState<PageKind?>, private val struck: Struck, draft: Draft? = null,
) : LineDeeds, CycleDeeds, RoutineDeeds {
    var draft by mutableStateOf(draft)
    /** What was struck out, to see the calendar as it was meant. */
    val struckDays get() = struck.days
    var lit by mutableStateOf<String?>(null)
    /** Where one is asked to look next: a card further down. */
    var looksFor by mutableStateOf<Any?>(null)
    /** How often the host would not let a drop go where it was pushed. */
    val refused = mutableStateMapOf<String, Int>()
    private val months = mutableStateMapOf<YearMonth, Reading>()

    private val days: DaysState get() = vm.state.value.days.asMeant(struck.days)
    private val day: LocalDate get() = vm.state.value.almanac.selectedDate
    private val clock get() = Instant.now().atZone(zone)
    private val today: LocalDate get() = clock.toLocalDate()

    // Reading

    fun reading(month: YearMonth): Reading = months[month] ?: Reading.WAITING

    /** Reads a month once. What the page itself has asked for already need not be asked for again. */
    fun look(month: YearMonth, isKnown: Boolean = false, again: Boolean = false) {
        if (isKnown && month !in months) months[month] = Reading.THERE
        if (!again && months[month].let { it == Reading.THERE }) return
        if (months[month] != Reading.THERE) months[month] = Reading.WAITING
        scope.launch {
            val trouble = async(start = CoroutineStart.UNDISPATCHED) { vm.state.first { it.error != null } }
            vm.days.read(month).join()
            yield()
            if (months[month] != Reading.THERE) months[month] = if (trouble.isCompleted) Reading.FAILED else Reading.THERE
            trouble.cancel()
        }
    }

    // Something new, or something written anew

    fun begin(kind: DraftKind, on: LocalDate, at: Int? = null) {
        if (on != day) vm.selectDate(on)
        // Only a reminder needs an hour of its own; a thing to do has none until it is given one.
        val hour = if (kind == DraftKind.REMINDER) freeTime(on, today, clock.toLocalTime(), days.items.mapNotNull { it.minuteOn(on, zone) }) else null
        draft = Draft(
            kind, "", on, at?.let(::timeOf)?.takeIf { kind != DraftKind.SPAN } ?: hour,
            last = if (kind == DraftKind.SPAN) on.plusDays(2) else null,
        )
    }

    fun beginLines(on: LocalDate, at: Int? = null): List<MenuItem> = listOfNotNull(
        // Nobody can be reminded of what is over.
        MenuItem("提醒", GlassIcons.Bell, "到时候她告诉你") { begin(DraftKind.REMINDER, on, at) }
            .takeIf { on > today || on == today && (at ?: 1440) > clock.toLocalTime().minuteOfDay },
        MenuItem("要做的事", GlassIcons.Check, "做完了勾掉") { begin(DraftKind.DAILY, on, at) },
        MenuItem("连着几天", GlassIcons.Ribbon, "给这几天起个名字") { begin(DraftKind.SPAN, on, at) },
    )

    fun openAdd(at: Int? = null) = menus.open(if (at == null) "添加" else "添在 ${Words.sayHour(at / 60f)}", beginLines(day, at))

    fun openDay(on: LocalDate) = menus.open(
        "${Words.sayDate(on)} ${Words.sayWeekday(on)}",
        beginLines(on) + MenuItem("问问 Kin 这一天", GlassIcons.Presence, opensGroup = true) { vm.talk(Words.sayDate(on)) },
    )

    fun keep() {
        val sent = draft ?: return
        if (sent.text.isBlank()) return
        val before = sent.changes?.let { id -> days.items.find { it.id == id } }
        var isKept = false
        val hasLeft = if (sent.changes == null) vm.days.add(sent.written(null)) { isKept = true } != null
            else before != null && vm.days.change(before, sent.written(before)) { isKept = true }
        if (!hasLeft) return
        draft = null
        if (sent.kind != DraftKind.SPAN && sent.day != day) vm.selectDate(sent.day)
        scope.launch {
            // Words that did not arrive come back into the open line.
            vm.state.first { known -> known.busy.none { it.startsWith("calendar/") } }
            yield()
            if (!isKept && draft == null) draft = sent
        }
    }

    /** A day was pressed. While several days are being named, the nearer end of their ribbon goes there. */
    fun press(on: LocalDate) {
        val open = draft
        if (open == null || open.kind != DraftKind.SPAN) {
            if (on == day) return
            // What is being written goes along to the other day; what was only opened to be read stays behind.
            draft = open?.takeIf { it.changes == null || it != days.items.find { item -> item.id == it.changes }?.opened(zone) }?.copy(day = on)
            vm.selectDate(on)
            return
        }
        val last = open.last ?: open.day
        val isNearStart = on < open.day || on <= last && ChronoUnit.DAYS.between(open.day, on) < ChronoUnit.DAYS.between(on, last)
        draft = if (isNearStart) open.copy(day = on) else open.copy(last = on)
    }

    /** An end of several days was pulled. */
    fun stretch(one: Stretch): Boolean {
        if (one.isDraft) {
            draft = draft?.copy(day = one.from, last = one.last)
            return draft != null
        }
        val item = find(one.id) ?: return false
        val anew = item.opened(zone)?.copy(day = one.from, last = one.last) ?: return false
        return vm.days.change(item, anew.written(item))
    }

    // The drops

    fun push(id: String, minute: Int) {
        val open = draft
        if (id == DraftDrop) {
            if (open != null) draft = open.copy(time = timeOf(minute))
            return
        }
        val item = find(id) ?: return
        val on = item.firstDay(zone) ?: return
        if (!vm.days.move(item, on, timeOf(minute))) refused[item.id] = (refused[item.id] ?: 0) + 1
    }

    fun point(id: String) { lit = id.trimEnd('~') }
    fun hold(id: String) { find(id)?.let { menus.open(it.titleOn(day), menu(it)) } }
    private fun find(id: String) = days.items.find { it.id == id.trimEnd('~') }

    // The lines

    override fun tick(item: DayItem) = vm.days.finish(item)

    override fun open(item: DayItem) {
        when {
            item.cycle != null -> looksFor = item.handles.cycle
            item.kind == DayKind.WORK -> {
                vm.selectTask(item.ref.raw.removePrefix("work:"))
                vm.selectTab(KinTab.STUDIO)
            }
            item.kind in shelves -> {
                wish.value = shelves[item.kind]
                vm.selectAlmanacTab(AlmanacTab.PAGES)
            }
            item.kind == DayKind.ROUTINE -> looksFor = RoutinesPlace
            item.isOwn -> draft = item.opened(zone)
            else -> menus.open(item.titleOn(day), menu(item))
        }
    }

    override fun came(item: DayItem) {
        days.cycles.find { it.ref == item.handles.cycle }?.let { note(it, today) }
        looksFor = item.handles.cycle
    }

    override fun menu(item: DayItem): List<MenuItem> {
        val title = item.titleOn(day)
        val ask = MenuItem("问问 Kin", GlassIcons.Presence) { vm.talk(title) }
        val cycle = item.handles.cycle?.let { ref -> days.cycles.find { it.ref == ref } }
        return when {
            item.cycle != null -> listOfNotNull(
                cycle?.takeIf { it.hereDay(today) == null && !it.resting }?.let { MenuItem(Words.cycleAct(it), GlassIcons.Check) { came(item) } },
                MenuItem("看看这一轮", GlassIcons.Refresh) { looksFor = item.handles.cycle }.takeIf { cycle != null }, ask,
            )
            item.kind == DayKind.WORK -> listOf(MenuItem("去工作室看看", GlassIcons.Studio) { open(item) }, ask)
            item.kind in shelves -> listOf(MenuItem("读一读", GlassIcons.Diary) { open(item) }, ask)
            item.kind == DayKind.ROUTINE -> routineLines(item, ask)
            item.isOwn -> ownLines(item, ask)
            else -> listOf(ask)
        }
    }

    private fun routineLines(item: DayItem, ask: MenuItem): List<MenuItem> {
        val routine = days.routines.find { it.ref == item.handles.schedule }
        return listOfNotNull(
            routine?.takeIf { it.on || it.skipped }?.let { MenuItem(if (it.skipped) "下次不跳过了" else "跳过下一次", GlassIcons.Earlier) { vm.days.skip(it) } },
            MenuItem("去固定的事里看看", GlassIcons.Refresh) { looksFor = RoutinesPlace }.takeIf { routine != null }, ask,
        )
    }

    private fun ownLines(item: DayItem, ask: MenuItem): List<MenuItem> {
        val next = nextDayOf(item)
        val isSpan = item.handles.span != null
        return listOfNotNull(
            MenuItem(if (item.done) "还没做完" else "做完了", GlassIcons.Check) { tick(item) }.takeIf { item.handles.daily != null },
            next?.takeIf { !item.done && !isSpan }?.let { to ->
                MenuItem(if (to == today) "挪到今天" else if (to == today.plusDays(1)) "挪到明天" else "挪到后一天", GlassIcons.Tomorrow) { putOff(item, to) }
            },
            MenuItem("提前说", GlassIcons.Bell, item.remindBefore?.takeIf { it > 0 }?.let { leadWords(it).removePrefix("提前 ") }, within = leadLines(item.remindBefore ?: 0) { early ->
                item.opened(zone)?.copy(early = early)?.let { vm.days.change(item, it.written(item)) }
            }).takeIf { !item.done && (!item.allDay || isSpan) },
            MenuItem("改一改", GlassIcons.Pencil) { draft = item.opened(zone) },
            ask,
            MenuItem("移走", GlassIcons.Trash, isDanger = true) { vm.days.remove(item) },
        )
    }

    /** What is left over from another day goes to today, everything else a day further. A reminder has to lie ahead. */
    private fun nextDayOf(item: DayItem): LocalDate? {
        val on = item.firstDay(zone) ?: return null
        if (on >= today) return on.plusDays(1)
        val isOver = item.handles.reminder != null && (item.minuteOn(on, zone) ?: 0) <= clock.toLocalTime().minuteOfDay
        return if (isOver) today.plusDays(1) else today
    }

    private fun putOff(item: DayItem, to: LocalDate) {
        val from = item.firstDay(zone) ?: return
        val at: LocalTime? = item.minuteOn(from, zone)?.let(::timeOf)
        if (!vm.days.move(item, to, at)) return
        val said = "挪到${Words.sayDay(to, today)}了"
        // Nobody can be reminded of a day that is gone.
        if (item.handles.reminder != null && from < today) notices.show(said)
        else notices.offer(said) { find(item.id)?.let { vm.days.move(it, from, at) } }
    }

    // The period, and what else comes round

    /** The day that was struck out because another one was the right one, until that can no longer be taken back. */
    private val instead = HashMap<String, Pair<Ref, LocalDate>>()

    override fun note(cycle: Cycle, day: LocalDate) {
        val last = cycle.last
        if (last != null && last != day && cycle.hereDay(today) != null) {
            instead[cycle.about] = cycle.ref to last
            struck.strike(cycle.ref, last)
        }
        struck.strike(cycle.ref, day, on = false)
        vm.state.value.days.cycles.find { it.ref == cycle.ref }?.let { vm.days.log(it, day) }
    }
    override fun takeBack(offer: Offer) {
        vm.takeBack(offer)
        instead.remove(offer.about)?.let { (ref, day) -> struck.strike(ref, day, on = false) }
    }
    override fun strike(cycle: Cycle, day: LocalDate) {
        struck.strike(cycle.ref, day)
        notices.offer("去掉了") { struck.strike(cycle.ref, day, on = false) }
    }
    override fun change(cycle: Cycle, change: CycleChange) { vm.days.changeCycle(cycle, change) }
    override fun rest(cycle: Cycle, resting: Boolean) { vm.days.restCycle(cycle, resting) }
    override fun remove(cycle: Cycle) = vm.days.removeCycle(cycle)

    // What is fixed

    override fun add(title: String, beat: Beats, whom: Ref) { vm.days.addRoutine(title, beat, whom) }
    override fun change(one: Routine, title: String, beat: Beats?, whom: Ref?) { vm.days.changeRoutine(one, title.takeUnless { it == one.title }, beat, whom) }
    override fun run(one: Routine, on: Boolean) { vm.days.runRoutine(one, on) }
    override fun skip(one: Routine) { vm.days.skip(one) }
    override fun remove(one: Routine) = vm.days.removeRoutine(one)
    override fun talk(one: Routine) = vm.talk(one.title)

    companion object {
        /** Stands for the card of what is fixed. */
        val RoutinesPlace = Any()
    }
}

@Composable
internal fun rememberDayHand(vm: KinViewModel, zone: ZoneId): DayHand {
    val menus = LocalMenus.current
    val notices = Notices.current
    val wish = LocalShelfWish.current
    val scope = rememberCoroutineScope()
    val struck = rememberStruck()
    val kept = Saver<DayHand, Any>(
        save = { hand -> with(Draft.Kept) { save(hand.draft) } },
        restore = { DayHand(vm, menus, notices, scope, zone, wish, struck, Draft.Kept.restore(it)) },
    )
    return rememberSaveable(vm, zone, saver = kept) { DayHand(vm, menus, notices, scope, zone, wish, struck) }
}
