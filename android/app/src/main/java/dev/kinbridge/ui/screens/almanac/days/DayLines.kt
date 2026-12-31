package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Cycle
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DaysState
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.garnet
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.KinSign
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.hair
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.glass.rowLens
import dev.kinbridge.ui.on
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.keepWords
import dev.kinbridge.ui.theme.withNumerals
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Whether a month has been read. */
internal enum class Reading { WAITING, THERE, FAILED }

/** What one can do with a line. */
internal interface LineDeeds {
    fun tick(item: DayItem)
    fun open(item: DayItem)
    fun menu(item: DayItem): List<MenuItem>
    /** 来了: answered at the end of the line itself. */
    fun came(item: DayItem)
}

private sealed interface Line {
    val key: String
    /** Null for the whole day, which stands before everything else. */
    val minute: Int?
}
@Immutable private data class Thing(val item: DayItem, val family: Family, override val key: String, override val minute: Int?) : Line
@Immutable private data class Now(override val minute: Int) : Line { override val key get() = "now" }
@Immutable private data class Open(override val minute: Int?) : Line { override val key get() = "open" }

private val timeWidth: Dp @Composable get() = 45.dp.forLetters()
private val PointWidth = 26.dp

/** What the day holds, as a line in time: the hour, a point, the thing, and at most one small line that is of use. */
@Composable
internal fun DayLines(
    day: LocalDate, today: LocalDate, now: Long, zone: ZoneId, days: DaysState, whose: (Ref?) -> String?, draft: Draft?, lit: String?, reading: Reading,
    isPartial: Boolean, herWord: String?, deeds: LineDeeds, onAgain: () -> Unit, modifier: Modifier = Modifier, openLine: @Composable () -> Unit,
) {
    val minute = minuteOf(now, zone)
    Column(modifier.fillMaxWidth().panel().padding(start = 12.dp, top = 12.dp, end = 6.dp, bottom = 12.dp)) {
        PassingDay(day, far = 28.dp) { shown ->
            val isHere = shown == day
            val items = remember(days.items, shown, zone) { days.on(shown, zone) }
            val due = remember(days.cycles, today) { days.cycles.filter { it.hereDay(today) == null && !it.resting } }
            val lines = remember(items, shown, zone, draft?.changes, draft?.minute, draft?.kind, isHere, if (shown == today) minute else -1) {
                linesOf(items, shown, zone, draft.takeIf { isHere }, if (shown == today) minute else null)
            }
            Column {
                LivingRows(lines, { it.key }) { line ->
                    val place = lines.indexOf(line)
                    val isFirst = place <= 0
                    val isLast = place == lines.lastIndex
                    when (line) {
                        is Now -> NowLine(line.minute)
                        is Open -> openLine()
                        is Thing -> ThingLine(
                            line, shown, now, zone, whose(line.item.whom), isFirst, isLast, line.item.id == lit,
                            due.takeIf { shown == today }?.find { it.ref == line.item.handles.cycle }, deeds,
                        )
                    }
                }
                if (lines.isEmpty()) when (reading) {
                    Reading.THERE -> Empty(if (shown < today) "这天没留下什么。" else "这一天还空着。")
                    Reading.WAITING -> Waiting(Modifier.padding(10.dp), 4)
                    Reading.FAILED -> Again(onAgain)
                }
            }
        }
        if (isPartial) Again(onAgain, words = "部分内容加载失败，请重试")
        if (herWord != null) HerWord(herWord)
    }
}

private fun linesOf(items: List<DayItem>, day: LocalDate, zone: ZoneId, draft: Draft?, nowMinute: Int?): List<Line> {
    val used = HashSet<String>()
    val things: List<Line> = items.filter { it.id != draft?.changes || draft.kind == DraftKind.SPAN }.map { item ->
        var key = item.id
        while (!used.add(key)) key += "+"
        Thing(item, item.family(zone), key, item.minuteOn(day, zone))
    }
    val open = draft?.takeIf { it.kind != DraftKind.SPAN }?.let { Open(it.minute) }
    val all = (things + listOfNotNull(open)).sortedBy { it.minute ?: -1 }
    // Now has nothing to run through on an empty day.
    if (nowMinute == null || all.isEmpty()) return all
    val before = all.count { (it.minute ?: -1) <= nowMinute }
    return all.take(before) + Now(nowMinute) + all.drop(before)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThingLine(
    line: Thing, day: LocalDate, now: Long, zone: ZoneId, whose: String?, isFirst: Boolean, isLast: Boolean, isLit: Boolean, due: Cycle?, deeds: LineDeeds,
) {
    val colors = glassColors
    val item = line.item
    val family = line.family
    val title = item.titleOn(day)
    val isDoor = item.kind in doors
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(isLit) { if (isLit) view.bringIntoView() }
    val light = animateFloatAsState(if (isLit) 0.62f else 0f, tween(if (isLit) 120 else 420), label = "lit")
    val glow = rememberGlow(title to line.minute)
    val hair = colors.hair
    val timeWidth = timeWidth
    Row(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(view)
            .rowLens(colors, 16.dp) { maxOf(light.value, glow()) }
            .drawBehind {
                // The thread on which the points hang.
                val x = (timeWidth + PointWidth / 2 + 8.dp).toPx()
                val knot = 21.dp.toPx()
                if (!isFirst || !isLast) drawLine(hair, Offset(x, if (isFirst) knot else 0f), Offset(x, if (isLast) knot else size.height), 1.dp.toPx())
            }
            .holdsMenu(title) { deeds.menu(item) }
            .glassClickable(16.dp) { deeds.open(item) }
            .heightIn(min = 48.dp)
            .padding(vertical = 9.dp),
    ) {
        Words(
            hourWords(item, family, line.minute, zone), Modifier.width(timeWidth).padding(top = 3.dp),
            type.label.withNumerals().copy(textAlign = TextAlign.End), colors.ink2, 1,
        )
        Box(Modifier.padding(horizontal = 8.dp).size(PointWidth, 24.dp), Alignment.Center) {
            if (item.handles.daily != null && item.cycle == null) Tick(item.done, title) { deeds.tick(item) } else Point(family)
        }
        Column(Modifier.weight(1f)) {
            val isTicked = item.done && item.handles.daily != null
            Title(title, isTicked, isDoor, if (isTicked || item.idle || item.isOver(now)) colors.ink2 else colors.ink)
            val small = smallLine(item, family, day, now, zone, whose)
            if (small != null) Words(small, Modifier.padding(top = 1.dp), type.small, colors.ink3)
        }
        if (due != null) LivingGlassButton(if (due.isPeriod) "来了" else Words.cycleAct(due), { deeds.came(item) }, Modifier.padding(start = 6.dp).align(Alignment.CenterVertically))
        More(title, Modifier.height(44.dp).graphicsLayer { translationY = -10.dp.toPx(); alpha = 0.8f }) { deeds.menu(item) }
    }
}

/** 16:00, 全天, or for several days how many they are. */
private fun hourWords(item: DayItem, family: Family, minute: Int?, zone: ZoneId): String {
    val first = item.firstDay(zone)
    val last = item.lastDay(zone)
    return if (family == Family.SPAN && first != null && last != null) Words.howMany(ChronoUnit.DAYS.between(first, last).toInt() + 1, "天")
        else minute?.let { Words.sayHour(it / 60f) } ?: "全天"
}

private fun smallLine(item: DayItem, family: Family, day: LocalDate, now: Long, zone: ZoneId, whose: String?): String? {
    val says = if (family != Family.SPAN) Words.itemSays(item, now, zone) else {
        val first = item.firstDay(zone) ?: day
        val last = item.lastDay(zone) ?: day
        "${Words.sayDate(first)}到${Words.sayDate(last)}，第 ${ChronoUnit.DAYS.between(first, day) + 1} 天"
    }
    return listOfNotNull(whose, says).joinToString("，").ifEmpty { null }
}

/** What the entry says. A line runs through it when it is done; what opens something of hers is in her hand, with a thread under it. */
@Composable
private fun Title(text: String, isDone: Boolean, isDoor: Boolean, ink: Color) {
    val colors = glassColors
    val through = animateFloatAsState(if (isDone) 1f else 0f, movesBy(LivingMotion.Sheet), label = "done")
    var set by remember { mutableStateOf<TextLayoutResult?>(null) }
    val style: TextStyle = if (isDoor) type.voiceM.copy(lineHeight = type.body.lineHeight * 1.08f)
        else type.body.copy(fontSize = type.body.fontSize * 1.04f, lineHeight = type.body.lineHeight * 1.05f)
    val thread = colors.spec.copy(alpha = 0.26f)
    val stroke = colors.ink3
    Text(
        remember(text) { keepWords(text) },
        Modifier.drawWithContent {
            val lines = set
            if (isDoor && lines != null) for (i in 0 until lines.lineCount) {
                val y = lines.getLineBaseline(i) + 5.dp.toPx()
                drawLine(thread, Offset(lines.getLineLeft(i), y), Offset(lines.getLineRight(i), y), 1.dp.toPx())
            }
            drawContent()
            if (lines == null || through.value <= 0.001f) return@drawWithContent
            var left = (0 until lines.lineCount).sumOf { (lines.getLineRight(it) - lines.getLineLeft(it)).toDouble() }.toFloat() * through.value
            for (i in 0 until lines.lineCount) {
                val from = lines.getLineLeft(i)
                val wide = (lines.getLineRight(i) - from).coerceAtMost(left)
                if (wide <= 0f) break
                val y = (lines.getLineTop(i) + lines.getLineBottom(i)) / 2f + 0.5.dp.toPx()
                drawLine(stroke, Offset(from, y), Offset(from + wide, y), 1.1.dp.toPx())
                left -= wide
            }
        }.semantics { contentDescription = text },
        color = ink, style = style, onTextLayout = { set = it },
    )
}

/** Done, or not yet: a small bead that fills with light. */
@Composable
internal fun Tick(isDone: Boolean, about: String, onTick: () -> Unit) {
    val colors = glassColors
    val haptics = rememberLivingGlassHaptics()
    val fill = animateFloatAsState(if (isDone) 1f else 0f, movesBy(LivingMotion.springOf(420f, 24f)), label = "tick")
    Box(
        Modifier
            .requiredSize(48.dp)
            .toggleable(isDone, null, null, role = Role.Checkbox) {
                haptics.click()
                onTick()
            }
            .semantics { contentDescription = "做完了，$about" },
        Alignment.Center,
    ) {
        Spacer(
            Modifier.size(24.dp).drawBehind {
                val there = fill.value.coerceIn(0f, 1.2f)
                val round = 11.dp.toPx()
                if (there < 1f) {
                    drawCircle(colors.void, round, alpha = 0.24f * (1f - there))
                    drawCircle(colors.spec, round - 0.75.dp.toPx(), alpha = 0.60f * (1f - there), style = Stroke(1.5.dp.toPx()))
                    drawCircle(colors.lum, 3.4.dp.toPx() * (1f - there), alpha = 0.95f)
                }
                if (there > 0f) {
                    drawCircle(colors.lum, round * 1.5f * there, alpha = 0.16f * there.coerceAtMost(1f))
                    drawCircle(mix(colors.spec, colors.lum, 0.42f), round * (0.3f + 0.7f * there), alpha = there.coerceAtMost(1f))
                }
            },
        )
        GlassIcon(GlassIcons.Check, colors.onSolid, Modifier.size(14.dp).graphicsLayer {
            alpha = fill.value.coerceIn(0f, 1f)
            scaleX = 0.4f + 0.6f * fill.value
            scaleY = scaleX
        })
    }
}

/** The point of a line, by whose it is. */
@Composable
private fun Point(family: Family) {
    val colors = glassColors
    val garnet = garnet(colors, LocalPlaceNow.current.daylight)
    Spacer(
        Modifier.size(20.dp, 12.dp).drawBehind {
            val middle = center
            when (family) {
                Family.YOURS -> drawCircle(colors.spec, 3.2.dp.toPx(), middle)
                Family.HERS -> drawCircle(colors.lum, 3.9.dp.toPx(), middle, style = Stroke(1.5.dp.toPx()))
                Family.ROUTINE -> drawCircle(colors.ink3, 2.6.dp.toPx(), middle)
                Family.DATE -> rotate(45f, middle) {
                    val side = 7.dp.toPx()
                    drawRect(colors.lum, Offset(middle.x - side / 2f, middle.y - side / 2f), Size(side, side))
                }
                Family.SPAN, Family.CYCLE -> {
                    val high = 8.dp.toPx()
                    val hue = if (family == Family.CYCLE) garnet else mix(colors.depth, colors.lum, 0.4f)
                    val wide = 18.dp.toPx()
                    drawRoundRect(hue, Offset(middle.x - wide / 2f, middle.y - high / 2f), Size(wide, high), CornerRadius(high / 2f))
                }
            }
        },
    )
}

/** Now, between what was and what comes. */
@Composable
private fun NowLine(minute: Int) {
    val colors = glassColors
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Words(Words.sayHour(minute / 60f), Modifier.width(timeWidth), type.small.withNumerals().copy(textAlign = TextAlign.End), colors.lum, 1)
        Spacer(
            Modifier.weight(1f).height(12.dp).drawWithCache {
                val from = 9.dp.toPx()
                val y = size.height / 2f
                val ray = Brush.horizontalGradient(listOf(colors.lum, colors.lum.copy(alpha = 0f)), from, size.width)
                val seed = mix(colors.lum, colors.spec, 0.4f)
                onDrawBehind {
                    drawLine(ray, Offset(from, y), Offset(size.width, y), 1.5.dp.toPx())
                    drawCircle(colors.lum, 7.dp.toPx(), Offset(from, y), 0.22f)
                    drawCircle(seed, 3.dp.toPx(), Offset(from, y))
                }
            },
        )
    }
}

/** One line of hers at the foot of the day. */
@Composable
private fun HerWord(words: String) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 10.dp, end = 12.dp, bottom = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        KinSign(size = 26.dp)
        Words(words, Modifier.weight(1f), type.voiceM.copy(lineHeight = type.body.lineHeight * 1.1f), glassColors.ink2)
    }
}

/** What stands before the field of an open line: its hour, which can be pressed and set, as the drop on the light can be pushed. */
@Composable
internal fun OpenHour(draft: Draft, onHour: () -> Unit) {
    val said = draft.time?.let { Words.sayHour(it.minuteOfDay / 60f) } ?: "全天"
    Box(
        Modifier.size(timeWidth + 6.dp, 48.dp).glassClickable(14.dp, onClick = onHour).clearAndSetSemantics { contentDescription = "提醒时间"; stateDescription = said },
        Alignment.Center,
    ) { Words(said, style = type.label.withNumerals(), color = glassColors.ink, lines = 1) }
    Box(Modifier.padding(horizontal = 3.dp).size(20.dp, 24.dp), Alignment.Center) { Point(Family.YOURS) }
}

/** The light in which an open line stands. */
@Composable
internal fun OpenPlace(modifier: Modifier = Modifier, form: @Composable () -> Unit) {
    val colors = glassColors
    Box(modifier.fillMaxWidth().staysAboveKeys().rowLens(colors, 20.dp) { 0.42f }.padding(start = 4.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)) { form() }
}
