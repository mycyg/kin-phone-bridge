package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.EventThread
import dev.kinbridge.ui.WeChatEvent
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.pages.lineOf
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** STEP: something happened. TIED: it is settled. OPEN: it still waits. */
internal enum class KnotKind { STEP, TIED, OPEN }

/** @property lead 今天 12:55, 说定了, 还等着: said once, where it begins. */
@Immutable
internal data class Knot(val kind: KnotKind, val lead: String?, val text: String)

private fun leading(kind: KnotKind, lead: String, words: List<String>) = words.mapNotNull(::told).mapIndexed { i, text -> Knot(kind, lead.takeIf { i == 0 }, text) }

private val point = Regex("(\\d)\\.(?=\\d)")
private const val PointThatStays = '\u2024'

/** What a program wrote down, for a person: a file is called by what it is. But 4.5°C is a fact somebody agreed on and is not rounded. */
internal fun told(text: String): String? = Words.plainly(text.replace(point, "$1$PointThatStays"))?.replace(PointThatStays, '.')

/** What happened, what was settled and what is still open, as knots on one line. */
internal fun EventThread.knots(now: Long): ImmutableList<Knot> =
    (course.mapNotNull(::told).mapIndexed { i, step -> Knot(KnotKind.STEP, began?.takeIf { i == 0 }?.let { Words.sayDayOf(it, now) }, step) } +
        leading(KnotKind.TIED, "已约定", settled) + leading(KnotKind.OPEN, "等待中", open)).toImmutableList()

internal fun WeChatEvent.knots(now: Long): ImmutableList<Knot> {
    var last: String? = null
    val steps = notes.sortedBy { it.at ?: 0L }.mapNotNull { note ->
        val lead = note.at?.let { Words.sayWhen(it, now) }
        told(note.text)?.let { Knot(KnotKind.STEP, lead.takeIf { it != last }, it) }?.also { last = lead }
    }
    return (steps + leading(KnotKind.TIED, "已约定", decided) + leading(KnotKind.OPEN, "等待中", open)).toImmutableList()
}

private val Lead = 82.dp
private val Line = 27.dp

/** A thread with its knots, from the first talk to what is still open. At its left the day, or what kind of knot it is. */
@Composable
internal fun KnotLine(knots: ImmutableList<Knot>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) { knots.forEachIndexed { i, knot -> KnotRow(knot, i == 0, i == knots.lastIndex) } }
}

@Composable
private fun KnotRow(knot: Knot, isFirst: Boolean, isLast: Boolean) {
    val colors = glassColors
    val glow = remember(colors) { Glow(colors.lum) }
    val body = type.body.copy(lineHeight = 23.sp)
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = listOfNotNull(knot.lead, knot.text).joinToString("，") }.drawWithCache {
            val x = (Lead + Line / 2).toPx()
            // The middle of the first line of words, whatever their size.
            val y = 7.dp.toPx() + lineOf(body) / 2
            val thin = 1.dp.toPx()
            val thread = colors.lum.copy(alpha = 0.38f)
            val ring = Stroke(1.6.dp.toPx())
            onDrawBehind {
                if (!isFirst || !isLast) drawLine(thread, Offset(x, if (isFirst) y else 0f), Offset(x, if (isLast) y else size.height), thin)
                when (knot.kind) {
                    KnotKind.STEP -> { drawGlow(glow, x, y, 9.dp.toPx(), 0.5f); drawCircle(colors.lum, 3.5.dp.toPx(), Offset(x, y)) }
                    KnotKind.TIED -> {
                        drawGlow(glow, x, y, 12.dp.toPx(), 0.7f)
                        drawCircle(colors.lum, 4.5.dp.toPx(), Offset(x, y))
                        drawCircle(colors.spec, 2.6.dp.toPx(), Offset(x - 0.6.dp.toPx(), y - 0.8.dp.toPx()))
                    }
                    KnotKind.OPEN -> { drawCircle(colors.plane, 4.5.dp.toPx(), Offset(x, y)); drawCircle(colors.lum, 4.dp.toPx(), Offset(x, y), style = ring) }
                }
            }
        }.padding(vertical = 7.dp),
    ) {
        Words(knot.lead.orEmpty(), Modifier.width(Lead).padding(top = 2.5.dp).clearAndSetSemantics { }, type.small.withNumerals().copy(lineHeight = 18.sp), colors.ink2, 1)
        Words(knot.text, Modifier.weight(1f).padding(start = Line + 4.dp).clearAndSetSemantics { }, body)
    }
}
