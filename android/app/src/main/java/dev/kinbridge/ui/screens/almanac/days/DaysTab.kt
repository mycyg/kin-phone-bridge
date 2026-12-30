package dev.kinbridge.ui.screens.almanac.days

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Cycle
import dev.kinbridge.ui.DayKind
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Recipient
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.about
import dev.kinbridge.ui.art.DropKind
import dev.kinbridge.ui.art.TubeDrop
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.PageBody
import dev.kinbridge.ui.glass.arrives
import dev.kinbridge.ui.on
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.SceneFrameClock
import dev.kinbridge.ui.theme.SkyProjection
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.delay

private val withoutADay = setOf(DayKind.PROMISE, DayKind.HELD, DayKind.WAITING)

/** The day that was today when somebody last looked at this page. */
private var lastToday: LocalDate? = null

/** 日子: this day. Its date and its light, the month around it, what it holds, and under it what comes round by itself. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun DaysTab(state: KinUiState, vm: KinViewModel, astronomy: AstronomySnapshot, projection: SkyProjection, clock: SceneFrameClock) {
    val zone = remember { ZoneId.systemDefault() }
    val now = rememberMinute()
    val today = dayOf(now, zone)
    val day = state.almanac.selectedDate
    val hand = rememberDayHand(vm, zone)
    val days = remember(state.days, hand.struckDays) { state.days.asMeant(hand.struckDays) }
    // Whoever was looking at today goes on looking at today, though a night has passed in between.
    LaunchedEffect(today) {
        if (lastToday.let { it != null && it != today && it == day }) vm.selectDate(today)
        lastToday = today
    }
    val isConfigured = state.settings.baseUrl.isNotBlank()
    LaunchedEffect(day) { hand.look(YearMonth.from(day), isKnown = !isConfigured || days.recipients.isNotEmpty()) }
    // What did not come before may be there now.
    LaunchedEffect(days) { if (hand.reading(YearMonth.from(day)) == Reading.FAILED) hand.look(YearMonth.from(day)) }
    LaunchedEffect(hand.lit) {
        if (hand.lit != null) {
            delay(1_700)
            hand.lit = null
        }
    }

    val draft = hand.draft
    BackHandler(draft != null) { hand.draft = null }
    val notes = remember(days.items, days.cycles, today, draft) { notesOf(days.items, days.cycles, today, zone).with(draft) }
    val story = days.stories[day]
    val drops = remember(days.items, day, draft, hand.refused.toMap(), now) {
        dropsOf(days.on(day, zone).filter { it.id != draft?.changes }, day, zone, hand.refused, now) + listOfNotNull(draft?.drop(day))
    }
    val felt = story?.moods?.lastOrNull { day < today || it.hour * 60 <= minuteOf(now, zone) }?.undertone?.takeIf { day <= today }
    // What is near stands higher. While one looks, a card stays where it is, whatever is noted on it.
    val places = remember(today) { HashMap<Ref, Boolean>() }
    val (near, far) = days.cycles.partition { places.getOrPut(it.ref) { it.isNear(today) } }
    var asksForHour by remember { mutableStateOf(false) }
    var begins by remember { mutableStateOf<Boolean?>(null) }

    @Composable
    fun Rounds(cycles: List<Cycle>, order: Int) = cycles.forEach { cycle ->
        key(cycle.ref) {
            CycleCard(cycle, today, days.recipients, state.offers.firstOrNull { it.about == cycle.about && it.isOnTheSpot }, hand, Modifier.arrives(order).comesIntoSight(hand, cycle.ref))
        }
    }

    PageBody(Modifier.imePadding()) {
        Column(Modifier.arrives(0)) {
            DayHead(day, today, { hand.openAdd() })
            DayLight(
                astronomy, day, today, now, zone, drops, story,
                onRead = { hour ->
                    vm.scrubOrbit(hour)
                    clock.hurry(250)
                },
                onMove = hand::push, onOpen = hand::point, onHold = hand::hold, onAdd = { hand.openAdd(it) },
            )
            DaySky(astronomy, today, zone, { vm.openHouse(HousePage.PLACE) }, Modifier.padding(top = 10.dp))
        }
        MonthCard(day, today, notes, zone, { hand.look(it) }, hand::stretch, hand::openDay, hand::press, Modifier.arrives(1)) {
            if (draft?.kind == DraftKind.SPAN) OpenPlace(Modifier.padding(top = 8.dp)) {
                DraftForm(draft, day, today, days.recipients, { hand.draft = it }, hand::keep, { hand.draft = null })
            }
        }
        DayLines(
            day, today, now, zone, days, { whoseWords(it, days.recipients) }, draft, hand.lit, hand.reading(YearMonth.from(day)), days.incomplete, felt, hand,
            { hand.look(YearMonth.from(day), again = true) }, Modifier.arrives(2),
        ) {
            if (draft != null) OpenPlace {
                DraftForm(draft, day, today, days.recipients, { hand.draft = it }, hand::keep, { hand.draft = null }) { OpenHour(draft) { asksForHour = true } }
            }
        }
        Rounds(near, 3)
        RoutineCard(
            days.routines, days.recipients, now, zone, isKnown = hand.reading(YearMonth.from(day)) == Reading.THERE,
            begins = {
                listOfNotNull(
                    MenuItem("生理期", GlassIcons.Moon, "推算下次大概哪天来") { begins = true }.takeIf { days.cycles.none { it.isPeriod } },
                    MenuItem("隔段时间的事", GlassIcons.Earlier, "定期复查、猫驱虫") { begins = false },
                )
            },
            hand, Modifier.arrives(4).comesIntoSight(hand, DayHand.RoutinesPlace),
        )
        Rounds(far, 5)
        HerHands(
            days.plans, remember(days.items) { days.items.filter { it.start == null && it.kind in withoutADay } }, state.shelf.outNow, now, zone, vm::talk, vm::selectDate,
            Modifier.arrives(6),
        )
        Wishes(days.wishes, vm::talk, { vm.days.letGo(it.ref) }, Modifier.arrives(7))
    }

    if (asksForHour && draft != null) {
        val from = draft.time ?: freeTime(draft.day, today, LocalTime.now(zone), emptyList())
        PickHour("几点", from, { asksForHour = false }, free = draft.kind == DraftKind.DAILY) { hand.draft = hand.draft?.copy(time = it) }
    }
    begins?.let { isPeriod -> NewCycle(isPeriod, today, { begins = null }) { change, last ->
        vm.days.addCycle(change, last) { hand.looksFor = vm.state.value.days.cycles.lastOrNull { it.name == change.name }?.ref }
    } }
}

/** For whom a thing is, when it is not for you. */
private fun whoseWords(whom: Ref?, recipients: List<Recipient>): String? =
    whom?.takeUnless { it == You || it == Herself }?.let { ref -> recipients.find { it.ref == ref } }?.let { Words.beside("给", it.name) }

private fun Draft.drop(day: LocalDate): TubeDrop? =
    minute?.takeIf { this.day == day && kind != DraftKind.SPAN }?.let { TubeDrop(DraftDrop, it, text.ifBlank { "新的这件" }, DropKind.YOURS, early = early) }

/** Several days that are being named already have their ribbon. */
private fun MonthNotes.with(draft: Draft?): MonthNotes {
    if (draft == null || draft.kind != DraftKind.SPAN) return this
    return copy(stretches = stretches.filter { it.id != draft.changes } + Stretch(DraftDrop, draft.day, draft.last ?: draft.day, isLoose = true, isDraft = true))
}

/** Scrolls to this card when somebody asks to see it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.comesIntoSight(hand: DayHand, place: Any): Modifier {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(hand.looksFor) {
        if (hand.looksFor == place) {
            view.bringIntoView()
            hand.looksFor = null
        }
    }
    return bringIntoViewRequester(view)
}
