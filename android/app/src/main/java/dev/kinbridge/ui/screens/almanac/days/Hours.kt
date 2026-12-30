package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.fadesAtItsEnds
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassLens
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.Sheet
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private val RowHeight = 46.dp
private const val MinuteStep = 5

/** Asks for an hour of the day. [free]: it may as well have none, and [onPick] is then told null. [wholeHours]: no minutes. */
@Composable
internal fun PickHour(
    title: String, value: LocalTime, close: () -> Unit, free: Boolean = false, wholeHours: Boolean = false, onPick: (LocalTime?) -> Unit,
) = Sheet(title, close) {
    var hour by remember { mutableIntStateOf(value.hour) }
    var minute by remember { mutableIntStateOf((value.minute / MinuteStep.toFloat()).roundToInt().coerceAtMost(60 / MinuteStep - 1)) }
    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
        Wheel(24, hour, "点", { it.twoDigits() }) { hour = it }
        Words(":", Modifier.width(28.dp), type.title2.copy(textAlign = TextAlign.Center), glassColors.ink2)
        if (wholeHours) Words("00", Modifier.width(92.dp), type.title2.withNumerals().copy(fontSize = 25.sp, textAlign = TextAlign.Center), glassColors.ink2)
        else Wheel(60 / MinuteStep, minute, "分", { (it * MinuteStep).twoDigits() }) { minute = it }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.End), Alignment.CenterVertically) {
        if (free) LivingGlassButton("不定几点", { onPick(null); close() }, style = GlassButtonStyle.BARE)
        LivingGlassButton("就这时候", { onPick(LocalTime.of(hour, minute * MinuteStep)); close() })
    }
}

private fun Int.twoDigits() = toString().padStart(2, '0')

/** A wheel of numbers under a fixed lens. It snaps, ticks as it turns, and does not pull the pane it stands on. */
@Composable
internal fun Wheel(count: Int, at: Int, about: String, label: (Int) -> String, onTurn: (Int) -> Unit) {
    val colors = glassColors
    val haptics = rememberLivingGlassHaptics()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState(at)
    val turn by rememberUpdatedState(onTurn)
    LaunchedEffect(list) {
        snapshotFlow { list.middle() }.distinctUntilChanged().drop(1).collect {
            haptics.lowTick()
            turn(it)
        }
    }
    val chosen by remember(list) { derivedStateOf { list.middle() } }
    Box(
        Modifier.width(92.dp).height(RowHeight * 5).clearAndSetSemantics {
            contentDescription = about
            stateDescription = label(chosen)
            progressBarRangeInfo = ProgressBarRangeInfo(chosen.toFloat(), 0f..(count - 1f), count - 2)
            setProgress { to ->
                scope.launch { list.animateScrollToItem(to.roundToInt().coerceIn(0, count - 1)) }
                true
            }
        },
        Alignment.Center,
    ) {
        Box(Modifier.width(84.dp).height(RowHeight).glassLens(colors, 16.dp))
        LazyColumn(
            Modifier.nestedScroll(Alone).fadesAtItsEnds(list, 44.dp), list, contentPadding = PaddingValues(vertical = RowHeight * 2),
            flingBehavior = rememberSnapFlingBehavior(list),
        ) {
            items(count) { i ->
                Box(
                    Modifier
                        .width(84.dp)
                        .height(RowHeight)
                        .graphicsLayer {
                            val far = abs(i - list.firstVisibleItemIndex - list.firstVisibleItemScrollOffset / RowHeight.toPx()).coerceAtMost(2.5f)
                            alpha = 1f - far * 0.26f
                            scaleX = 1f - far * 0.09f
                            scaleY = scaleX
                        }
                        .glassClickable(16.dp) { scope.launch { list.animateScrollToItem(i) } },
                    Alignment.Center,
                ) { Words(label(i), style = type.title2.withNumerals().copy(fontSize = 25.sp), lines = 1) }
            }
        }
    }
}

private fun LazyListState.middle(): Int {
    val row = layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: return firstVisibleItemIndex
    return firstVisibleItemIndex + if (firstVisibleItemScrollOffset > row / 2) 1 else 0
}

/** What a wheel leaves over goes to nobody: at its end it simply stands. */
private object Alone : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}
