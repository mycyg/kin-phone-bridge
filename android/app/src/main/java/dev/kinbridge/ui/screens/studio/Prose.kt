package dev.kinbridge.ui.screens.studio

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.displayText
import dev.kinbridge.ui.glass.fadesAtItsEnds
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.keepLastLine

/** A stretch of what somebody wrote. */
@Immutable
internal sealed interface Stretch {
    @Immutable data class Words(val text: String) : Stretch
    @Immutable data class Title(val text: String) : Stretch
    @Immutable data class Point(val mark: String, val text: String) : Stretch
    @Immutable data class Code(val text: String) : Stretch
}

private val title = Regex("^#{1,6}\\s+(.+)$")
private val bullet = Regex("^\\s*[-*•]\\s+(.+)$")
private val number = Regex("^\\s*(\\d{1,2}[.、)])\\s*(.+)$")
private val rule = Regex("^\\s*(?:-{3,}|\\*{3,}|_{3,})\\s*$")

/** Takes apart what a helper wrote: paragraphs, points, headings and code. */
internal fun stretchesOf(text: String): List<Stretch> {
    val all = mutableListOf<Stretch>()
    val words = mutableListOf<String>()
    var code: MutableList<String>? = null
    fun close() {
        if (words.isNotEmpty()) all += Stretch.Words(words.joinToString("\n"))
        words.clear()
    }
    for (line in text.trim().lines()) {
        val open = code
        if (line.trimStart().startsWith("```")) {
            close()
            if (open == null) code = mutableListOf() else {
                all += Stretch.Code(open.joinToString("\n"))
                code = null
            }
        } else if (open != null) open += line
        else if (line.isBlank() || rule.matches(line)) close()
        else {
            val heading = title.find(line)?.groupValues?.get(1)
            val point = bullet.find(line)?.let { Stretch.Point("·", it.groupValues[1]) } ?: number.find(line)?.let { Stretch.Point(it.groupValues[1], it.groupValues[2]) }
            if (heading == null && point == null) words += line.trimEnd() else {
                close()
                all += if (heading != null) Stretch.Title(heading) else point!!
            }
        }
    }
    close()
    code?.takeIf { it.isNotEmpty() }?.let { all += Stretch.Code(it.joinToString("\n")) }
    return all
}

private val marks = Regex("`([^`\\n]+)`|\\*\\*([^*\\n]+)\\*\\*|\\[([^\\]\\n]+)]\\(([^)\\s]+)\\)")

/** The signs of a program for writing are taken as what they mean and never shown. */
internal fun set(text: String, code: SpanStyle, strong: SpanStyle): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (mark in marks.findAll(text)) {
        append(text.substring(at, mark.range.first))
        val (name, bold, link) = mark.destructured
        when {
            name.isNotEmpty() -> withStyle(code) { append(name) }
            bold.isNotEmpty() -> withStyle(strong) { append(bold) }
            else -> append(link)
        }
        at = mark.range.last + 1
    }
    append(text.substring(at))
}

/** The same, with [quotes] lit wherever they stand in it. */
internal fun AnnotatedString.lit(quotes: List<String>, light: SpanStyle): AnnotatedString {
    val places = quotes.flatMap { quote -> placesOf(quote.trim().trimEnd('。', '，'), text) }
    if (places.isEmpty()) return this
    return AnnotatedString.Builder(this).apply { places.forEach { addStyle(light, it.first, it.last + 1) } }.toAnnotatedString()
}

private fun placesOf(quote: String, text: String): List<IntRange> {
    if (quote.isEmpty()) return emptyList()
    val at = text.indexOf(quote.replace("`", ""))
    return if (at < 0) emptyList() else listOf(at until at + quote.replace("`", "").length)
}

private const val Joiner = '\u2060'

/** Never leaves a single character on the last line, and keeps every style where it was. */
internal fun AnnotatedString.keepingItsEnd(): AnnotatedString {
    val kept = keepLastLine(text)
    if (kept === text || kept.length == text.length) return this
    val moved = IntArray(text.length + 1)
    var to = 0
    for (i in text.indices) {
        while (kept[to] == Joiner && text[i] != Joiner) to++
        moved[i] = to++
    }
    moved[text.length] = kept.length
    return AnnotatedString(kept, spanStyles.map { AnnotatedString.Range(it.item, moved[it.start], moved[it.end]) })
}

/** What somebody said, set the way one writes: no signs of a program, code in a hollow of its own. */
@Composable
internal fun Prose(text: String, style: TextStyle, modifier: Modifier = Modifier, colour: Color = glassColors.ink, quotes: List<String> = emptyList()) {
    val said = displayText(text, emptyMap())
    val stretches = remember(said) { stretchesOf(said) }
    val colors = glassColors
    val code = remember(colors) { SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.9.em, background = colors.spec.copy(alpha = 0.10f)) }
    val strong = remember { SpanStyle(fontWeight = FontWeight.Medium) }
    val light = remember(colors) { SpanStyle(color = colors.ink, background = colors.lum.copy(alpha = 0.30f)) }
    val dim = if (quotes.isEmpty()) colour else colors.ink3
    Column(modifier, Arrangement.spacedBy(9.dp)) {
        stretches.forEach { one ->
            when (one) {
                is Stretch.Words -> SetText(one.text, style, dim, code, strong, quotes, light)
                is Stretch.Title -> SetText(one.text, type.title3.copy(fontSize = 18.sp, lineHeight = 25.sp), dim, code, strong, quotes, light, Modifier.semantics { heading() })
                is Stretch.Point -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(one.mark, Modifier.widthIn(min = 12.dp), colors.ink3, style = style)
                    SetText(one.text, style, dim, code, strong, quotes, light)
                }
                is Stretch.Code -> CodeWell(one.text)
            }
        }
    }
}

@Composable
private fun SetText(
    text: String, style: TextStyle, colour: Color, code: SpanStyle, strong: SpanStyle, quotes: List<String>, light: SpanStyle, modifier: Modifier = Modifier,
) {
    val plain = remember(text, code, strong) { set(text, code, strong) }
    val shown = remember(plain, quotes, light) { (if (quotes.isEmpty()) plain else plain.lit(quotes, light)).keepingItsEnd() }
    Text(shown, modifier.semantics { this.text = AnnotatedString(plain.text) }, colour, style = style)
}

/** What a machine reads: in its own letters, and as wide as it likes. Higher than [most] it scrolls. */
@Composable
internal fun CodeWell(text: String, modifier: Modifier = Modifier, wraps: Boolean = false, most: Dp = Dp.Infinity) {
    val colors = glassColors
    val aside = rememberScrollState()
    val down = rememberScrollState()
    Text(
        text,
        modifier.fillMaxWidth().glassWell(colors, 14.dp)
            .then(if (most == Dp.Infinity) Modifier else Modifier.heightIn(max = most).fadesAtItsEnds(down).verticalScroll(down))
            .then(if (wraps) Modifier else Modifier.horizontalScroll(aside)).padding(horizontal = 14.dp, vertical = 11.dp),
        colors.ink, style = type.small.copy(fontFamily = FontFamily.Monospace, lineHeight = 18.sp), softWrap = wraps,
    )
}
