package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.art.garnet
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassLens
import dev.kinbridge.ui.screens.Sheet
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * The month around the day, and the year behind its name.
 *
 * @param onMonth one looks at another month now.
 * @param onStretch an end of several days was pulled to another day. False when it cannot stay there.
 * @param below what is being written about several days stands under their ribbon.
 */
@Composable
internal fun MonthCard(
    day: LocalDate, today: LocalDate, notes: MonthNotes, zone: ZoneId, onMonth: (YearMonth) -> Unit, onStretch: (Stretch) -> Boolean, onHold: (LocalDate) -> Unit,
    onPick: (LocalDate) -> Unit, modifier: Modifier = Modifier, below: @Composable ColumnScope.() -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var seesYear by remember { mutableStateOf(false) }
    val pager = rememberPagerState(pageOf(YearMonth.from(day))) { MonthCount }
    val lens = remember { DayLens(day) }
    val isReduced = LocalReducedMotion.current
    val tell by rememberUpdatedState(onMonth)
    val choose by rememberUpdatedState(onPick)
    LaunchedEffect(day) { lens.goTo(day, isReduced) }
    LaunchedEffect(day) { pager.leafTo(pageOf(YearMonth.from(day)), isReduced) }
    // Several days that are being named are looked at where they lie.
    val named = notes.stretches.find { it.isDraft }?.from
    LaunchedEffect(named == null) { if (named != null) pager.leafTo(pageOf(YearMonth.from(named)), isReduced) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { tell(monthAt(it)) } }
    var lit by remember { mutableStateOf<Sign?>(null) }
    LaunchedEffect(lit) {
        if (lit != null) {
            delay(5_000)
            lit = null
        }
    }
    fun leaf(to: Int) {
        scope.launch { pager.leafTo(to, isReduced) }
    }
    val stretch by rememberUpdatedState(onStretch)
    val pull = remember { RibbonPull { stretch(it) } }
    pull.held = remember(notes, day) { notes.stretches.filter { it.isLoose && it.isHeld(day) } }
    // The ribbon stays where the finger left it until the calendar says the same.
    LaunchedEffect(notes) { pull.forget() }
    val pulled = pull.pulled
    val seen = remember(notes, pulled) { if (pulled == null) notes else notes.copy(stretches = notes.stretches.map { if (it.id == pulled.id) pulled else it }) }

    /** The lens leaves at once; the day with all that belongs to it follows a frame later. */
    fun pick(to: LocalDate) {
        lit = null
        if (notes.stretches.none { it.isDraft }) scope.launch { lens.goTo(to, isReduced) }
        scope.launch {
            withFrameNanos { }
            choose(to)
        }
    }

    Column(modifier.fillMaxWidth().panel().padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 10.dp)) {
        val shown = monthAt(pager.currentPage)
        MonthHead(
            shown, isAway = shown != YearMonth.from(today) || day != today,
            onYear = { seesYear = true },
            onToday = {
                pick(today)
                leaf(pageOf(YearMonth.from(today)))
            },
            onLeaf = { leaf(pager.targetPage + it) },
        )
        WeekdayNames()
        MonthPages(pager, day, today, lens, seen, zone, showsMoons = true, lit = lit?.let { sign -> { one -> sign.isOn(one, notes) } }, pull = pull, onHold = onHold, onPick = ::pick)
        below()
        if (seesYear) PickMonth(shown, YearMonth.from(today), { seesYear = false }, { leaf(pageOf(it)) }) {
            Legend(notes, shown) {
                seesYear = false
                lit = it
            }
        }
    }
}

/** Leafs there; a month that is far away comes in from next door. */
internal suspend fun PagerState.leafTo(page: Int, isReduced: Boolean) {
    if (page == currentPage && currentPageOffsetFraction == 0f || page !in 0 until pageCount) return
    if (isReduced) return scrollToPage(page)
    if (page - currentPage > 2) scrollToPage(page - 1) else if (currentPage - page > 2) scrollToPage(page + 1)
    animateScrollToPage(page, animationSpec = LivingMotion.springOf(210f, 27f, 0.5f))
}

@Composable
private fun MonthHead(month: YearMonth, isAway: Boolean, onYear: () -> Unit, onToday: () -> Unit, onLeaf: (Int) -> Unit) {
    val colors = glassColors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .glassClickable(15.dp, onClick = onYear)
                .clearAndSetSemantics { contentDescription = "${month.year}年${month.monthValue}月，看别的月份" }
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            PassingDay(month.atDay(1), far = 12.dp) { first ->
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words("${first.monthValue}月", style = type.title2.copy(fontSize = 24.sp), lines = 1)
                    Words("${first.year}", style = type.title3.withNumerals().copy(fontSize = 16.sp), color = colors.ink3, lines = 1)
                }
            }
            GlassIcon(GlassIcons.ChevronDown, colors.ink3, 15.dp)
        }
        Spacer(Modifier.weight(1f))
        if (isAway) LivingGlassButton("今天", onToday, style = GlassButtonStyle.BARE)
        RoundKey(GlassIcons.Back, "上个月", { onLeaf(-1) })
        RoundKey(GlassIcons.ChevronRight, "下个月", { onLeaf(1) })
    }
}

@Composable
private fun WeekdayNames() {
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { }.padding(top = 2.dp, bottom = 3.dp)) {
        for (name in "一二三四五六日") Words(name.toString(), Modifier.weight(1f), type.small.copy(textAlign = TextAlign.Center), glassColors.ink3, 1)
    }
}

@Composable
private fun MonthPages(
    pager: PagerState, day: LocalDate, today: LocalDate, lens: DayLens, notes: MonthNotes, zone: ZoneId, modifier: Modifier = Modifier, showsMoons: Boolean = false,
    reach: ClosedRange<LocalDate>? = null, lit: ((LocalDate) -> Boolean)? = null, pull: RibbonPull? = null, onHold: ((LocalDate) -> Unit)? = null, onPick: (LocalDate) -> Unit,
) {
    val numbers = rememberNumbers()
    HorizontalPager(pager, modifier.fillMaxWidth(), beyondViewportPageCount = 1, pageSpacing = 26.dp, key = { it }) { page ->
        val month = remember(page) { monthAt(page) }
        val moons by rememberReckoned(emptyMap(), month, zone) { if (showsMoons) moonsOf(month, zone) else emptyMap() }
        MonthSheet(month, day, today, lens, notes, moons, numbers, isHere = page == pager.settledPage, reach = reach, lit = lit, pull = pull, onHold = onHold, onPick = onPick)
    }
}

/** The year behind the name of a month: twelve of them, and the years before and after. */
@Composable
private fun PickMonth(
    shown: YearMonth, thisMonth: YearMonth, close: () -> Unit, onPick: (YearMonth) -> Unit, legend: @Composable () -> Unit,
) = Sheet("选择月份", close) {
    val colors = glassColors
    var year by remember { mutableIntStateOf(shown.year) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PassingDay(LocalDate.of(year, 1, 1), Modifier.weight(1f), far = 14.dp) { Words("${it.year}年", Modifier.padding(start = 4.dp), type.title3.withNumerals(), lines = 1) }
        RoundKey(GlassIcons.Back, "前一年", { year-- }, isEnabled = year > monthAt(0).year)
        RoundKey(GlassIcons.ChevronRight, "后一年", { year++ }, isEnabled = year < monthAt(MonthCount - 1).year)
    }
    PassingDay(LocalDate.of(year, 1, 1), far = 40.dp) { first ->
        Column {
            for (row in 0..3) Row(Modifier.fillMaxWidth()) {
                for (n in row * 3 + 1..row * 3 + 3) {
                    val month = YearMonth.of(first.year, n)
                    Box(
                        Modifier
                            .weight(1f)
                            .padding(3.dp)
                            .then(if (month == shown) Modifier.glassLens(colors, 18.dp) else Modifier)
                            .glassClickable(18.dp) {
                                close()
                                onPick(month)
                            }
                            .semantics { selected = month == shown }
                            .height(52.dp),
                        Alignment.Center,
                    ) { Words("${n}月", style = type.title3.withNumerals(), color = if (month == thisMonth) colors.lum else colors.ink, lines = 1) }
                }
            }
        }
    }
    legend()
}

/** What a sign in the month means. */
private enum class Sign(val words: String, val mark: Mark?) {
    YOURS("你的", Mark.YOURS), HERS("她的", Mark.HERS), DATE("纪念日", Mark.DATE), PERIOD("生理期", null);

    fun isOn(day: LocalDate, notes: MonthNotes) =
        if (mark == null) notes.tides.any { day in it.from..it.last } else mark in notes.marks[day].orEmpty()
}

/** What the signs of this month mean. A touch lights their days up. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(notes: MonthNotes, month: YearMonth, onLight: (Sign) -> Unit) {
    val signs = remember(notes, month) { Sign.entries.filter { if (it.mark == null) notes.hasTide(month) else notes.has(it.mark, month) } }
    if (signs.isEmpty()) return
    Hair(Modifier.padding(top = 6.dp))
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
        for (sign in signs) Row(
            Modifier.glassClickable(24.dp) { onLight(sign) }.heightIn(min = 48.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
        ) {
            SignOf(sign.mark)
            Words(sign.words, style = type.label, color = glassColors.ink2, lines = 1)
        }
    }
}

/** The sign of a mark; null is the garnet of a period. */
@Composable
internal fun SignOf(mark: Mark?, modifier: Modifier = Modifier) {
    val colors = glassColors
    val garnet = garnet(colors, LocalPlaceNow.current.daylight)
    Spacer(
        modifier.size(if (mark == null) 14.dp else 7.dp, 7.dp).drawBehind {
            when (mark) {
                Mark.YOURS -> drawCircle(colors.spec, size.minDimension / 2.4f)
                Mark.HERS -> drawCircle(colors.lum, size.minDimension / 2.6f, style = Stroke(1.5.dp.toPx()))
                Mark.DATE -> rotate(45f) { drawRect(colors.lum, Offset(size.width * 0.14f, size.height * 0.14f), size * 0.72f) }
                null -> drawRoundRect(garnet, Offset.Zero, Size(size.width, size.height), CornerRadius(size.height / 2f), alpha = 0.85f)
            }
        },
    )
}

/** Asks for a day: one month to leaf through. The lens runs to the day before the pane goes, so that one sees what was taken. */
@Composable
internal fun PickDay(
    title: String, value: LocalDate, today: LocalDate, close: () -> Unit, reach: ClosedRange<LocalDate>? = null, onPick: (LocalDate) -> Unit,
) = Sheet(title, close) { LittleMonth(value, today, reach) { onPick(it); close() } }

@Composable
internal fun LittleMonth(value: LocalDate, today: LocalDate, reach: ClosedRange<LocalDate>? = null, onPick: (LocalDate) -> Unit) {
    val scope = rememberCoroutineScope()
    val isReduced = LocalReducedMotion.current
    val pager = rememberPagerState(pageOf(YearMonth.from(value))) { MonthCount }
    var chosen by remember(value) { mutableStateOf(value) }
    val lens = remember { DayLens(value) }
    LaunchedEffect(chosen) { lens.goTo(chosen, isReduced) }
    Column {
        val shown = monthAt(pager.currentPage)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Words("${shown.year}年${shown.monthValue}月", Modifier.padding(start = 4.dp), type.title3) }
            RoundKey(GlassIcons.Back, "上个月", { scope.launch { pager.leafTo(pager.targetPage - 1, isReduced) } })
            RoundKey(GlassIcons.ChevronRight, "下个月", { scope.launch { pager.leafTo(pager.targetPage + 1, isReduced) } })
        }
        WeekdayNames()
        MonthPages(pager, chosen, today, lens, NoNotes, ZoneId.systemDefault(), reach = reach) { day ->
            chosen = day
            scope.launch {
                delay(if (isReduced) 0 else 210)
                onPick(day)
            }
        }
    }
}

private val NoNotes = MonthNotes()
