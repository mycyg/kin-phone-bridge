package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.Asleep
import dev.kinbridge.ui.Health
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.HouseState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.NowState
import dev.kinbridge.ui.Trouble
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import java.time.LocalTime
import java.time.ZoneId
import java.time.Instant

private const val Minute = 60_000L

/** She wakes at this hour when she rests until the morning. */
private const val Morning = 8

/** The next morning in which there is still something left of the night. */
internal fun nextMorning(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
    val here = Instant.ofEpochMilli(now).atZone(zone)
    val day = if (here.hour >= Morning - 1) here.toLocalDate().plusDays(1) else here.toLocalDate()
    return day.atTime(LocalTime.of(Morning, 0)).atZone(zone).toInstant().toEpochMilli()
}

/** 健康: how she is, in one sentence, and a rest when she needs one. */
@Composable
internal fun HealthPage(house: HouseState, now: NowState, isLooking: Boolean, link: LinkState, isSetUp: Boolean, vm: KinViewModel, setUp: () -> Unit, back: () -> Unit) {
    HousePane(HousePage.HEALTH.label, back) {
        FromHome(house.health, link, isSetUp, setUp, vm.house::readHouse) { health ->
            Column {
                HowSheIs(health, now, isLooking, Modifier.foundAs(Find.CHECK)) { vm.house.checkHealth() }
                health.troubles.forEach { TroubleLine(it) }
                Part(Modifier.foundAs(Find.REST).padding(top = 0.dp)) { Rest(health.asleep, { vm.house.rest(it) }) { vm.house.wake() } }
                if (health.recovered.isNotEmpty()) {
                    Hair()
                    Fold("刚好起来的", Modifier.padding(top = 6.dp).showsWhatOpens(), value = Words.howMany(health.recovered.size, "件")) { health.recovered.forEach { Note(it) } }
                }
            }
        }
    }
}

@Composable
private fun HowSheIs(health: Health, now: NowState, isLooking: Boolean, modifier: Modifier = Modifier, look: () -> Unit) {
    val minute = LocalMinute.current
    val count = health.troubles.size
    val title = when {
        health.asleep != null -> "她歇着"
        count == 0 -> "她都好"
        count == 1 -> "有一件事要看看"
        else -> "有${Words.howMany(count, "件事")}要看看"
    }
    val under = if (isLooking) "正在从头看一遍" else listOfNotNull(Words.nowSays(now, health).takeIf { health.asleep == null }, Words.checkedSays(health, minute)).joinToString("，")
    Column(modifier.fillMaxWidth().padding(top = 10.dp, bottom = 20.dp), Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
            Ring(count, health.asleep != null, isLooking)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Words(title, style = type.title2.copy(fontSize = 26.sp, lineHeight = 34.sp))
                Note(under)
            }
        }
        LivingGlassButton(if (isLooking) "正在看" else "看一遍", look, Modifier.fillMaxWidth(), enabled = !isLooking)
    }
}

private const val Pieces = 6
private const val Gap = 10f

/** Six pieces of light around her, one for each thing that is well; while she is looked over they go out and come back in turn. */
@Composable
private fun Ring(troubles: Int, isAsleep: Boolean, isLooking: Boolean) {
    val colors = glassColors
    val round = remember { Animatable(Pieces.toFloat()) }
    val isReduced = LocalReducedMotion.current
    LaunchedEffect(isLooking) {
        if (isLooking && !isReduced) {
            round.snapTo(0f)
            while (true) {
                round.animateTo(Pieces.toFloat(), tween(1500, easing = LinearEasing))
                round.snapTo(0f)
            }
        } else {
            round.animateTo(Pieces.toFloat(), tween(300))
        }
    }
    Box(
        Modifier.size(82.dp).drawBehind {
            val line = 3.dp.toPx()
            val inset = line
            val area = Size(size.width - inset * 2f, size.height - inset * 2f)
            for (piece in 0 until Pieces) {
                val colour = if (isAsleep) colors.depth else if (piece < troubles) colors.warn else colors.ok
                val lit = (round.value - piece).coerceIn(0.18f, 1f)
                val from = piece * 360f / Pieces - 90f + Gap / 2f
                val sweep = 360f / Pieces - Gap
                drawArc(colour, from, sweep, false, Offset(inset, inset), area, 0.16f * lit, Stroke(line * 3f, cap = StrokeCap.Round))
                drawArc(colour, from, sweep, false, Offset(inset, inset), area, lit, Stroke(line, cap = StrokeCap.Round))
            }
        },
        Alignment.Center,
    ) { KinSign(size = 56.dp) }
}

/** What it is, then what one can do about it, each a sentence. */
internal fun Trouble.says(): String =
    listOfNotNull(text, advice).map { it.trim().trimEnd('。') }.filter(String::isNotEmpty).ifEmpty { listOf("过一会儿再看看") }.joinToString("") { "$it。" }

/** What is wrong, since when, and what one can do about it. */
@Composable
private fun TroubleLine(trouble: Trouble) {
    val now = LocalMinute.current
    Hair()
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.spacedBy(3.dp)) {
        StateWord(trouble.title, glassColors.warn)
        Note(trouble.says())
        trouble.since?.let { Words("${Words.sayAgo(it, now)}开始的", style = type.small.withNumerals(), color = glassColors.ink3) }
    }
}

/** Everything she does by herself stands still for a while. One can still talk to her. */
@Composable
private fun Rest(asleep: Asleep?, rest: (Long?) -> Unit, wake: () -> Unit) {
    val now = LocalMinute.current
    val menus = LocalMenus.current
    val haptics = rememberLivingGlassHaptics()
    val until = asleep?.until
    val name = if (asleep == null) "让她歇一会儿" else if (until == null) "歇到你叫醒她" else "歇到${Words.sayWhen(until, now)}"
    val left = until?.takeIf { it > now }?.let { "还有 ${Words.countdown(it - now).run { "$n $unit" }}。" }.orEmpty()
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        LineWords(name, if (asleep == null) "除了和你聊天，别的都先停下。" else left + "聊天照常，别的都停着。", Modifier.weight(1f))
        if (asleep != null) LivingGlassButton("叫醒她", {
            haptics.click()
            wake()
        }, style = GlassButtonStyle.SOLID)
        else LivingGlassButton("歇一会儿", {
            menus.open("歇多久") {
                val moment = System.currentTimeMillis()
                val morning = nextMorning(moment)
                listOf(
                    MenuItem("30 分钟") { rest(moment + 30 * Minute) },
                    MenuItem("到明天早上", detail = "${Words.sayWhen(morning, moment)} 醒") { rest(morning) },
                    MenuItem("直到我叫") { rest(null) },
                )
            }
        }, icon = GlassIcons.Moon)
    }
}
