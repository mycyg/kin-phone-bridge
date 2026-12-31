package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Topic
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.pages.quiet
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

private const val CollapsedTopics = 8
private const val WeekMs = 7 * 86_400_000L

/** How a topic is written: stronger the more often it came up, brighter the later. Both 0..1. */
internal data class Weight(val topic: Topic, val often: Float, val near: Float)

internal fun weighed(topics: List<Topic>, now: Long): ImmutableList<Weight> {
    val shown = topics.sortedByDescending { it.count ?: 0 }
    val most = shown.firstOrNull()?.count ?: 0
    val least = shown.lastOrNull()?.count ?: 0
    return shown.map { topic ->
        Weight(
            topic, if (most > least) ((topic.count ?: 0) - least) / (most - least).toFloat() else 0.5f,
            topic.at?.let { 1f - (now - it).coerceIn(0L, WeekMs) / WeekMs.toFloat() } ?: 0f,
        )
    }.toImmutableList()
}

internal fun recentTopics(topics: List<Topic>, now: Long) =
    weighed(topics, now).sortedByDescending { it.topic.at }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Topics(topics: List<Topic>, now: Long, gone: String?, pick: (Topic, LayoutCoordinates?, TextUnit) -> Unit) {
    val colors = glassColors
    val words = remember(topics, now) { recentTopics(topics, now) }
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val inset = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp)
    val style = type.label.copy(fontSize = 14.sp, lineHeight = 19.sp)
    Column(Modifier.padding(14.dp, 14.dp, 14.dp, 18.dp)) {
        Words("她常想起", style = quiet, color = colors.ink2)
        FlowRow(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            (if (expanded) words else words.take(CollapsedTopics)).forEachIndexed { i, one ->
                val place = remember(one.topic.ref) { arrayOfNulls<LayoutCoordinates>(1) }
                val size = style.fontSize
                Box(
                    Modifier.comesIn(i).graphicsLayer { alpha = if (gone == one.topic.title) 0f else 1f }
                        .background(colors.ink.copy(alpha = 0.045f + 0.035f * one.often), shape)
                        .glassClickable(14.dp) { pick(one.topic, place[0], size) }
                        .then(inset),
                    Alignment.CenterStart,
                ) {
                    Words(
                        one.topic.title, Modifier.onGloballyPositioned { place[0] = it }, style,
                        mix(colors.ink2, colors.ink, 0.65f + 0.35f * one.near), lines = 1,
                    )
                }
            }
            if (words.size > CollapsedTopics) {
                Box(
                    Modifier.background(colors.ink.copy(alpha = 0.04f), shape)
                        .glassClickable(14.dp) { expanded = !expanded }.then(inset),
                    Alignment.Center,
                ) {
                    Words(if (expanded) "收起" else "更多话题", style = style, color = colors.ink2, lines = 1)
                }
            }
        }
    }
}
