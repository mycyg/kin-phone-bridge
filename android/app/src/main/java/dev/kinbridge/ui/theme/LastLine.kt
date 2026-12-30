package dev.kinbridge.ui.theme

import java.text.BreakIterator
import java.util.Locale

private const val WordJoiner = '\u2060'

/**
 * [text] with its last few characters held together, so that a paragraph never ends in a line with a
 * single character on it. Only what a person reads is changed: tell a listener and copy the original.
 *
 * @param least how many characters the last line keeps at least, punctuation not counted.
 */
fun keepLastLine(text: String, least: Int = 4): String {
    if (text.length <= least + 1) return text
    return joined(text, HashSet<Int>().also { jointsOfLastLines(text, least, it) })
}

/**
 * [text] as a title or a sentence or two are set: a line ends between two words and never inside one, 折 here and 叠伞 on the next.
 * What is long keeps to [keepLastLine] alone, since the lines of a paragraph want to be full.
 */
fun keepWords(text: String): String {
    if (text.length < 4) return text
    if (text.length > Paragraph) return keepLastLine(text)
    val joints = HashSet<Int>()
    jointsOfLastLines(text, 4, joints)
    var start = 0
    for (piece in phrasesOf(wordsIn(text))) {
        for (at in start + 1 until start + piece.length) if (!text[at].isLowSurrogate() && (text[at - 1] == ' ' || breaksBefore(text, at))) joints += at
        start += piece.length
    }
    return joined(text, joints)
}


/** The same, but a line ends after a comma or not at all. Null where [text] has but one clause. */
fun keepClauses(text: String): String? {
    if (text.dropLast(1).none { it in ClauseEnds }) return null
    val joints = HashSet<Int>()
    for (at in 1 until text.length) if (text[at - 1] !in ClauseEnds && !text[at].isLowSurrogate() && breaksBefore(text, at)) joints += at
    return joined(text, joints)
}

/** Whether a line of [text] that ends before [at] ends with a clause. */
fun endsAClause(text: CharSequence, at: Int): Boolean = text.take(at).trimEnd { it == ' ' || it == WordJoiner }.lastOrNull()?.let { it in ClauseEnds } == true

private const val ClauseEnds = "，；。：！？"
private const val Paragraph = 160

private val cutter = ThreadLocal.withInitial { BreakIterator.getWordInstance(Locale.CHINESE) }

/** 第 14 条, 3 次, 2019 年: a number, and the space before what it counts. */
private val number = Regex("第 ?\\d[\\d.,]*(?: (?=\\p{IsHan}))?|(?<![\\w.,])\\d[\\d.,]* (?=\\p{IsHan})")

private fun wordsIn(text: String): List<String> {
    val words = ArrayList<String>()
    var from = 0
    for (one in number.findAll(text)) {
        cut(text.substring(from, one.range.first), words)
        words += one.value
        from = one.range.last + 1
    }
    cut(text.substring(from), words)
    return words
}

private fun cut(text: String, into: MutableList<String>) {
    val cuts = cutter.get() ?: return Unit.also { into += text }
    cuts.setText(text)
    var from = cuts.first()
    while (true) {
        val to = cuts.next()
        if (to == BreakIterator.DONE) return
        into += text.substring(from, to)
        from = to
    }
}

/** Single characters that belong to the word before them: 物业费, 做事时, 写的. All others belong to what follows: 慢节奏, 深绿. */
private const val After = "的了吗呢吧啊着过地得们时费派率度性化式型器机员家者边"
private const val Opens = "「『（《“‘("
/** Longer than this a piece could leave a hole at the end of the line before. */
private const val Longest = 5

private fun String?.isCounting(): Boolean = this != null && length > 1 && last() == ' ' && this[length - 2].isDigit()
private fun String?.isHan(): Boolean = !isNullOrEmpty() && all { Character.isIdeographic(it.code) }

/** The pieces no line may cut: a mark stays with the word before it, what opens a quotation with the word after it, a number with what it counts, and a single character never stands alone. */
internal fun phrasesOf(words: List<String>): List<String> {
    val pieces = ArrayList<String>()
    var waiting = ""
    fun toTheLast(more: String) = pieces.set(pieces.lastIndex, pieces.last() + more)
    fun add(piece: String) {
        if (pieces.isNotEmpty() && pieces.last().last() in Opens) toTheLast(piece) else pieces += piece
    }
    fun settle() {
        if (waiting.length == 1 && pieces.lastOrNull().isHan()) toTheLast(waiting) else if (waiting.isNotEmpty()) add(waiting)
        waiting = ""
    }
    for (word in words) {
        if (!word.isHan()) {
            settle()
            val isMark = word.none { it.isLetterOrDigit() || it.isWhitespace() } && word.first() !in Opens
            if (isMark && pieces.isNotEmpty()) toTheLast(word) else add(word)
        } else if (word in After && (waiting.isNotEmpty() || pieces.lastOrNull().isHan()) || waiting.isEmpty() && pieces.lastOrNull().isCounting()) {
            settle()
            toTheLast(word)
        } else if (word.length == 1) {
            waiting += word
        } else if (waiting.length == 1 && 1 + word.length <= Longest) {
            add(waiting + word)
            waiting = ""
        } else {
            settle()
            add(word)
        }
    }
    settle()
    return pieces
}

private fun joined(text: String, joints: Set<Int>): String = if (joints.isEmpty()) text else buildString(text.length + joints.size) {
    text.forEachIndexed { i, char ->
        if (i in joints) append(WordJoiner)
        append(char)
    }
}

private fun jointsOfLastLines(text: String, least: Int, joints: MutableSet<Int>) {
    var end = text.length
    while (end > 0) {
        val start = text.lastIndexOf('\n', end - 1) + 1
        jointsAtTheEnd(text, start, end, least, joints)
        end = start - 1
    }
}

/** Collects where [least] characters at the end of the paragraph [start] until [end] have to be joined. */
private fun jointsAtTheEnd(text: String, start: Int, end: Int, least: Int, joints: MutableSet<Int>) {
    // A short line does not break; a long one keeps enough of itself for the line before.
    if (text.codePointCount(start, end) < least * 2) return
    var at = end
    var kept = 0
    while (at > start && kept < least) {
        val code = text.codePointBefore(at)
        at -= Character.charCount(code)
        if (code == ' '.code) return
        if (Character.isLetterOrDigit(code)) kept++
        if (kept < least && at > start && breaksBefore(text, at)) joints += at
    }
}

/** Whether a line could end before [at]. Inside a Latin word, a number or a composed sign it could not. */
private fun breaksBefore(text: String, at: Int): Boolean {
    val here = text.codePointAt(at)
    val before = text.codePointBefore(at)
    if (before == ' '.code || isPartOfASign(here) || before == 0x200D) return false
    return Character.isIdeographic(here) || Character.isIdeographic(before) || !Character.isLetterOrDigit(here)
}

private fun isPartOfASign(code: Int): Boolean =
    code == 0x200D || code in 0xFE00..0xFE0F || code in 0x1F3FB..0x1F3FF || Character.getType(code) == Character.NON_SPACING_MARK.toInt()
