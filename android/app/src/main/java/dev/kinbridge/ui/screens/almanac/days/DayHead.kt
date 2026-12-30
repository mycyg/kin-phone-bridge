package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DayKind
import dev.kinbridge.ui.DayStory
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.DropKind
import dev.kinbridge.ui.art.LightTube
import dev.kinbridge.ui.art.MoonSign
import dev.kinbridge.ui.art.TubeDrop
import dev.kinbridge.ui.art.rememberTubeDay
import dev.kinbridge.ui.art.skyWords
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import java.time.LocalDate
import java.time.ZoneId

/** The day by its name: a large date, its weekday, and how far it is from today. */
@Composable
internal fun DayHead(day: LocalDate, today: LocalDate, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        PassingDay(day, Modifier.weight(1f)) { shown ->
            val said = "${Words.sayDate(shown)}，${Words.sayWeekday(shown)}，${Words.sayPage(shown, today)}"
            Row(
                Modifier.clearAndSetSemantics {
                    contentDescription = said
                    heading()
                },
                Arrangement.spacedBy(15.dp), Alignment.CenterVertically,
            ) {
                Words(shown.dayOfMonth.toString(), style = type.numeralL.onLight().copy(fontSize = 58.sp, lineHeight = 60.sp), lines = 1)
                Column(Modifier.padding(top = 3.dp)) {
                    Words(Words.sayWeekday(shown), style = type.title2.onLight().copy(lineHeight = 31.sp), lines = 1)
                    Words(Words.sayPage(shown, today), style = type.label.onLight(), color = glassColors.ink2, lines = 1)
                }
            }
        }
        AddKey("给这一天添一件", onAdd)
    }
}

/** A round key of glass that stands on the place itself. */
@Composable
internal fun AddKey(about: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = glassColors
    Box(
        modifier.size(48.dp).glassKey(colors, 24.dp).glassClickable(24.dp, onClick = onClick).semantics { contentDescription = about },
        Alignment.Center,
    ) { GlassIcon(GlassIcons.Plus, colors.ink, 20.dp) }
}

/** How long the light lasts and what the moon does. Without a known place there is no telling, and one is asked for it. */
@Composable
internal fun DaySky(astronomy: AstronomySnapshot, today: LocalDate, zone: ZoneId, onWhere: () -> Unit, modifier: Modifier = Modifier) {
    if (!LocalPlaceNow.current.isKnown) return LivingGlassButton("告诉我你们在哪儿，就知道几点天黑", onWhere, modifier, style = GlassButtonStyle.BARE)
    PassingDay(astronomy.date, modifier.padding(horizontal = 8.dp), far = 14.dp) { shown ->
        val sky = remember(shown, astronomy.latitude, astronomy.longitude) { astronomy }
        val light by rememberReckoned("", sky, today) {
            val noonBefore = sky.date.minusDays(1).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            val dayBefore = OfflineAstronomy.computeAstronomy(sky.latitude, sky.longitude, zone, noonBefore)
            Words.sayDaylight(sky, dayBefore, if (shown == today) "昨天" else "前一天").orEmpty()
        }
        val moon = remember(sky) { Words.sayMoon(sky, zone) }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Its line is there before the words are, so that nothing below it moves.
            Words(light, style = type.label.onLight(), color = glassColors.ink2)
            Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                MoonSign(sky.moonPhase.phase.toFloat())
                Words(moon, style = type.label.onLight(), color = glassColors.ink2)
            }
        }
    }
}

/** Something that is still being written, as a drop on the light. */
internal const val DraftDrop = "draft"

/** The day as light. The tube knows how to be touched; here it learns what happened that day and what its drops are. */
@Composable
internal fun DayLight(
    astronomy: AstronomySnapshot, day: LocalDate, today: LocalDate, now: Long, zone: ZoneId, drops: List<TubeDrop>, story: DayStory?,
    onRead: (Float?) -> Unit, onMove: (String, Int) -> Unit, onOpen: (String) -> Unit, onHold: (String) -> Unit, onAdd: (Int) -> Unit, modifier: Modifier = Modifier,
) {
    val place = LocalPlaceNow.current
    val isToday = day == today
    val light = rememberTubeDay(astronomy, place.scene, place.weather.takeIf { isToday }, zone)
    val nowMinute = minuteOf(now, zone)
    // Nobody has felt anything yet in an hour that is still to come.
    val felt = if (isToday) nowMinute / 60f else if (day < today) 24f else -1f
    LightTube(
        light, if (isToday) nowMinute else null, modifier, drops,
        words = { minute, drop -> drop?.label ?: story?.let { Words.hourSays(it, minute / 60f, felt) } ?: skyWords(minute, light) },
        onRead = onRead, onMove = { drop, minute -> onMove(drop.id, minute) }, onOpen = { onOpen(it.id) }, onHold = { onHold(it.id) }, onAdd = onAdd,
    )
}

/** The entries of a day that have an hour, as drops. [refused] counts how often the host would not move one: it then hangs where it was. */
internal fun dropsOf(items: List<DayItem>, day: LocalDate, zone: ZoneId, refused: Map<String, Int>, now: Long): List<TubeDrop> = items.mapNotNull { item ->
    val minute = item.minuteOn(day, zone) ?: return@mapNotNull null
    val family = item.family(zone)
    TubeDrop(
        item.id + "~".repeat(refused[item.id] ?: 0), minute, item.titleOn(day),
        kind = when (family) {
            Family.YOURS -> DropKind.YOURS
            Family.HERS, Family.ROUTINE -> DropKind.HERS
            else -> DropKind.DATE
        },
        isDone = item.done || item.isOver(now), early = item.remindBefore ?: 0, isFixed = !item.isOwn,
    )
}

/** Not ticked off, but over: a reminder that was given. */
internal fun DayItem.isOver(now: Long): Boolean = kind == DayKind.REMINDER && end == null && (start ?: Long.MAX_VALUE) <= now
