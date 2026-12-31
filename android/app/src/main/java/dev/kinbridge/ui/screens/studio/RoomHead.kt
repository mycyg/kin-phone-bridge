package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Seat
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.KinWordmark
import dev.kinbridge.ui.art.MovableLight
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.fadesAtItsSides
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.hair
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.unfolds
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals

/**
 * The name of the task, what came of it, and everything that can be done with it.
 *
 * @param crew who works on it, where there is no height for a line of their own.
 */
@Composable
internal fun RoomHead(
    task: WorkTask, results: Unfold, isRenaming: Boolean, onBack: () -> Unit, onResults: () -> Unit, onRenamed: (String?) -> Unit, crew: (@Composable () -> Unit)?, menu: () -> List<MenuItem>,
) {
    val name = type.title3.copy(fontSize = 19.sp, lineHeight = 25.sp)
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp, end = 6.dp).heightIn(min = 54.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        RoundKey(GlassIcons.Back, "回到列表", onBack)
        if (isRenaming) NameField(task.title, name, onRenamed, Modifier.weight(1f).padding(end = 8.dp))
        else Words(task.title, Modifier.weight(1f).semantics { heading() }, name, lines = 2)
        if (!isRenaming) crew?.invoke()
        if (task.files.isNotEmpty() && !task.confidential && !isRenaming) ResultsKey(task.files.size, Modifier.unfolds(results), onResults)
        More(task.title, items = menu)
    }
}

@Composable
private fun ResultsKey(count: Int, modifier: Modifier, onPress: () -> Unit) {
    val colors = glassColors
    Row(
        modifier.glassKey(colors, 20.dp).glassClickable(20.dp, onClick = onPress).semantics(mergeDescendants = true) { contentDescription = "结果，${Words.howMany(count, "个文件")}" }
            .heightIn(min = 40.dp).padding(horizontal = 14.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        Words("结果", style = type.label, lines = 1)
        Words(count.toString(), style = type.label.withNumerals(), color = colors.ink3, lines = 1)
    }
}

/** Who works on it, each with its letter in glass, how far it may go, and a menu of its own. */
@Composable
internal fun Lineup(task: WorkTask, now: Long, menuOf: (Seat) -> List<MenuItem>, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    Row(modifier.fillMaxWidth().fadesAtItsSides(scroll).horizontalScroll(scroll).padding(horizontal = 9.dp), Arrangement.spacedBy(2.dp)) {
        task.seats.forEach { seat -> SeatKey(seat, now) { menuOf(seat) } }
    }
}

/** The same without a word: the light in the glass, the ring around it, and the menu behind it. */
@Composable
internal fun LineupInShort(task: WorkTask, now: Long, menuOf: (Seat) -> List<MenuItem>, modifier: Modifier = Modifier) {
    val menus = LocalMenus.current
    Row(modifier) {
        task.seats.forEach { seat ->
            Box(
                Modifier.holdsMenu(seat.helper.name) { menuOf(seat) }.glassClickable(20.dp) { menus.open(seat.helper.name) { menuOf(seat) } }
                    .semantics { contentDescription = Words.helperSays(seat, now) }.size(38.dp, 44.dp),
                Alignment.Center,
            ) { FaceOf(seat.helper, size = 28.dp, left = seat.quota?.left, isBusy = seat.busy != null) }
        }
    }
}

@Composable
private fun SeatKey(seat: Seat, now: Long, menu: () -> List<MenuItem>) {
    val menus = LocalMenus.current
    val under = remember(seat, now) { Words.seatSays(seat, now) }
    Row(
        Modifier
            .holdsMenu(seat.helper.name, menu)
            .glassClickable(24.dp) { menus.open(seat.helper.name, items = menu) }
            .heightIn(min = 48.dp)
            .padding(start = 7.dp, end = 13.dp),
        Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
    ) {
        FaceOf(seat.helper, size = 30.dp, left = seat.quota?.left, isBusy = seat.busy != null)
        Column {
            if (seat.helper.isKin) KinWordmark(height = 16.dp, ink = glassColors.ink, contentDescription = seat.helper.name)
            else Words(seat.helper.name, style = type.label, lines = 1)
            if (under != null) Words(under, style = type.small.copy(fontSize = 11.5.sp, lineHeight = 15.sp).withNumerals(), color = glassColors.ink2, lines = 1)
        }
    }
}

/** What is private stays at home, and says so once. */
@Composable
internal fun PrivateLine(modifier: Modifier = Modifier) {
    val colors = glassColors
    Row(modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        GlassIcon(GlassIcons.Lock, colors.ink2, 15.dp)
        Words("内容只留在家里的电脑上", style = type.label, color = colors.ink2)
    }
}

/** The line below the head; where the work can be measured it carries the light as far as it has come. */
@Composable
internal fun RoomLight(measure: Float?, modifier: Modifier = Modifier) {
    val colors = glassColors
    val share = animateFloatAsState(measure ?: 0f, movesBy(LivingMotion.springOf(60f, 15f)), label = "measure")
    val glow = remember(colors) { Glow(colors.lum) }
    val light = remember(colors) { MovableLight.straight(0f to Color.Transparent, 0.6f to colors.lum.copy(alpha = 0.6f), 1f to colors.lum) }
    Box(modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Spacer(
            Modifier.fillMaxWidth().height(9.dp).drawBehind {
                inDp { width, height ->
                    val middle = height / 2f
                    drawRect(colors.hair, Offset(0f, middle - 0.5f), Size(width, 1f))
                    if (measure == null) return@inDp
                    val end = width * share.value.coerceIn(0f, 1f)
                    drawRect(light.along(0f, 0f, end.coerceAtLeast(1f), 0f), Offset(0f, middle - 0.75f), Size(end, 1.5f))
                    drawGlow(glow, end, middle, 12f, 0.6f)
                    drawRoundRect(colors.spec, Offset(end - 1.25f, middle - 4.5f), Size(2.5f, 9f), CornerRadius(2f))
                }
            },
        )
    }
}
