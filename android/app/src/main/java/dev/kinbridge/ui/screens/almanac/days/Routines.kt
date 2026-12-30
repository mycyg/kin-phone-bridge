package dev.kinbridge.ui.screens.almanac.days

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Beats
import dev.kinbridge.ui.Recipient
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Routine
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassSwitch
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.collections.immutable.toImmutableSet

/** What one can do with something fixed. */
internal interface RoutineDeeds {
    fun add(title: String, beat: Beats, whom: Ref)
    fun change(one: Routine, title: String, beat: Beats?, whom: Ref?)
    fun run(one: Routine, on: Boolean)
    fun skip(one: Routine)
    fun remove(one: Routine)
    fun talk(one: Routine)
}

/** Something fixed while it is being written: [one] is null for something new. */
private data class Fixing(val one: Routine?, val title: String, val days: Set<DayOfWeek>, val at: LocalTime, val whom: Ref) {
    val beat get() = Beats(at, (if (days.size == 7) emptySet() else days).toImmutableSet())
}

private val workdays = DayOfWeek.entries.take(5).toSet()

/**
 * 固定的事: what comes round by itself. One line each, when it comes next, and a switch.
 *
 * @param begins what else can be begun here: 生理期, and other things that come round.
 */
@Composable
internal fun RoutineCard(
    routines: List<Routine>, recipients: List<Recipient>, now: Long, zone: ZoneId, isKnown: Boolean, begins: () -> List<MenuItem>, deeds: RoutineDeeds, modifier: Modifier = Modifier,
) {
    val menus = LocalMenus.current
    var fixing by remember { mutableStateOf<Fixing?>(null) }
    fun begin() { fixing = Fixing(null, "", DayOfWeek.entries.toSet(), LocalTime.of(9, 0), You) }
    val open = fixing
    BackHandler(open != null) { fixing = null }
    val lines: List<Any> = routines + listOfNotNull(open?.takeIf { it.one == null })
    Column(modifier.fillMaxWidth().panel().padding(start = 18.dp, top = 10.dp, end = 8.dp, bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardName("固定的事", Modifier.weight(1f))
            RoundKey(GlassIcons.Plus, "添一件固定的事", {
                menus.open("添一件", listOf(MenuItem("固定的事", GlassIcons.Refresh, "每天，或每周的哪几天", act = ::begin)) + begins())
            })
        }
        LivingRows(lines, { (it as? Routine)?.ref ?: "new" }) { line ->
            val isSecond = lines.indexOf(line) > 0
            when {
                line is Routine && open?.one?.ref == line.ref || line is Fixing -> open?.let { fixed ->
                    OpenPlace(Modifier.padding(top = 6.dp, end = 10.dp, bottom = 8.dp)) {
                        FixingForm(fixed, recipients, { fixing = it }, { fixing = null }) {
                            if (fixed.one == null) deeds.add(fixed.title.trim(), fixed.beat, fixed.whom)
                            else deeds.change(fixed.one, fixed.title.trim(), fixed.beat.takeUnless { it == fixed.one.beat }, fixed.whom.takeUnless { it == fixed.one.whom })
                            fixing = null
                        }
                    }
                }
                line is Routine -> RoutineLine(line, now, zone, deeds, Modifier.hairAbove(isSecond)) {
                    fixing = Fixing(line, line.title, line.beat?.days?.ifEmpty { null }?.toSet() ?: DayOfWeek.entries.toSet(), line.beat?.at ?: LocalTime.of(9, 0), line.whom ?: You)
                }
            }
        }
        if (isKnown && lines.isEmpty()) Words("每天、每周都要的事，记一次就好。", Modifier.padding(end = 12.dp, bottom = 8.dp), type.label, glassColors.ink2)
    }
}

@Composable
private fun RoutineLine(one: Routine, now: Long, zone: ZoneId, deeds: RoutineDeeds, modifier: Modifier = Modifier, onChange: () -> Unit) {
    val colors = glassColors
    val lines = {
        listOfNotNull(
            MenuItem(if (one.skipped) "下次不跳过了" else "跳过下一次", GlassIcons.Earlier) { deeds.skip(one) }.takeIf { one.on || one.skipped },
            // A rhythm only she can write stays hers.
            MenuItem("改一改", GlassIcons.Pencil, act = onChange).takeIf { one.beat != null },
            MenuItem("问问 Kin", GlassIcons.Presence) { deeds.talk(one) },
            MenuItem("移走", GlassIcons.Trash, isDanger = true) { deeds.remove(one) },
        )
    }
    Row(
        modifier
            .fillMaxWidth()
            .holdsMenu(one.title, lines)
            .then(if (one.beat != null) Modifier.glassClickable(14.dp, onClick = onChange) else Modifier)
            .heightIn(min = 64.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Words(one.title, color = if (one.on) colors.ink else colors.ink2)
            routineSmall(one, now, zone)?.let { Phrases(it, Modifier.padding(top = 1.dp), type.small, colors.ink3) }
        }
        More(one.title, items = lines)
        LivingGlassSwitch(one.on, { deeds.run(one, it) }, Modifier.padding(start = 2.dp, end = 6.dp), contentDescription = one.title)
    }
}

/** 每天 08:30，下次明天. Whose it is, only when it is not yours. */
private fun routineSmall(one: Routine, now: Long, zone: ZoneId): String? {
    val whose = when (one.forWhom) {
        null, Words.you -> null
        Words.herself -> "她自己的"
        else -> Words.beside("给", one.forWhom)
    }
    val next = (one.next?.let { dayOf(it, zone) } ?: one.beat?.nextDay(now, zone))?.takeIf { one.on && !one.frozen && !one.skipped }
    return listOfNotNull(whose, Words.routineSays(one), next?.let { Words.beside("下次", Words.sayDay(it, dayOf(now, zone))) }).joinToString("，").ifEmpty { null }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FixingForm(now: Fixing, recipients: List<Recipient>, onChange: (Fixing) -> Unit, onNever: () -> Unit, modifier: Modifier = Modifier, onKeep: () -> Unit) {
    val menus = LocalMenus.current
    val latest = remember { arrayOf(now) }.also { it[0] = now }
    var asksForHour by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun keep() { if (now.title.isNotBlank()) onKeep() }
    fun on(days: Set<DayOfWeek>) { if (days.isNotEmpty()) onChange(latest[0].copy(days = days)) }
    val often = Words.sayBeat(now.days)
    val hour = Words.sayHour(now.at.minuteOfDay / 60f)
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        OneLine(now.title, "固定要做什么？", { onChange(now.copy(title = it)) }, ::keep, Modifier.focusRequester(focus))
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
            Choice(often, "哪几天") {
                menus.open("哪几天") {
                    val days = latest[0].days
                    listOf(
                        MenuItem("每天", isChosen = days.size == 7) { on(DayOfWeek.entries.toSet()) },
                        MenuItem("工作日", isChosen = days == workdays) { on(workdays) },
                    ) + DayOfWeek.entries.mapIndexed { i, day ->
                        MenuItem("周" + "一二三四五六日"[i], isChosen = day in days, opensGroup = i == 0, keepsOpen = true) {
                            on(latest[0].days.let { if (day in it) it - day else it + day })
                        }
                    }
                }
            }
            Choice(hour, "几点") { asksForHour = true }
            Choice(Words.beside("给", recipientName(now.whom, recipients)), "给谁") { menus.open("给谁", recipientLines(now.whom, recipients) { onChange(latest[0].copy(whom = it)) }) }
        }
        Box { Keep(if (now.one == null) "记下" else "改好了", isReady = now.title.isNotBlank(), onNever = onNever, onKeep = ::keep) }
    }
    if (asksForHour) PickHour("几点", now.at, { asksForHour = false }) { if (it != null) onChange(latest[0].copy(at = it)) }
}

/** 每天, 工作日, 周末, 每周一、三. */
private fun Words.sayBeat(days: Set<DayOfWeek>): String = when {
    days.size == 7 -> "每天"
    days == workdays -> "工作日"
    days == setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> "周末"
    else -> "每周" + days.sorted().joinToString("、") { "一二三四五六日"[it.ordinal].toString() }
}
