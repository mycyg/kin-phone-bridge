package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.theme.keepWords

private val breaks = Regex("""[\s，。、；：！？,.;:!?"“”'‘’()（）「」《》·…]+""")
private val han = Regex("[\\u3400-\\u9fff]")

/** They stand in every second sentence and say nothing about what was looked for. */
private val emptyWords =
    "什么 怎么 时候 我们 他们 你们 一个 这个 那个 没有 有没 是不 不是 是什 哪里 哪个 一下 说过 记得 还有 的事".split(' ').toSet()

/** Where the words that were looked for stand in a text: in order, never overlapping. */
internal fun litRanges(text: String, query: String): List<IntRange> {
    val hay = text.lowercase()
    val taken = mutableListOf<IntRange>()
    fun light(needle: String): Boolean {
        var at = hay.indexOf(needle)
        val isThere = at >= 0
        while (at >= 0) {
            val range = at until at + needle.length
            if (taken.none { it.first <= range.last && range.first <= it.last }) taken += range
            at = hay.indexOf(needle, at + needle.length)
        }
        return isThere
    }
    for (term in query.lowercase().split(breaks)) {
        if (term.isEmpty() || light(term) || !han.containsMatchIn(term)) continue
        // 汉字 are written without gaps: the longest pieces they share are what matched.
        for (length in minOf(term.length - 1, 8) downTo 2) {
            for (at in 0..term.length - length) term.substring(at, at + length).takeIf { it !in emptyWords }?.let(::light)
        }
    }
    return taken.sortedBy { it.first }
}

private val joints = Regex("""[\s、，。；·&/]+|与|和|及|跟""")

/** What the name of a topic is made of, 温室 and 传感器 for 温室与传感器: she may know the parts when the whole says nothing to her. */
internal fun partsOf(query: String): List<String> = query.split(joints).filter { it.length > 1 && it != query }.distinct().take(4)

/** The same stretches in [set], which is [text] with its words held together by signs nobody sees. */
internal fun rangesIn(set: String, text: String, ranges: List<IntRange>): List<IntRange> {
    if (set.length == text.length || ranges.isEmpty()) return ranges
    val places = IntArray(text.length)
    var at = 0
    for (i in text.indices) {
        while (set[at] != text[i]) at++
        places[i] = at++
    }
    return ranges.map { places[it.first]..places[it.last] }
}

/** A sentence with a light under the words that were looked for. A listener hears it as it was written. */
@Composable
internal fun LitWords(text: String, query: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = glassColors.ink) {
    var laid by remember { mutableStateOf<TextLayoutResult?>(null) }
    val set = remember(text) { keepWords(text) }
    val ranges = remember(text, query) { if (query.isBlank()) emptyList() else rangesIn(set, text, litRanges(text, query)) }
    val light = glassColors.lum.copy(alpha = 0.40f)
    val under = if (ranges.isEmpty()) Modifier else Modifier.drawBehind {
        val lines = laid ?: return@drawBehind
        for (range in ranges) {
            if (range.last >= lines.layoutInput.text.length) continue
            for (line in lines.getLineForOffset(range.first)..lines.getLineForOffset(range.last)) {
                val from = lines.getHorizontalPosition(maxOf(range.first, lines.getLineStart(line)), true)
                val end = minOf(range.last + 1, lines.getLineEnd(line, true))
                val to = if (end >= lines.getLineEnd(line, true)) lines.getLineRight(line) else lines.getHorizontalPosition(end, true)
                val foot = lines.getLineBaseline(line)
                val high = style.fontSize.toPx()
                drawRect(light, Offset(from, foot - high * 0.26f), Size(to - from, high * 0.36f))
            }
        }
    }
    Text(set, modifier.semantics { this.text = AnnotatedString(text) }.then(under), color = color, style = style, onTextLayout = { laid = it })
}
