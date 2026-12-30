package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.art.CountDial
import dev.kinbridge.ui.glass.Title
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.screens.Hint
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import java.time.ZoneId

/** More than this does not stand in two lines beside the dial. */
private const val LongName = 13

/** @param next null when nothing is planned; [isRead] false while nobody knows yet. */
@Composable
internal fun BoxScope.NextCard(next: DayItem?, isRead: Boolean, now: Long, zone: ZoneId, height: Dp) {
    val time = next?.countdown(now, zone)
    if (next == null || time == null) {
        if (isRead) Words("接下来没有安排", Modifier.align(Alignment.Center), type.voiceM.onLight())
        else Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
            Micro(Card.NEXT.title)
            Waiting(lines = 3)
        }
        return
    }
    val name = next.titleOn(dayOf(now, zone))
    val isLarge = readsLarge()
    Row(Modifier.fillMaxSize().padding(start = 15.dp, end = 18.dp), Arrangement.spacedBy(15.dp), Alignment.CenterVertically) {
        CountDial(time.left, time.figure.n.toString(), time.figure.unit, size = minOf(height - 30.dp, if (isLarge) 124.dp else 146.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            val style = if (name.length > LongName) type.title3.copy(fontSize = 17.5.sp, lineHeight = 23.5.sp) else type.title3.copy(fontSize = 20.sp, lineHeight = 25.sp)
            Title(name, style.onLight(), lines = if (isLarge) 4 else 3)
            next.whenIs(now, zone)?.let { Hint(it, lines = 1) }
        }
    }
}

/** The letters of the phone are set clearly larger, or the phone is narrow: words come first then, and pictures make room. */
@Composable
internal fun readsLarge(): Boolean = LocalDensity.current.fontScale > 1.15f || LocalConfiguration.current.screenWidthDp < 380

/** The quiet name of a card. */
@Composable
internal fun Micro(text: String, modifier: Modifier = Modifier) = Words(text, modifier, type.micro.onLight(), glassColors.ink2, lines = 1)
