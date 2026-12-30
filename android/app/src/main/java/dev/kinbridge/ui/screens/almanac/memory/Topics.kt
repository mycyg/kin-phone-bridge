package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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

private const val MostTopics = 18
private const val WeekMs = 7 * 86_400_000L

/** How a topic is written: larger the more often it came up, brighter the later. Both 0..1. */
internal data class Weight(val topic: Topic, val often: Float, val near: Float)

internal fun weighed(topics: List<Topic>, now: Long): ImmutableList<Weight> {
    val shown = topics.sortedByDescending { it.count ?: 0 }.take(MostTopics)
    val most = shown.firstOrNull()?.count ?: 0
    val least = shown.lastOrNull()?.count ?: 0
    return shown.map { topic ->
        Weight(
            topic, if (most > least) ((topic.count ?: 0) - least) / (most - least).toFloat() else 0.5f,
            topic.at?.let { 1f - (now - it).coerceIn(0L, WeekMs) / WeekMs.toFloat() } ?: 0f,
        )
    }.toImmutableList()
}

/** What she comes back to, as words of different weight. A pressed one goes up into the field; until it is there, [gone] is not here. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Topics(topics: List<Topic>, now: Long, gone: String?, pick: (Topic, LayoutCoordinates?, TextUnit) -> Unit) {
    val colors = glassColors
    val words = remember(topics, now) { weighed(topics, now) }
    Column(Modifier.padding(14.dp, 14.dp, 14.dp, 18.dp)) {
        Words("她常想起", style = quiet, color = colors.ink2)
        FlowRow(Modifier.padding(top = 6.dp), Arrangement.spacedBy(26.dp), Arrangement.spacedBy(2.dp)) {
            words.forEachIndexed { i, one ->
                val place = remember(one.topic.ref) { arrayOfNulls<LayoutCoordinates>(1) }
                val size = (21 + 15 * one.often).sp
                Box(
                    Modifier.comesIn(i).graphicsLayer { alpha = if (gone == one.topic.title) 0f else 1f }.glassClickable(12.dp) { pick(one.topic, place[0], size) }
                        .heightIn(min = 48.dp).widthIn(min = 44.dp).align(Alignment.CenterVertically),
                    Alignment.CenterStart,
                ) {
                    Words(
                        one.topic.title, Modifier.onGloballyPositioned { place[0] = it }, type.title2.copy(fontSize = size, lineHeight = size * 1.3f),
                        mix(colors.ink2, colors.ink, 0.45f + 0.55f * one.near), lines = 2,
                    )
                }
            }
        }
    }
}
