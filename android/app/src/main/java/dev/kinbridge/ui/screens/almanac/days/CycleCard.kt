package dev.kinbridge.ui.screens.almanac.days

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Cycle
import dev.kinbridge.ui.CycleRound
import dev.kinbridge.ui.Offer
import dev.kinbridge.ui.Recipient
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.CycleChange
import dev.kinbridge.ui.actions.Lead
import dev.kinbridge.ui.art.CycleRing
import dev.kinbridge.ui.art.garnet
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.Fold
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingGlassStepper
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.screens.Sheet
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import java.time.LocalDate
import java.time.LocalTime

/** What one can do with something that comes round again. */
internal interface CycleDeeds {
    fun note(cycle: Cycle, day: LocalDate)
    /** Nothing began on that day. */
    fun strike(cycle: Cycle, day: LocalDate)
    fun takeBack(offer: Offer)
    fun change(cycle: Cycle, change: CycleChange)
    fun rest(cycle: Cycle, resting: Boolean)
    fun remove(cycle: Cycle)
}

/** 撤销 comes up where 今天来了 was: what is pressed within this time was meant for the other. */
private const val SteppedUpMs = 420L

private enum class Question { DAY, LENGTH, STAYS, HOUR, WORDS }

/** The name of a card, as every card on this page bears it. */
@Composable
internal fun CardName(text: String, modifier: Modifier = Modifier) =
    Words(text, modifier.semantics { heading() }, type.body.copy(fontWeight = FontWeight.SemiBold, fontSize = type.body.fontSize * 1.06f))

/**
 * 生理期, and whatever else comes round: when does it come next? One ring, one sentence, one thing to press.
 *
 * @param offer it was only just written down, and can still be taken back.
 */
@Composable
internal fun CycleCard(cycle: Cycle, today: LocalDate, recipients: List<Recipient>, offer: Offer?, deeds: CycleDeeds, modifier: Modifier = Modifier) {
    var guess by remember(cycle.ref) { mutableStateOf<Int?>(null) }
    var asks by remember(cycle.ref) { mutableStateOf<Question?>(null) }
    BackHandler(guess != null) { guess = null }
    val name = listOfNotNull(cycle.forWhom?.takeUnless { it == Words.herself }?.let { Words.beside(it, "的") }, cycle.name).reduce { a, b -> Words.beside(a, b) }
    val lines = { cycleLines(cycle, cycle.hereDay(today) != null, recipients, deeds) { asks = it } }
    fun keep(day: LocalDate) {
        guess = null
        deeds.note(cycle, day)
    }

    Column(modifier.fillMaxWidth().panel().holdsMenu(name, lines).padding(start = 18.dp, top = 10.dp, end = 8.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardName(name, Modifier.weight(1f))
            More(name, items = lines)
        }
        Row(Modifier.fillMaxWidth().padding(end = 10.dp, bottom = 6.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
            Ring(cycle, today, guess) { guess = it }
            CycleSays(cycle, today, guess, offer, deeds, Modifier.weight(1f), { guess = null }, { asks = Question.DAY }, ::keep)
        }
        if (cycle.rounds.isNotEmpty()) Rounds(cycle, deeds)
    }
    asks?.let { question -> CycleAsks(question, cycle, today, { asks = null }, deeds, ::keep) }
}

@Composable
private fun Ring(cycle: Cycle, today: LocalDate, guess: Int?, onGuess: (Int?) -> Unit) {
    val day = cycle.day(today)
    val shown = guess ?: day
    val length = cycle.length.takeIf { it > 1 } ?: cycle.usual.takeIf { it > 1 } ?: 28
    val note = Words.cycleUnder(cycle, today)?.takeIf { guess == null } ?: "大约 $length 天一轮"
    CycleRing(
        shown ?: 1, length, note, about = Words.cycleSays(cycle, today) ?: "${cycle.name}，$note", flow = if (day == null) 0 else cycle.stays, likely = cycle.expected,
        figure = shown?.toString().orEmpty(), onTurn = if (day == null) null else onGuess, onTurned = if (day == null) null else { to -> onGuess(to.takeUnless { it == day }) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleSays(
    cycle: Cycle, today: LocalDate, guess: Int?, offer: Offer?, deeds: CycleDeeds, modifier: Modifier, onNever: () -> Unit, onOtherDay: () -> Unit, onKeep: (LocalDate) -> Unit,
) {
    val turned = guess?.let { cycle.startIf(today, it) }
    val isHere = cycle.hereDay(today) != null
    val cameUp = remember(offer?.id) { SystemClock.uptimeMillis() }
    val says = when {
        turned != null -> Words.cycleGuess(cycle, turned, today)
        offer != null -> "${offer.text}。"
        else -> Words.cycleSays(cycle, today)
    }
    Column(modifier) {
        if (says != null) Phrases(says, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, type.body.copy(lineHeight = type.body.lineHeight * 1.06f))
        FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(4.dp), Arrangement.spacedBy(4.dp)) {
            when {
                turned != null -> {
                    LivingGlassButton("记下", { onKeep(turned) })
                    LivingGlassButton("算了", onNever, style = GlassButtonStyle.BARE)
                }
                offer != null -> LivingGlassButton("撤销", { if (SystemClock.uptimeMillis() - cameUp > SteppedUpMs) deeds.takeBack(offer) }, icon = GlassIcons.Undo)
                cycle.resting -> LivingGlassButton("接着推算", { deeds.rest(cycle, false) })
                else -> {
                    if (!isHere) LivingGlassButton(Words.cycleAct(cycle), { onKeep(today) })
                    LivingGlassButton(Words.cycleOther(cycle, isHere), onOtherDay, style = GlassButtonStyle.BARE)
                }
            }
        }
    }
}

private fun cycleLines(cycle: Cycle, isHere: Boolean, recipients: List<Recipient>, deeds: CycleDeeds, ask: (Question) -> Unit): List<MenuItem> {
    val leads = listOf(MenuItem("她自己定", isChosen = cycle.leadDays == null) { deeds.change(cycle, CycleChange(lead = Lead.Hers)) }) + listOf(0, 1, 2, 3, 5).map { days ->
        MenuItem(if (days == 0) "当天" else "提前${Words.howMany(days, "天")}", isChosen = cycle.leadDays == days) { deeds.change(cycle, CycleChange(lead = Lead.Days(days))) }
    } + MenuItem("几点", GlassIcons.Earlier, cycle.remindAt, opensGroup = true) { ask(Question.HOUR) }
    val whom = cycle.whom ?: You
    return listOfNotNull(
        MenuItem(Words.cycleOther(cycle, isHere), GlassIcons.Almanac, "翻开这个月来选") { ask(Question.DAY) },
        MenuItem("多久一次", GlassIcons.Refresh, "${cycle.usual} 天", opensGroup = true) { ask(Question.LENGTH) },
        MenuItem("每次几天", GlassIcons.Ribbon, cycle.lasts?.let { "$it 天" }) { ask(Question.STAYS) }.takeIf { cycle.isPeriod },
        MenuItem("提前提醒", GlassIcons.Bell, Words.cycleLead(cycle).substringBefore('，'), within = leads),
        MenuItem("给谁记的", GlassIcons.Chat, recipientName(whom, recipients), within = recipientLines(whom, recipients) { deeds.change(cycle, CycleChange(whom = it)) }),
        MenuItem("名字和备注", GlassIcons.Pencil) { ask(Question.WORDS) },
        MenuItem(if (cycle.resting) "接着推算" else "先停一停", if (cycle.resting) GlassIcons.Play else GlassIcons.Pause, opensGroup = true) { deeds.rest(cycle, !cycle.resting) },
        MenuItem("删掉", GlassIcons.Trash, isDanger = true) { deeds.remove(cycle) },
    )
}

/** The last rounds, each as a thin tube as long as it took. */
@Composable
private fun Rounds(cycle: Cycle, deeds: CycleDeeds) {
    val rounds = remember(cycle.history) { cycle.rounds.take(6) }
    val longest = rounds.maxOf { it.days }.coerceAtLeast(1)
    Fold("最近几次", Modifier.padding(end = 10.dp)) {
        for (round in rounds) RoundLine(round, longest, if (cycle.isPeriod) cycle.lasts ?: 0 else 0) {
            listOf(MenuItem(if (cycle.isPeriod) "不是这天来的" else "不是这天", GlassIcons.Undo) { deeds.strike(cycle, round.start) })
        }
        Words.cycleHabit(cycle)?.let { Words(it, style = type.small, color = glassColors.ink2) }
    }
}

@Composable
private fun RoundLine(round: CycleRound, longest: Int, stays: Int, lines: () -> List<MenuItem>) {
    val colors = glassColors
    val garnet = garnet(colors, LocalPlaceNow.current.daylight)
    val (day, span) = Words.cycleTurn(round)
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Words(day, Modifier.widthIn(min = 56.dp.forLetters()), type.small.withNumerals(), colors.ink2, 1)
        Spacer(
            Modifier.weight(1f).height(8.dp).drawWithCache {
                val wide = size.width * round.days / longest
                val edge = stays.coerceAtMost(round.days) / longest.toFloat()
                val soft = 10.dp.toPx() / size.width.coerceAtLeast(1f)
                val far = colors.lum.copy(alpha = 0.72f)
                val light = if (stays == 0) Brush.horizontalGradient(listOf(mix(colors.depth, colors.lum, 0.4f), far), 0f, wide) else Brush.horizontalGradient(
                    0f to garnet, edge to garnet, (edge + soft).coerceAtMost(1f) to mix(colors.depth, colors.lum, 0.5f), 1f to far, startX = 0f, endX = size.width,
                )
                val ends = CornerRadius(size.height / 2f)
                val gloss = Brush.verticalGradient(listOf(colors.spec.copy(alpha = 0.45f), colors.spec.copy(alpha = 0f)), 0f, size.height * 0.6f)
                onDrawBehind {
                    drawRoundRect(light, Offset.Zero, Size(wide, size.height), ends, 0.86f)
                    drawRoundRect(gloss, Offset.Zero, Size(wide, size.height), ends)
                }
            },
        )
        Words(span, Modifier.widthIn(min = 38.dp.forLetters()), type.small.withNumerals(), colors.ink2, 1)
        More(day, items = lines)
    }
}

@Composable
private fun CycleAsks(question: Question, cycle: Cycle, today: LocalDate, close: () -> Unit, deeds: CycleDeeds, onKeep: (LocalDate) -> Unit) {
    fun change(change: CycleChange) {
        deeds.change(cycle, change)
        close()
    }
    when (question) {
        Question.DAY -> PickDay(if (cycle.isPeriod) "哪天来的" else "是哪天", today, today, close, reach = LocalDate.MIN..today, onPick = onKeep)
        Question.LENGTH -> Sheet("多久一次", close) { Count(cycle.usual.takeIf { it > 0 } ?: 28, 7..365) { change(CycleChange(length = it)) } }
        Question.STAYS -> Sheet("每次几天", close) { Count(cycle.lasts ?: 5, 1..30) { change(CycleChange(lasts = it)) } }
        Question.HOUR -> PickHour("几点提醒", remember(cycle.remindAt) { runCatching { LocalTime.parse(cycle.remindAt.orEmpty()) }.getOrDefault(LocalTime.of(9, 30)) }, close) { at ->
            if (at != null) deeds.change(cycle, CycleChange(at = at))
        }
        Question.WORDS -> Sheet("名字和备注", close) {
            var name by remember { mutableStateOf(cycle.name) }
            var note by remember { mutableStateOf(cycle.note.orEmpty()) }
            fun keep() {
                if (name.isNotBlank()) change(CycleChange(name = name.trim().takeUnless { it == cycle.name }, note = note.trim().takeUnless { it == cycle.note.orEmpty() }))
            }
            OneLine(name, "名字", { name = it }, ::keep, most = 40)
            OneLine(note, "到时候想看见的一句", { note = it }, ::keep, most = 80)
            Keep("改好了", isReady = name.isNotBlank(), onKeep = ::keep)
        }
    }
}

@Composable
private fun Count(value: Int, range: IntRange, onKeep: (Int) -> Unit) {
    var now by remember { mutableIntStateOf(value) }
    DayStepper("一般", now, range) { now = it }
    Keep("改好了") { onKeep(now) }
}

/** A question with a number of days for an answer. */
@Composable
internal fun DayStepper(asks: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Words(asks, Modifier.weight(1f))
        LivingGlassStepper(value, onChange, range = range, label = { "$it 天" }, decreaseLabel = "少一天", increaseLabel = "多一天")
    }
}

/** The one key at the end of a question. */
@Composable
internal fun Keep(words: String, isReady: Boolean = true, onNever: (() -> Unit)? = null, onKeep: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.End), Alignment.CenterVertically) {
        if (onNever != null) LivingGlassButton("算了", onNever, style = GlassButtonStyle.BARE)
        LivingGlassButton(words, onKeep, enabled = isReady)
    }
}

/** Three questions, and it can count: when was it last, how often, how long. */
@Composable
internal fun NewCycle(isPeriod: Boolean, today: LocalDate, close: () -> Unit, onKeep: (CycleChange, LocalDate?) -> Unit) = Sheet(if (isPeriod) "生理期" else "隔段时间的事", close) {
    var name by remember { mutableStateOf(if (isPeriod) "生理期" else "") }
    var last by remember { mutableStateOf<LocalDate?>(null) }
    var length by remember { mutableIntStateOf(if (isPeriod) 28 else 30) }
    var stays by remember { mutableIntStateOf(5) }
    var asksForDay by remember { mutableStateOf(false) }
    val isHers = isPeriod || Words.isPeriod(name)
    fun keep() {
        if (name.isBlank()) return
        onKeep(CycleChange(name = name.trim(), length = length, lasts = if (isHers) stays else null), last)
        close()
    }
    if (!isPeriod) OneLine(name, "比如定期复查、猫驱虫", { name = it }, {}, most = 40)
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Words(if (isHers) "上次哪天来的" else "上次是哪天", Modifier.weight(1f))
        Choice(last?.let { Words.sayDay(it, today) } ?: "选一天", if (isHers) "上次哪天来的" else "上次是哪天") { asksForDay = true }
    }
    DayStepper("一般多久一次", length, 7..365) { length = it }
    if (isHers) DayStepper("每次几天", stays, 1..30) { stays = it }
    Keep("记下", isReady = name.isNotBlank(), onKeep = ::keep)
    if (asksForDay) PickDay(if (isHers) "上次哪天来的" else "上次是哪天", last ?: today, today, { asksForDay = false }, reach = LocalDate.MIN..today) { last = it }
}

/** A hairline between two lines of a card. */
@Composable
internal fun Modifier.hairAbove(isThere: Boolean): Modifier {
    if (!isThere) return this
    val hair = glassColors.spec.copy(alpha = 0.10f)
    return drawBehind { drawLine(hair, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
}
