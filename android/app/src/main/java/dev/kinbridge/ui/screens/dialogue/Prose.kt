package dev.kinbridge.ui.screens.dialogue

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import dev.kinbridge.ui.Recalled
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.theme.keepLastLine

/** Words ready to be set: what a program writes for emphasis has become emphasis. [placeOf] finds a letter of the original in them. */
@Immutable
internal class Written(val text: AnnotatedString, private val places: IntArray) {
    fun placeOf(letter: Int): Int = places[letter.coerceIn(0, places.lastIndex)]
}

private enum class Mark(val style: SpanStyle) {
    BOLD(SpanStyle(fontWeight = FontWeight.Bold)),
    CODE(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.84.em)),
}

private class Marked(val mark: Mark, val from: Int, val to: Int)

private val opensALine = Regex("""^[ \t]*(?:#{1,6}|>)[ \t]+""")
private val opensAPoint = Regex("""^[ \t]*[-*•][ \t]+""")

/** As one says it: without the marks, and without the traces of a program. */
internal fun spoken(text: String): String = written(plain(text), isWhole = false).text.text.trim()

/** [isWhole]: this is all of it, and its last line keeps more than a letter or two. */
internal fun written(text: String, isWhole: Boolean = true): Written {
    val places = IntArray(text.length + 1)
    val marks = mutableListOf<Marked>()
    val plain = StringBuilder(text.length)
    val began = mutableMapOf<Mark, Int>()
    fun turn(mark: Mark) {
        val from = began.remove(mark)
        if (from == null) began[mark] = plain.length else if (plain.length > from) marks += Marked(mark, from, plain.length)
    }
    var i = 0
    fun skip(count: Int) = repeat(count) { places[i++] = plain.length }
    while (i < text.length) {
        val line = if (i == 0 || text[i - 1] == '\n') text.substring(i, text.indexOf('\n', i).let { if (it < 0) text.length else it }) else null
        val start = line?.let { opensALine.find(it) ?: opensAPoint.find(it) }?.value
        if (start != null) {
            val isPoint = start.trim() in setOf("-", "*", "•")
            skip(start.length)
            if (isPoint) plain.append("·  ")
        }
        if (i >= text.length) break
        when {
            text.startsWith("```", i) -> skip(3)
            text.startsWith("**", i) -> { skip(2); turn(Mark.BOLD) }
            text[i] == '`' -> { skip(1); turn(Mark.CODE) }
            else -> { places[i] = plain.length; plain.append(text[i++]) }
        }
    }
    places[text.length] = plain.length
    val set = if (isWhole) keepLastLine(plain.toString()) else plain.toString()
    val joined = placesAfter(plain, set)
    for (at in places.indices) places[at] = joined[places[at]]
    return Written(AnnotatedString(set, marks.map { AnnotatedString.Range(it.mark.style, joined[it.from], joined[it.to]) }), places)
}

/** Where each letter of [plain] stands in [set], which has invisible joints between some of them. */
private fun placesAfter(plain: CharSequence, set: String): IntArray {
    val places = IntArray(plain.length + 1)
    var at = 0
    for (i in plain.indices) {
        while (at < set.length && set[at] != plain[i]) at++
        places[i] = at++
    }
    places[plain.length] = set.length
    return places
}

/** A phrase of hers that came from a memory. */
@Immutable
internal data class Lit(val from: Int, val to: Int, val memory: Ref)

private const val Ends = "，。；：！？、\n,;!?"
private const val Edges = "$Ends. \t"

/** The host marks by letters; what lights up is whole clauses, all in one paragraph, and never half a word. */
internal fun tidyLit(text: String, start: Int, end: Int): IntRange? {
    var best: Pair<Int, Int>? = null
    var from = start.coerceAtLeast(0)
    while (from < end) {
        val stop = text.indexOf('\n', from)
        val to = minOf(end, if (stop < 0) text.length else stop)
        if (to > from && (best == null || to - from > best.second - best.first)) best = from to to
        if (stop < 0) break
        from = stop + 1
    }
    var (left, right) = best ?: return null
    fun clauseAt(at: Int): Pair<Int, Int> {
        var a = at
        var b = at
        while (a > 0 && text[a - 1] !in Ends) a--
        while (b < text.length && text[b] !in Ends) b++
        return a to b
    }
    val first = clauseAt(left)
    val last = clauseAt(right - 1)
    if (first == last) {
        if ((right - left) * 2 >= first.second - first.first) {
            left = first.first
            right = first.second
        }
    } else {
        if (left > first.first) left = if ((first.second - left) * 2 >= first.second - first.first) first.first else first.second
        if (right < last.second) right = if ((right - last.first) * 2 >= last.second - last.first) last.second else last.first
    }
    while (left < right && text[left] in Edges) left++
    while (right > left && text[right - 1] in Edges) right--
    return if (right - left > 1) left until right else null
}

/** The phrases of [shown] that came from a memory. [said] is what the host counts in: it may still hold what is not shown. */
internal fun Recalled.litIn(said: String, shown: String): List<Lit> = spans.mapNotNull { span ->
    if (memories.none { it.memory.ref == span.memory && !it.leftOut }) return@mapNotNull null
    val start = span.start.coerceAtMost(said.length)
    val end = span.end.coerceAtMost(said.length)
    if (end <= start) return@mapNotNull null
    val shift = if (said == shown) 0 else shown.indexOf(said.substring(start, end)).takeIf { it >= 0 }?.minus(start) ?: return@mapNotNull null
    tidyLit(shown, start + shift, end + shift)?.let { Lit(it.first, it.last + 1, span.memory) }
}.sortedBy { it.from }.fold(emptyList()) { all, lit -> if (all.isNotEmpty() && all.last().to > lit.from) all else all + lit }
