package dev.kinbridge.ui

import dev.kinbridge.network.ConnectivitySnapshot
import dev.kinbridge.network.LinkState
import dev.kinbridge.network.RelayException
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.MoonPhaseSlug
import dev.kinbridge.ui.theme.labelZh
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.floor

private const val WORD = "A-Za-z0-9_"
private const val SPACE = " \\t\\n\\r\\f\\u000B\\u00A0\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF"

/**
 * A pattern in which \w, \d, \s and \b mean what they mean in a browser. On Android they take 汉字 for letters, so that
 * 请sudo would hold no word "sudo". Braces and brackets that Android refuses to read bare are escaped.
 */
internal fun pattern(source: String, vararg options: RegexOption): Regex {
    val out = StringBuilder()
    var inside = false
    var i = 0
    while (i < source.length) {
        val c = source[i]
        when {
            c == '\\' -> {
                val next = source[++i]
                out.append(when (next) {
                    'w' -> if (inside) WORD else "[$WORD]"
                    'd' -> if (inside) "0-9" else "[0-9]"
                    's' -> if (inside) SPACE else "[$SPACE]"
                    'S' -> "[^$SPACE]"
                    'b' -> "(?:(?<![$WORD])(?=[$WORD])|(?<=[$WORD])(?![$WORD]))"
                    'p' -> source.substring(i - 1, source.indexOf('}', i) + 1).also { i = source.indexOf('}', i) }
                    else -> "\\$next"
                })
            }
            inside && c in "[{}&" -> out.append('\\').append(c)
            c == '[' -> { inside = true; out.append(c) }
            c == ']' -> { inside = false; out.append(c) }
            c == '{' -> {
                val times = source.substring(i + 1).substringBefore('}', "")
                if (times.isNotEmpty() && times[0].isDigit() && times.all { it.isDigit() || it == ',' }) { out.append("{$times}"); i += times.length + 1 }
                else out.append("\\{")
            }
            c == '}' -> out.append("\\}")
            else -> out.append(c)
        }
        i++
    }
    return Regex(out.toString(), options.toSet())
}

/** replace() in which $1 and $2 stand for nothing when their group took no part. */
internal fun String.swap(what: Regex, with: String): String =
    if ('$' !in with) replace(what) { with } else replace(what) { found -> with.replace("$1", found.groupValues.getOrElse(1) { "" }).replace("$2", found.groupValues.getOrElse(2) { "" }) }
internal inline fun String.swapFirst(what: Regex, with: (MatchResult) -> String): String = what.find(this)?.let { replaceRange(it.range, with(it)) } ?: this

/** What to look for, and the signs of which one must be there for it: most texts are plain 汉字 and need no search at all. */
private class Trace(val what: Regex, val signs: String) {
    fun mayBeIn(text: String) = text.any { it in signs }
}
private fun trace(signs: String, source: String, vararg options: RegexOption) = Trace(pattern(source, *options), signs)
private fun String.swap(trace: Trace, with: String): String = if (trace.mayBeIn(this)) swap(trace.what, with) else this
private fun String.swap(trace: Trace, with: (MatchResult) -> String): String = if (trace.mayBeIn(this)) replace(trace.what, with) else this
private const val DIGITS = "0123456789"
private const val SMALL = "abcdefghijklmnopqrstuvwxyz"
private const val LETTERS = SMALL + "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
private const val BLANKS = " \t\n\r\u000B\u000C\u00A0\u2000\u2001\u2002\u2003\u2004\u2005\u2006\u2007\u2008\u2009\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF"

/** A length of time in its one unit: 25 and 分钟. */
data class Count(val n: Int, val unit: String)

/**
 * The one place where data turns into language. The web says the same in lg/words: the functions bear the same names, and the
 * same sentence comes out of the same data on both. What cannot be said comes back as null, and its line is left out.
 */
object Words {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR
    private const val HAN = "\u3400-\u9fff"
    private val here: ZoneId get() = ZoneId.systemDefault()
    private fun round(value: Double) = floor(value + .5).toLong()
    private fun two(n: Int) = n.toString().padStart(2, '0')
    private fun local(ms: Long, zone: ZoneId): LocalDateTime = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()
    private fun dateOf(ms: Long, zone: ZoneId): LocalDate = local(ms, zone).toLocalDate()
    private fun between(from: LocalDate, to: LocalDate) = ChronoUnit.DAYS.between(from, to).toInt()
    private fun isHan(c: Char) = c in '\u3400'..'\u9fff'
    internal fun hasHan(text: String) = text.any(::isHan)
    private fun isLatin(c: Char) = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '%'
    /** Codex 等你点头, 小助等你点头: puts pieces side by side, with the gap Chinese keeps from Latin letters and figures. */
    fun beside(vararg pieces: String?): String = pieces.fold("") { left, right ->
        if (left.isEmpty() || right.isNullOrEmpty()) left + right.orEmpty()
            else left + (if (isHan(left.last()) && isLatin(right.first()) || isLatin(left.last()) && isHan(right.first())) " " else "") + right
    }

    // Times

    /** 1月6日 */
    fun sayDate(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日"
    /** 周三 */
    fun sayWeekday(date: LocalDate): String = "周" + "一二三四五六日"[date.dayOfWeek.value - 1]
    /** 2026年12月 */
    fun sayMonth(date: LocalDate): String = "${date.year}年${date.monthValue}月"
    /** 12月30日 周三: the line above the clock. */
    fun sayDateLine(now: Long, zone: ZoneId = here): String = dateOf(now, zone).let { "${sayDate(it)} ${sayWeekday(it)}" }
    /** 2026年12月，今天: the small line beside the big date. Far from today it is only the month. */
    fun sayPage(date: LocalDate, today: LocalDate): String {
        val near = when (val days = between(today, date)) {
            -1, 0, 1 -> sayDay(date, today)
            in 2..30 -> "$days 天后"
            in -30..-2 -> "${-days} 天前"
            else -> null
        }
        return listOfNotNull(sayMonth(date), near).joinToString("，")
    }

    /** 今天, 明天, 昨天, 周五, 下周一, 1月6日, and 2027年8月1日 when the year would be a riddle. */
    fun sayDay(date: LocalDate, today: LocalDate): String {
        val days = between(today, date)
        fun week(day: LocalDate) = Math.floorDiv(day.toEpochDay() + 3, 7L)
        return when {
            days == 0 -> "今天"
            days == 1 -> "明天"
            days == -1 -> "昨天"
            days in 2..6 -> (if (week(date) > week(today)) "下" else "") + sayWeekday(date)
            else -> withYear(date, today)
        }
    }
    private fun withYear(date: LocalDate, today: LocalDate) =
        (if (date.year == today.year || abs(between(today, date)) < 183) "" else "${date.year}年") + sayDate(date)

    /** 16:00 */
    fun sayTime(ms: Long, zone: ZoneId = here): String = local(ms, zone).let { "${two(it.hour)}:${two(it.minute)}" }
    private val clockFace = pattern("""^(\d{1,2}):(\d{2})(?::\d{2})?$""")
    /** 07:05 from a bare "7:05". */
    internal fun sayTime(clock: String?): String? = clockFace.find(clock?.trim().orEmpty())?.destructured
        ?.let { (hour, minute) -> if (hour.toInt() > 24 || minute.toInt() > 59) null else "${two(hour.toInt() % 24)}:$minute" }

    /** 18:30 for the hour 18.5. */
    fun sayHour(hour: Float): String = Math.floorMod(round(hour * 60.0), 1440L).toInt().let { "${two(it / 60)}:${two(it % 60)}" }

    /** 今天 16:00, 周五 09:00. A whole day has no clock: 1月6日. */
    fun sayWhen(ms: Long, now: Long, wholeDay: Boolean = false, zone: ZoneId = here): String =
        sayDay(dateOf(ms, zone), dateOf(now, zone)) + if (wholeDay) "" else " ${sayTime(ms, zone)}"

    /** 1月1日到3日, 今天到周五, 今天 14:00 到 16:00. */
    fun sayRange(from: Long, until: Long, now: Long, wholeDay: Boolean = false, zone: ZoneId = here): String {
        if (until <= from) return sayWhen(from, now, wholeDay, zone)
        val a = dateOf(from, zone)
        val b = dateOf(until, zone)
        if (!wholeDay) return "${sayWhen(from, now, zone = zone)} 到" + if (a == b) " ${sayTime(until, zone)}" else sayWhen(until, now, zone = zone)
        val today = dateOf(now, zone)
        val first = sayDay(a, today)
        val last = sayDay(b, today)
        return "${first}到" + if (first.endsWith('日') && last.endsWith('日') && a.monthValue == b.monthValue) "${b.dayOfMonth}日" else last
    }

    private fun inOneUnit(ms: Long): Count {
        val minutes = round(ms / MINUTE.toDouble())
        if (minutes < 60) return Count(maxOf(1, minutes.toInt()), "分钟")
        val hours = round(ms / HOUR.toDouble())
        if (hours < 24) return Count(maxOf(1, hours.toInt()), "小时")
        val days = round(ms / DAY.toDouble())
        return when {
            days < 100 -> Count(days.toInt(), "天")
            days < 700 -> Count(round(days / 30.44).toInt(), "个月")
            else -> Count(round(days / 365.25).toInt(), "年")
        }
    }
    private fun inWords(count: Count) = "${count.n} ${count.unit}"

    /** 5 小时, 40 分钟, 3 天 */
    fun saySpan(ms: Long): String? = if (ms > 0) inWords(inOneUnit(ms)) else null
    /** The number and the unit for the dial: 25 and 分钟, 4 and 小时. */
    fun countdown(ms: Long): Count = if (ms > 0) inOneUnit(ms) else Count(0, "分钟")
    /** How far the hand has turned the day: 3 小时后, 2 小时前, 现在. */
    fun sayShift(ms: Long): String = if (abs(ms) < MINUTE) "现在" else inWords(inOneUnit(abs(ms))) + if (ms > 0) "后" else "前"

    /** Within the same day, or across one night, the clock counts; after that the days do. */
    private fun byTheClock(ms: Long, days: Int) = days == 0 || ms < 12 * HOUR
    private fun hoursAtMost(ms: Long) = inWords(inOneUnit(minOf(ms, 23 * HOUR)))

    /** 刚刚, 18 分钟前, 5 小时前, 昨天, 3 天前, 12月1日. */
    fun sayAgo(ms: Long, now: Long, wholeDay: Boolean = false, zone: ZoneId = here): String {
        val today = dateOf(now, zone)
        val days = between(today, dateOf(ms, zone))
        val gone = now - ms
        return when {
            if (wholeDay) days > 0 else gone < -2 * MINUTE -> sayIn(ms, now, wholeDay, zone)
            wholeDay && days == 0 -> "今天"
            !wholeDay && gone < 2 * MINUTE -> "刚刚"
            !wholeDay && byTheClock(gone, days) -> hoursAtMost(gone) + "前"
            days == -1 -> "昨天"
            days > -7 -> "${-days} 天前"
            else -> sayDay(dateOf(ms, zone), today)
        }
    }

    /** 马上, 25 分钟后, 4 小时后, 明天, 5 天后, 2月14日. */
    fun sayIn(ms: Long, now: Long, wholeDay: Boolean = false, zone: ZoneId = here): String {
        val today = dateOf(now, zone)
        val days = between(today, dateOf(ms, zone))
        val ahead = ms - now
        return when {
            if (wholeDay) days < 0 else ahead < -2 * MINUTE -> sayAgo(ms, now, wholeDay, zone)
            wholeDay && days == 0 -> "今天"
            !wholeDay && ahead < MINUTE -> "马上"
            !wholeDay && byTheClock(ahead, days) -> hoursAtMost(ahead) + "后"
            days == 1 -> "明天"
            days <= 30 -> "$days 天后"
            else -> sayDay(dateOf(ms, zone), today)
        }
    }

    // Names and amounts

    private val helpers = mapOf(
        "kin" to ("Kin" to "K"), "master" to ("Kin" to "K"), "kin-approver" to ("Kin" to "K"), "owner" to ("你" to "你"), "human" to ("你" to "你"),
        "all" to ("大家" to "众"), "claude" to ("Claude Code" to "C"), "codex" to ("Codex" to "X"), "agy" to ("Antigravity" to "A"), "gemini" to ("Gemini" to "G"),
        "openai" to ("OpenAI" to "O"), "opus" to ("Opus" to "O"), "astra" to ("Astra" to "S"), "neon" to ("Neon" to "N"), "lead" to ("领头的" to "领"),
    )
    private val plainId = pattern("^[a-z]{2,}(?:-[a-z]{2,})*$", RegexOption.IGNORE_CASE)

    /** Claude Code, Codex, Antigravity, Kin, 你. One without a name is 帮手. */
    fun helperName(id: String?): String {
        val key = id?.trim().orEmpty()
        return helpers[key]?.first ?: if (plainId.matches(key)) key.split('-').joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) } else "帮手"
    }
    /** C, X, A, G: the letter in the glass. */
    fun helperLetter(id: String?): String = helpers[id?.trim().orEmpty()]?.second ?: helperName(id).take(1).uppercase()

    /** Claude, Claude 和 Codex, Claude、Codex 和 Gemini. */
    fun inARow(names: List<String>): String {
        val all = names.filter(String::isNotEmpty).distinct()
        return if (all.size < 2) all.firstOrNull().orEmpty() else beside(all.dropLast(1).joinToString("、"), "和", all.last())
    }

    /** 一个人, 两样东西, 三件事, 12 件事. */
    fun howMany(n: Int, measured: String): String = if (n in 1..10) (if (n == 2) "两" else "零一二三四五六七八九十"[n].toString()) + measured else "$n $measured"

    // Files

    private val fileKinds = mapOf(
        FileKind.PATCH to "patch diff", FileKind.DOCUMENT to "md markdown txt rtf doc docx pages pdf epub", FileKind.SHEET to "csv tsv xls xlsx numbers",
        FileKind.DATA to "json jsonl yaml yml toml xml sqlite sqlite3 db parquet", FileKind.PICTURE to "png jpg jpeg webp gif svg heic avif bmp tiff",
        FileKind.PAGE to "html htm", FileKind.SLIDES to "ppt pptx key",
        FileKind.CODE to "py ts tsx js jsx mjs cjs css sh zsh rs go java kt swift cpp hpp rb php sql ipynb", FileKind.SOUND to "mp3 wav m4a aac ogg opus flac",
        FileKind.VIDEO to "mp4 mov webm mkv avi", FileKind.ARCHIVE to "zip tar gz tgz 7z rar", FileKind.LOG to "log",
    ).flatMap { (kind, endings) -> endings.split(' ').map { it to kind } }.toMap()
    /** A file's name in the middle of a sentence: Latin anywhere, Chinese only where nothing runs into it. */
    private val fileName = trace(".", "(?:(?<=^|[\\s「『《“\"'(（])[$HAN\\p{N}_-]+|[A-Za-z0-9_@+-][\\w@+.-]*)\\.(?:${fileKinds.keys.joinToString("|")})(?![\\p{L}\\p{N}_-])", RegexOption.IGNORE_CASE)

    fun fileKind(name: String?): FileKind = fileKinds[name.orEmpty().trim().substringAfterLast('.', "").lowercase()] ?: FileKind.OTHER
    /** 这个补丁, 这份文档: a file in the middle of a sentence. */
    fun thisFile(name: String?): String = fileKind(name).inASentence

    // The guard

    /** Values that must never be read out: every code the host has, but not the names people know. */
    internal val codes = ("abandoned aborted accepted action-appraisal-pending active aesthetics agree agy-cli all allow almanac already-revoked always anniversary anthropic " +
        "apikey app appraisal approval archived ask asked-to-wait asleep assistant attachment attempt-in-progress audit aurora auto autonomous available awake " +
        "away balanced blocked bottom boundary brokered calm cancel cancelled candidate center chat checkpoint chime chose-to-wait classic claude-cli clear " +
        "coarse codex-cli commander-full company complete completed completion configuration-error confirm-delivered confirm-not-delivered conflict connected " +
        "connecting connection-retrying contact correct craft create creation creations creative_preferences custom cycle daily danger-full-access dark darkroom dated_cue days " +
        "deepseek deferred delete deleted deny design diary direct disabled dismiss diverge documented doing done draft-decision draft-failed dream dreams drive dry-run " +
        "due_unconfirmed easing emotion-driven empty ended ending energy enough-today enrichment env error escalate established event exact_duplicate expired " +
        "explicit exploration_preferences explore expression_habits fact failed fallback fine frosted full-home gate gathered glacier glass google graphite " +
        "group habit habits heartbeat held high human-approve humor hybrid idle imagined in_progress inactive inferred interests internal_thought interrupted " +
        "just-talked jwt keychain kin kin-approve kin-ephemeral left letter letters lexical_fallback light limited living living-glass load local log " +
        "login-required looking low manual mark max medium memes memorable memories memory merge minimal model moments mood native nature near_duplicate " +
        "needs-review needs_review needs_revision no-actionable-desire none normal not-acquainted nothing-new notice now observed off offline ok ongoing online " +
        "open open-meteo openai deepseek-foreground-priority opened qweather outing own owner owner_edited pages parked partial pass passed paused pending " +
        "people period permission-denied persistent phone phone-bridge plan polish poll predicted preference preflight preparation presence proactive-off " +
        "promise provisioning qr query question queued quiet quiet-hours quota-exhausted quota-limited rate-limit reachable ready recall recent reconnecting " +
        "relationship_style relay reminder reply resolved resting retire retry review revoked rhythm rhythm_preferences right routine running dsh-route " +
        "safe-auto sage sakura saver sealed self self_description sent settings settling sharing_preferences skipped sky feishu solid source-han specialist " +
        "stalled starting steady stella step still stopped stranger strict studio style swarm system task tech wechat temperament terracotta moect_sqlite " +
        "wxr_sqlite tide timeout tool top traits turn ultra unconfirmed unique unknown unquiet update user value values via-kin vigilance " +
        "waited waiting waiting-for-reply waiting-input waiting-permission waiting-slot waiting-workspace waking wanted warn watch weekly wenkai window wish withdrawn withheld work workspace-watch workspace-write " +
        "worktree_merge_conflict wss xhigh yolo you").split(' ').toSet()

    /** Marks where something was put in, until the spaces around it are settled. */
    private const val SEAM = '\u0001'
    /** The same where something was taken out. */
    private const val HOLE = '\u0003'
    /** Stands for a file name, which stays whole while the rest is searched for codes. */
    private const val KEPT = '\u0002'

    private fun parsed(text: String): JsonElement? =
        if (text.firstOrNull().let { it != '{' && it != '[' }) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()
    private val sayingKeys = listOf("message", "error", "reason", "summary", "text", "title", "detail")
    /** The one sentence inside an answer that arrived as JSON, or nothing. */
    private fun unwrap(text: String): String {
        val data = parsed(text) ?: return text
        return (data as? JsonObject)?.let { row -> sayingKeys.firstNotNullOfOrNull { row[it].scalar() } }?.let(::unwrap).orEmpty()
    }

    private val dataStart = trace("{[", """\{\s*["'}\w]|\[\s*["{[]""")
    /** Takes out every {…} and […] that holds data, however deep, and what is left of one that was cut off. */
    private fun withoutData(text: String): String {
        val start = dataStart.takeIf { it.mayBeIn(text) }?.what?.find(text)?.range?.first ?: return text
        var depth = 0
        for (i in start until text.length) {
            if (text[i] in "{[") depth++
            else if (text[i] in "}]" && --depth == 0) return text.take(start) + HOLE + withoutData(text.substring(i + 1))
        }
        return text.take(start) + HOLE
    }

    private val properNames = mapOf("kin" to "Kin", "claude" to "Claude", "codex" to "Codex", "agy" to "Antigravity", "antigravity" to "Antigravity", "gemini" to "Gemini",
        "openai" to "OpenAI", "anthropic" to "Anthropic", "google" to "Google", "wechat" to "微信", "feishu" to "飞书", "qweather" to "和风天气")

    private val identifiers = listOf(
        trace("@", """@kin-ref:[\w-]*"""),
        trace("sS", """\bsha\d{1,3}[:/-][\w+/=-]+""", RegexOption.IGNORE_CASE),
        trace("-", """\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\b""", RegexOption.IGNORE_CASE),
        trace("0", """\b0x[0-9a-f]+\b""", RegexOption.IGNORE_CASE),
        trace("abcdef", """\b(?=[a-f]*\d)(?=\d*[a-f])[0-9a-f]{7,}\b"""),
        trace(":#", """\b(?:person|group|agent|session|sess|work|run|call|task|plan|wish|event|memory|message|source|batch|cycle|reminder|letter|outing)[:#][\w:.@-]+"""),
        trace("=", """\b[A-Za-z][\w-]*=(?:"[^"]*"|'[^']*'|[^\s，。；、)）]*)"""),
        trace("_", """@?[A-Za-z0-9]*_[A-Za-z0-9_-]*(?:\.\w+)*"""),
        trace(LETTERS, """\b(?=[a-z]*\d)(?=\d*[a-z])[a-z0-9]{16,}\b""", RegexOption.IGNORE_CASE),
        trace("1", """\b1[5-9]\d{8}(?:\d{3})?\b"""),
        trace(LETTERS, """\b(?:undefined|null|NaN)\b|\[object \w+\]"""),
    )
    private val link = trace(":", """\b(?:https?|wss?)://(?:www\.)?([\w.-]+)[^\s，。；、）)」』"']*""", RegexOption.IGNORE_CASE)
    private val absolutePath = "(?<![\\w$HAN/.:])(?:~|\\.{1,2})?(?:/[\\w.@+$HAN-]+)+/?"
    /** An absolute path in any alphabet, or a relative one that is plainly a path. Its last name stays if it is a file's. */
    private val path = trace("/\\", listOf(absolutePath, """\bfile://[^\s，。；、）)」』"']*""", """\b[A-Za-z]:\\[^\s，。；、）)」』"']+""",
        """\b[\w.-]+(?:/[\w.-]+){2,}""", """\b[\w.-]+/(?=[\w.-]+\.[A-Za-z]{2,5}\b)""").joinToString("|"))
    private fun lastName(path: String) = fileName.what.find(path.split('\\', '/').last())?.value.orEmpty()

    private val dateTime = trace("-/", """(\d{4})[-/](\d{1,2})[-/](\d{1,2})((?:[T ]\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:?\d{2})?)?)""")
    private val shortOffset = trace("+-", """([+-]\d{2})(\d{2})$""")
    private val clockWithSeconds = trace(":", """\b(\d{1,2}:\d{2}):\d{2}(?:\.\d+)?\b""")
    /** Without [now] a day is said by its date, which is still right when the text is read tomorrow. */
    private fun sayMoment(match: MatchResult, now: Long?, zone: ZoneId): String {
        val (year, month, day, clock) = match.destructured
        val date = runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull() ?: return ""
        val today = dateOf(now ?: System.currentTimeMillis(), zone)
        fun name(of: LocalDate) = if (now != null) sayDay(of, today) else withYear(of, today)
        if (clock.isEmpty()) return name(date)
        val text = "${date}T${clock.drop(1)}".swap(shortOffset, "$1:$2")
        val time = runCatching { OffsetDateTime.parse(text).atZoneSameInstant(zone).toLocalDateTime() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(text) }.getOrNull() ?: return ""
        return "${name(time.toLocalDate())} ${two(time.hour)}:${two(time.minute)}"
    }

    private const val A_MOMENT = "一小会儿"
    private fun numberIn(text: String) = text.replace(",", "").toDouble()
    private val partOfAnHour = trace(".", """(?<![\d.])0\.\d+\s*小时""")
    private val partOfATime = trace(".", """(?<![\d.])\d+\.\d+(?=\s*(?:小时|分钟|天))""")
    private val partOfAShare = trace(".", """(?<![\d.])\d+\.\d+(?=\s*[%％])""")
    /** 7.4 小时 is 7 小时 and 99.7% is 100%; below three an extra half still counts. */
    private fun wholeNumbers(text: String): String = text
        .swap(partOfAnHour) { saySpan((it.value.takeWhile { c -> !isHan(c) }.trim().toDouble() * HOUR).toLong()).orEmpty() }
        .swap(partOfATime) { match ->
            val n = match.value.toDouble()
            val halves = round(n * 2)
            if (n < 3 && halves % 2 == 1L) "${halves / 2}.5" else "${if (n < 3) halves / 2 else round(n)}"
        }
        .swap(partOfAShare) { "${round(it.value.toDouble())}" }
    private fun aWhile(each: String, ms: Double): String {
        val brief = ms < MINUTE
        return (if (each.isNotEmpty()) "每隔" else if (brief) "" else "约 ") +
            if (brief) A_MOMENT else (if (each.isNotEmpty()) " " else "") + saySpan(ms.toLong()).orEmpty()
    }
    private val hoursAndMinutes = trace("小hH", """(\d+)\s*(?:小时|h(?:ours?|rs?)?)\s*(\d+)\s*(?:分钟?|m(?:in(?:utes?)?)?\b)(?:\s*\d+\s*(?:秒钟?|s\b))?""", RegexOption.IGNORE_CASE)
    private val minutesAndSeconds = trace("分mM", """(\d+)\s*(?:分钟?|m(?:in)?)\s*\d+\s*(?:秒钟?|s\b)""", RegexOption.IGNORE_CASE)
    private val shortUnits = trace("hm", """(?<![\w.])(\d+)\s?(h|min)(?!\w)""")
    private val seconds = trace("秒m", """(每隔?)?\s*(?:大约|大概|约|不到|最多)?\s*(?<![\w.])(\d+(?:\.\d+)?)\s*(毫秒|ms\b|秒钟?)""")
    private val latinSeconds = trace("s", "(?<=(?:^|[$HAN，。：（(])\\s?)(\\d+(?:\\.\\d+)?)\\s?s(?:ec(?:ond)?s?)?(?!\\w)")
    private val onlyAMoment = trace("（(", "[（(]\\s*$A_MOMENT\\s*[）)]")
    /** 2h 18m is 2 小时, 1 分 12 秒 is 1 分钟, and 10 秒 is only a moment. */
    private fun oneUnitEach(text: String): String = text
        .swap(hoursAndMinutes) { saySpan(((numberIn(it.groupValues[1]) * 60 + numberIn(it.groupValues[2])) * MINUTE).toLong()).orEmpty() }
        .swap(minutesAndSeconds) { saySpan((maxOf(1.0, numberIn(it.groupValues[1])) * MINUTE).toLong()).orEmpty() }
        .swap(shortUnits) { saySpan((numberIn(it.groupValues[1]) * if (it.groupValues[2] == "h") HOUR else MINUTE).toLong()).orEmpty() }
        .swap(seconds) { aWhile(it.groupValues[1], numberIn(it.groupValues[2]) * if (it.groupValues[3].startsWith("秒")) 1000 else 1) }
        .swap(latinSeconds) { aWhile("", numberIn(it.groupValues[1]) * 1000) }
        .swap(onlyAMoment, "")

    private val fraction = trace("/", """(\d[\d,]*)(\s*/\s*)(\d[\d,]*)\s*([张个件条封页份段篇次位名首部行步项轮卷只块天]?)([^\d\s，。；、,;（(）)]*)""")
    /** "1,210 / 3,310 张照片" is a fraction only a program would write. */
    private fun outOf(text: String): String = text.swap(fraction) {
        val (done, slash, all, unit, rest) = it.destructured
        val each = if (unit.isEmpty()) "" else " $unit"
        if (unit.isEmpty() && slash == "/") it.value else "$done$each$rest，共 $all$each"
    }

    /** What the host's own sentences call things, in our words. Only expressions that cannot mean anything else. */
    private val ours = listOf(
        trace("席", "为专家分配席位") to "分配协作帮手", trace("准", "准备上下文") to "准备任务上下文",
        trace("盲", """(?:独立|并行)?盲[审评](?:已?完成|结束)\s*(\d+|[二两三四五六七八九十])\s*席位?""") to "$1 位帮手已完成作答",
        trace("霜", "等待?你?(?:来)?拂[去开]霜雾(?:揭晓|揭开)?(?:结论|结果|答案)?") to "等待揭晓结果",
        trace("席", "([二两三四五六七八九十])席位?(?:专家)?的?(?=意见|看法|说法|方案|回答)") to "$1位帮手的",
        trace("席", "([二两三四五六七八九十])席位?(?:专家)?(?![之地话])") to "$1位帮手", trace("席", """(\d+)\s*席位?(?:专家)?""") to "$1 位帮手",
        trace("席专", "(?:协作|专家)?席位(?:专家)?|(?<=[位名请叫给为向由让]|外部)专家") to "帮手",
        trace("盲", "(?:独立|并行)(?=盲[审评])") to "",
        trace("盲", "(?<=[$HAN])的?盲[审评](?=结论|结果|答案|意见)") to "的", trace("盲", "盲[审评](?=结论|结果|答案|意见)") to "",
        trace("盲", "盲[审评](?=诊断|分析|判断)") to "各自的", trace("盲", "盲[审评](?:已?完成|结束)") to "已完成独立作答",
        trace("盲", "(?<=[$HAN])的?盲[审评](?=$|[，。；、！？」』）)\\s])") to "的回答", trace("盲", "盲[审评]") to "独立作答",
        trace("形", """形成\s*(?=\d+\s*条(?:共识|分歧|独见))""") to "",
        trace("独", "独见") to "独立观点",
        trace("确", "(?<=任务|请求|审批|操作|件事|[项条个])(?:正在)?(?:等待|需要|等你|待)确认(?=$|[，。；、）])") to "等待审批",
        trace("等", "等待(?:重启|部署|执行|运行|发布|删除|写入|安装|合并|合入)确认|等待允许") to "等待审批",
        trace("集", "手作集") to "手作", trace("例", "例行(?=安排|内容|要|已|更新)") to "例行事项",
    )
    private fun inOurWords(text: String) = ours.fold(text) { said, (theirs, own) -> said.swap(theirs, own) }

    private const val labels = "状态|原因|结果|类型|模式|阶段|来源|错误|代码|编号|路径|目录"
    private val notInASentence = pattern("(?:^|[，。；：、·|（(:,;=]|$labels)\\s*$")
    private val endsAPart = pattern("""^\s*(?:$|[，。；：、·|）),;.])""")
    /**
     * A code standing by itself: "状态：running", "已写好 · ok", or one no person would write, like quiet-hours.
     * A plain word inside a sentence stays, for people do say "把 app 打开".
     */
    private fun isCode(word: MatchResult, whole: String): Boolean = if ('-' in word.value) word.value in codes || word.value.count { it == '-' } > 1
        else word.value in codes && notInASentence.containsMatchIn(whole.take(word.range.first)) && endsAPart.containsMatchIn(whole.substring(word.range.last + 1))

    private val opens = pattern("""[\s（(「『《“：，。；、]""")
    private val closes = pattern("[，。；：、！？,;:!?）)」』》”]")
    private val seams = trace("$SEAM$HOLE", "\\s*[$SEAM$HOLE][\\s$SEAM$HOLE]*")
    private val blank = trace(BLANKS, """\s+""")
    private val settled = listOf(
        trace("{}[]", "[{}[\\]]") to "",
        trace("（(「『“\"", """[（(][\s，、·:：；;,./|-]*[）)]|「\s*」|『\s*』|“\s*”|"\s*"""") to "",
        trace("—–-", """(?<![\d\s])\s+[—–-]+\s+(?!\d)""") to "，",
        trace("/／", """\s+[/／]\s+""") to "、",
        trace(LETTERS, "([$HAN])(?=[A-Za-z]{2})|([A-Za-z]{2})(?=[$HAN])") to "$1$2 ",
        trace(DIGITS, "((?![第年月日周号期])[$HAN])(?=\\d+(?![\\d年月日号点时]))|(?<!第\\d{0,9})(\\d)(?=(?![年月日号点时])[$HAN])") to "$1$2 ",
        blank to " ",
        trace(" ", " (?=[，。；：、！？）」』》])") to "",
        trace(" ", "([，。；：、（「『《]) ") to "$1",
        trace("，、；：:;,", "[，、；：:;,]+(?=[，。；！？）」])") to "",
        trace("，。；、", """([，。；、])\1+""") to "$1",
        trace("$BLANKS·，、:：；;,.。)）(（—–-", """^(?:[\s·，、:：；;,.。)）—–]|-(?!\d))+|[\s·，、:：；;,(（—–-]+$""") to "",
        trace("的（(", "^的|^[（(]([^（()）]*)[）)]$") to "$1",
    )
    /** Puts the sentence back together where things were taken out; [torn] hears between what. */
    private fun settle(text: String, torn: (String, String) -> Unit): String {
        val joined = text.swap(seams) { seam ->
            val before = text.getOrNull(seam.range.first - 1)?.toString().orEmpty()
            val after = text.getOrNull(seam.range.last + 1)?.toString().orEmpty()
            if (HOLE in seam.value) torn(before, after)
            when {
                before.isEmpty() || after.isEmpty() || opens.matches(before) || closes.matches(after) -> ""
                hasHan(before) && hasHan(after) -> ""
                else -> " "
            }
        }
        return settled.fold(joined) { said, (what, with) -> said.swap(what, with) }
    }

    private val aName = pattern("""^[A-Z0-9][\w.+'’&-]*(?: [A-Z0-9][\w.+'’&-]*){0,4}$""")
    private val notAName = pattern("""\b(?:errors?|exceptions?|fail(?:ed|ure)?|denied|invalid|unknown|unauthorized|forbidden|not found|time(?:d )?out|gateway|unavailable|aborted|refused|missing|required|https?|ok)\b|error$|^[\d.,\s]+$""", RegexOption.IGNORE_CASE)
    /** ENOENT, SIGKILL: a constant, not somebody's name. */
    private val aConstant = pattern("""^[A-Z]{5,}\d*$""")
    private val onlyALabel = pattern("^(?:当前)?(?:$labels|(?:所在)?文件夹)$")
    /** Nothing that is a label, a note or a reason is longer. */
    private const val longest = 4000

    private val errorName = trace(":", """^(?:[A-Z]\w*)?Error:\s*""")
    private val markdown = trace("#-*>.", """^#{1,6}\s+|^\s*(?:[-*>]|\d+\.)\s+(?=\S)""", RegexOption.MULTILINE)
    private val emphasis = trace("*`", """\*\*|`""")
    private val linesAfterStop = trace("\n", """([，。；：！？])\s*\n+\s*""")
    private val lines = trace("\n", """\s*\n+\s*""")
    private val latinWord = trace(SMALL, """(?<![\w.@/-])[a-z]+(?:-[a-z]+)*(?![\w@/-]|\.\w)""")
    private val times = trace("×✕x", """\s*[×✕]\s*\d+|\s+x\d+$""")
    private val loudEnd = trace("….！!", """(?:…|\.{2,}|[！!])+\s*$""")
    private val loud = trace("！!", "[！!]+")
    private val kept = trace("$KEPT", "$KEPT(\\d+)$KEPT")

    private val aFileNext = pattern("""^[\w.-]+\.\w""")

    /** What a file and a folder are called. A folder nobody calls anything is taken out, and [torn] hears between what. [isExact] keeps 60 秒 as they are. */
    private class Calls(val file: (String) -> String, val folder: (String) -> String = { "" }, val isExact: Boolean = false, val torn: (String, String) -> Unit = { _, _ -> })
    private fun clean(text: String?, now: Long?, zone: ZoneId, calls: Calls): String? {
        val files = mutableListOf<String>()
        var left = withoutData(unwrap(text?.trim() ?: return null)).take(longest).swap(errorName, "").swap(markdown, "").swap(emphasis, "")
            .swap(linesAfterStop, "$1").swap(lines, "，")
            .swap(link, "$SEAM$1$SEAM").let { all ->
                all.swap(path) { found ->
                    val name = lastName(found.value).ifEmpty { calls.folder(found.value) }
                    // The file comes right behind its folder.
                    if (found.value.endsWith('/') && aFileNext.containsMatchIn(all.substring(found.range.last + 1))) "$SEAM" else if (name.isEmpty()) "$HOLE" else "$SEAM$name$SEAM"
                }
            }
            .swap(fileName) {
                val name = calls.file(it.value)
                "$SEAM${if (hasHan(name)) name else "$KEPT${files.size}$KEPT".also { files += name }}$SEAM"
            }
            .swap(dateTime) { "$SEAM${sayMoment(it, now, zone)}$SEAM" }
            .swap(clockWithSeconds, "$1")
        left = identifiers.fold(if (calls.isExact) left else outOf(oneUnitEach(wholeNumbers(left)))) { said, identifier -> said.swap(identifier, "$HOLE") }
        val whole = left.replace(SEAM, ' ').replace(HOLE, ' ')
        left = inOurWords(left.swap(latinWord) { word -> properNames[word.value] ?: if (isCode(word, whole)) "$HOLE" else word.value }.swap(times, ""))
        if (left.split(" · ").size > 2) left = left.replace(" · ", "，")
        left = settle(left.swap(loudEnd, "").swap(loud, "，"), calls.torn).swap(kept) { files.getOrNull(it.groupValues[1].toInt()).orEmpty() }
        val says = when {
            hasHan(left) -> !onlyALabel.matches(left)
            else -> left in files || left.length <= 40 && aName.matches(left) && !notAName.containsMatchIn(left) && !aConstant.matches(left)
        }
        return left.takeIf { says && it.isNotEmpty() }
    }

    /**
     * What a text from outside still says to a person: no machine times, ids, hashes, paths, codes or JSON, no seconds, no
     * dots at the end; null when nothing for people is left. For the host's own labels, notes, reasons and progress.
     * What somebody wrote goes through [asWritten]; what she or a helper said, through [prose].
     */
    fun human(text: String?, now: Long? = null, zone: ZoneId = here): String? = clean(text, now, zone, Calls({ if ('_' in it) thisFile(it) else it }))
    /** human() for a sentence about work: a file is called by what it is, 正在验证这个补丁. */
    fun plainly(text: String?, now: Long? = null, zone: ZoneId = here): String? = clean(text, now, zone, Calls(::thisFile))

    /** plainly() for a sentence that has to stand by itself: null where a path, a code or some data was taken out of it. */
    internal fun whole(text: String?, isExact: Boolean = false, file: (String) -> String = ::thisFile): String? {
        var isWhole = true
        return clean(text, null, here, Calls(file, isExact = isExact) { _, _ -> isWhole = false }).takeIf { isWhole }
    }

    private val folderName = pattern("""^\p{L}[\p{L}\p{N}.-]{0,30}$""")
    /** human() for a line about what is being done: files and folders go by their names, only a patch is 这个补丁. True where a gap is left in the sentence: 检查 … 的输出. */
    internal fun underWay(text: String?): Pair<String?, Boolean> {
        var isTorn = false
        val calls = Calls({ if ('_' in it || fileKind(it) == FileKind.PATCH) thisFile(it) else it }, { path -> path.trimEnd('/', '\\').split('/', '\\').last().takeIf(folderName::matches).orEmpty() }) { before, after ->
            isTorn = isTorn || after.any { it in "的里中内上下外和与及、成为" } || before.any { it in "到在向往从给把将为用是叫于对和与跟及成、" }
        }
        return clean(text, null, here, calls) to isTorn
    }

    private val leftByAProgram = pattern(listOf(
        """[{[]\s*["{]""", """\[object """, """\b(?:undefined|null|NaN)\b""", """\d{4}-\d{2}-\d{2}""", """\d:\d{2}:\d{2}""", """\w_\w""", "@kin-ref:", """\b[0-9a-f]{8}-[0-9a-f]{4}-""",
        """\b(?:person|group|work|run|call|task|event|memory|message|cycle):\w""", "\\w://", """(?:^|\s)~?(?:/[\w.-]+){2,}""", """[\w.-]+/[\w.-]+/[\w.-]""", """\b[A-Za-z]:\\""",
        """^~?/[\w.-]+$""", "[a-z]>[a-z]", """^[^\p{L}\p{N}]*$""").joinToString("|"))
    /** What somebody wrote: the title of a task or a reminder, a note. It stays word for word, unless a program has left something in it. */
    fun asWritten(text: String?, now: Long? = null, zone: ZoneId = here): String? {
        val own = text?.swap(blank, " ")?.trim()?.ifEmpty { null } ?: return null
        val plain = own.all { isHan(it) || it in "，。、；：？！「」《》（） " } && hasHan(own)
        return if (plain || !leftByAProgram.containsMatchIn(own) && own !in codes) own else human(text, now, zone)
    }

    private val notAPersonsName = pattern("""[{}[\]"/\\=]|^@|\d{4}-\d{2}-\d{2}|^(?:null|undefined|NaN)$""")
    /** The name somebody or some place goes by, as it was typed: alex and 阿明 alike. */
    fun name(text: String?): String? = text?.trim()?.takeIf { it.length in 1..40 && !notAPersonsName.containsMatchIn(it) && !(it in codes && it.any { c -> c == '-' || c == '_' }) }
        ?.replace('_', ' ')

    private val code = pattern("```[\\s\\S]*?(?:```|$)|`[^`\\n]*`")
    private val reference = trace("@", """@kin-ref:[\w-]*""")
    private val bareCode = pattern("""^[\w.:@/-]*[_/@][\w.:@/-]*$|^(?:null|undefined|NaN)$""")
    private val pathInProse = trace("/", "(?:$absolutePath|(?<![\\w/.:])/(?:Users|home|private|var|tmp|etc|opt|usr|root|mnt|Volumes|Library|System)(?:/[\\w.@+$HAN-]+)+/?)")
    /**
     * What she, a helper or a person really wrote. It is kept as it was said; only a machine's time, an absolute path or a private
     * reference in it is put into words, and code is left alone. A field that holds data where language belongs says nothing.
     */
    fun prose(text: String?, zone: ZoneId = here): String? {
        val said = unwrap(text?.trim() ?: return null)
        if (said.isEmpty() || parsed(said) != null || bareCode.matches(said) || ('-' in said && said in codes) || said.startsWith("/")) return null
        return (if ('`' !in said) listOf(said to "") else code.split(said).zip(code.findAll(said).map { it.value }.toList() + "")).joinToString("") { (words, asWritten) ->
            words.swap(reference, "〔私密内容〕").swap(dateTime) { sayMoment(it, null, zone) }
                .swap(pathInProse) { it.value.trimEnd('/').substringAfterLast('/') } + asWritten
        }.trim().ifEmpty { null }
    }

    enum class Doing(val failed: String) { READ("读取失败，请重试"), SAVE("保存失败，请重试"), SEND("发送失败，请重试"), ACT("操作失败，请重试") }
    private const val notAllowed = "无权限执行此操作"
    private const val gone = "该内容已不存在"
    internal const val changed = "内容刚有更新，请刷新后重试"
    private const val noAnswer = "家里电脑无响应，请稍后重试"
    private val byStatus = mapOf(401 to notAllowed, 403 to notAllowed, 404 to gone, 410 to gone, 409 to changed, 413 to "内容过大，请换个小一点的文件",
        429 to "请求过于频繁，请稍后重试", 502 to noAnswer, 503 to noAnswer, 504 to noAnswer)
    /** What the host complains about, said the way one person tells another what to do. */
    private val complaints = listOf(
        "^没有这[个段条]|^找不到(?:周期|这张表情)|(?:例行|提醒)已被?删除" to gone,
        "^写一句例行|(?:例行|打算|提醒)内容不能为空" to "写一句要做什么",
        "周期事项名称" to "给它起个名字",
        """^周期天数需在 (\d+) 到 (\d+) 天之间""" to "多久一次，在 $1 到 $2 天之间选",
        "^只能跳过" to "它先停着，没有下一次可跳过",
        "^提前提醒时间" to "提前得太多了，选近一点的",
        "^这个提醒不是在日程页" to "这个提醒是在别处定的，得去那儿改",
        "^找不到提醒对象「(.+)」" to "还不认识「$1」，换个人",
        "没有开定时提醒" to "家里的电脑没开定时提醒",
        """重复(?:频率|规则|星期)|每周重复|规则里缺少|\bBY[A-Z]+""" to "这样的重复还认不出，换一种试试",
        "^(?:时间|日期)(?:写成|格式)" to "时间格式有误，请修改后重试",
        "写一句这张表情|^描述不能为空" to "写一句这张表情的意思",
        "只支持保存|^图片格式|有效的图片" to "这张图存不了，换 PNG、JPG、WebP 或 GIF",
        """不能超过 (\d+) MiB""" to "这张图太大了，$1 MB 以内就行",
        "像素之间|文件太大" to "这张图太大了，换小一点的",
        "专家当前不可用" to "这位帮手现在不在，换一个",
        "暂不支持直接复核" to "它看不了图片，换个帮手，或者去掉附件",
        "可复核的文字" to "这句里没有字，没法拿给别人看",
        "附件.*(?:不可用|不完整)" to "附件打不开，重新选一个",
        "审批已失效" to "这一步已经过去了",
        "无法确认消息|尚未送达" to "还不知道送到没有，过一会儿再看",
        "请求已达上限" to "今天查得够多了，明天再试",
        "^手机目前未开启" to "手机未连接，请稍后重试",
        "^证书指纹" to "证书指纹没填对，再核对一遍",
        "经纬度" to "经纬度没填对，再看一眼",
        "域名无效" to "服务地址没填对，再看一眼",
        "(?:更新|打开|变化).*请(?:刷新|重新选取|核对)" to changed,
    ).map { (complaint, says) -> pattern(complaint) to says }
    /** Nothing one could do anything about: it is between two programs. */
    private val betweenPrograms = pattern(listOf(
        "编号|参数|回执|请求号|引用|对齐|字段|写入|接收|粗化|路径|模型路线|缺少|不支持的|未确认|不正确|不一致|不可用|无效|未就绪|请求失败|失败$",
        "^请指定|^请检查(?:悄悄话|消息)|^无法(?:读取|保存)", "[A-Z]{3,}_", """\b(?:mode|gear|strength|channel|base64|dataURL|YYYY)""").joinToString("|"))
    private val notLetters = pattern("""[\s。！!]""")
    /** The host's own sentence, if it was written for people: one that had to be cut was not. */
    private fun ownWords(told: String): String? = human(told)?.takeIf { said ->
        hasHan(said) && said.length <= 40 && said.swap(notLetters, "") == inOurWords(told).swap(notLetters, "") && !betweenPrograms.containsMatchIn(told)
    }?.removeSuffix("。")
    /** A sentence for what the host said when it refused, or null where it only said it to a program. */
    internal fun complaintSays(body: String?): String? {
        val told = unwrap(body.orEmpty().trim()).removePrefix("Error:").trim()
        val (complaint, says) = complaints.find { it.first.containsMatchIn(told) } ?: return ownWords(told)
        return complaint.find(told)!!.groupValues.drop(1).foldIndexed(says) { i, said, caught -> said.replace("$${i + 1}", caught) }
    }

    /** One sentence for what went wrong: what happened and what to do about it. */
    fun sayError(error: Throwable, doing: Doing = Doing.ACT): String {
        val told = when (error) {
            is RelayException.HttpError -> error.body
            is RelayException.Conflict -> error.body
            is RelayException.Forbidden -> error.detail
            else -> null
        }
        return complaintSays(told) ?: when (error) {
            is RelayException.MacOffline -> if (doing == Doing.READ) asleep else noAnswer
            is RelayException.Conflict -> changed
            is RelayException.Forbidden -> notAllowed
            is RelayException.HttpError -> byStatus[error.code] ?: doing.failed
            is dev.kinbridge.network.ReplyRejected -> "这次回复中断了，点一下重试"
            is IOException -> "连接失败，请稍后重试"
            else -> doing.failed
        }
    }
    /** 连得上, 连得上，有点慢, 没连上，看看填得对不对: what trying a connection found. */
    internal fun testSays(ok: Boolean, ms: Long?, reason: String?): String =
        if (ok) if ((ms ?: 0) >= 10_000) "连接正常，延迟较高" else "连接正常" else "连接失败，" + (human(reason) ?: "请检查配置")

    private const val asleep = "家里电脑离线，先看缓存内容"
    /** Right after the app was installed. */
    const val wayUnknown = "尚未配置中继连接"
    /** Why there is nothing to be seen yet, for whoever has never seen anything here. */
    fun nothingYet(link: LinkState): String = when (link) {
        LinkState.PHONE_OFFLINE -> "当前无网络，联网后自动恢复"
        LinkState.MAC_OFFLINE -> "家里电脑离线，恢复后可继续使用"
        else -> "读取失败，请重试"
    }
    /** 没有网，先看上次的. Null while everything is connected. */
    fun connection(link: ConnectivitySnapshot): String? = when {
        !link.isValidatedInternet -> "当前无网络，先看缓存内容"
        link.lastCheckedMs == 0L -> "连接中"
        !link.macOnline -> asleep
        else -> null
    }
    /** What stands beside the title of the conversation, only when it matters: 在写, 没有网. */
    fun chatSays(writing: Boolean, link: ConnectivitySnapshot): String? =
        if (writing) "回复中" else if (!link.isValidatedInternet) "无网络" else if (link.lastCheckedMs == 0L) "连接中" else null

    // Her

    /** How a feeling is said after 比平时; the bar is where 也 goes in the second half. [feels]: 1 is good to hear, -1 is not. */
    private class Way(val says: String, val feels: Int)
    private class Feeling(val word: String, val up: Way, val down: Way, val near: String? = null)
    private val feelings = mapOf(
        "mood" to Feeling("心情", Way("心情|更好", 1), Way("心情|低落一点", -1)),
        "expressive_energy" to Feeling("表达", Way("|更想说话", 1), Way("话|少一些", -1), "talk"),
        "anticipation" to Feeling("期待", Way("|更期待", 1), Way("|少了点期待", -1)),
        "playfulness" to Feeling("玩心", Way("|更想闹一闹", 1), Way("|正经一些", 0)),
        "closeness" to Feeling("亲近", Way("|更想挨着你", 1), Way("|更想自己待着", -1), "you"),
        "security" to Feeling("安心", Way("心里|更踏实", 1), Way("心里|少了点底", -1)),
        "longing" to Feeling("想念", Way("|更想你", 0), Way("|少了点想念", 0), "you"),
        "care" to Feeling("牵挂", Way("|更惦记你", 0), Way("对你|放心一些", 1)),
        "worry" to Feeling("担忧", Way("|多了点担心", -1), Way("心里|轻松一些", 1)),
        "curiosity" to Feeling("好奇", Way("|更好奇", 1), Way("|少了点好奇", -1), "interest"),
        "creativity" to Feeling("创作", Way("|更想动手做点什么", 1), Way("|懒得动手", -1)),
        "sharing" to Feeling("分享", Way("|更想跟你说点什么", 1), Way("|更愿意把话留在心里", -1), "talk"),
        "focus" to Feeling("专注", Way("|更专心", 1), Way("|容易走神", -1)),
        "energy" to Feeling("精力", Way("|更有精神", 1), Way("|累一些", -1)),
        "boredom" to Feeling("无聊", Way("|更闲不住", 0), Way("|充实一些", 1)),
        "intimacy" to Feeling("依恋", Way("|更想靠近你", 1), Way("|更想自己静一静", -1), "you"),
        "calm" to Feeling("平稳", Way("|更平静", 1), Way("起伏|大一些", -1)),
        "interest" to Feeling("兴致", Way("|更有兴致", 1), Way("兴致|低一些", -1), "interest"),
    )
    private val feelingAliases = mapOf("心情" to "mood", "情绪" to "mood", "表达" to "expressive_energy", "表达活力" to "expressive_energy", "期待" to "anticipation",
        "玩心" to "playfulness", "亲近" to "closeness", "安心" to "security", "安全" to "security", "想念" to "longing", "思念" to "longing", "关心" to "care", "牵挂" to "care",
        "惦记" to "care", "担忧" to "worry", "担心" to "worry", "忧虑" to "worry", "焦虑" to "worry", "好奇" to "curiosity", "探索" to "curiosity", "创作" to "creativity",
        "创造" to "creativity", "分享" to "sharing", "专注" to "focus", "精力" to "energy", "活力" to "energy", "无聊" to "boredom", "亲密" to "intimacy", "依恋" to "intimacy", "平稳" to "calm",
        "平静" to "calm", "兴致" to "interest", "兴趣" to "interest")
    private fun withoutEnding(label: String) = if (label.length > 2 && label.last() in "值感欲度") label.dropLast(1) else label
    private fun feelingOf(keyOrLabel: String) = feelings[keyOrLabel] ?: feelingAliases[withoutEnding(keyOrLabel)]?.let(feelings::get)
    private val ownerAxes = mapOf("energy" to OwnerAxisName.ENERGY.word, "company" to OwnerAxisName.COMPANY.word, "load" to OwnerAxisName.LOAD.word)

    /** 心情, 亲近, 好奇, 期待 … for a key or a label. A label nobody knows only loses its ending: 勇气值 is 勇气. */
    fun dimWord(keyOrLabel: String?): String? {
        val name = keyOrLabel?.trim().orEmpty()
        return ownerAxes[name] ?: feelingOf(name)?.word ?: if (hasHan(name)) human(name)?.let(::withoutEnding) else null
    }
    /** The name for a line of her mood: what its key is called, else its label. */
    internal fun feelingWord(key: String, label: String?): String? = feelingOf(key)?.word ?: dimWord(label)

    private val feelingGroups = mapOf("mood" to "心情", "attachment" to "亲近", "vigilance" to "牵挂", "drive" to "动力")
    internal fun feelingGroup(id: String?, label: String? = null): String? = feelingGroups[id] ?: human(label)
    internal const val otherFeelings = "别的"

    /** 比平时更期待，也更想动手做点什么。 The one or two things most unlike her usual self, or 和平时差不多。 */
    fun moodLine(lines: List<MoodLine>): String? {
        val told = lines.filter { it.usual != null }
        if (told.isEmpty()) return null
        fun feeling(line: MoodLine) = feelingOf(line.key.raw) ?: feelingOf(line.name)
        fun way(line: MoodLine): Way {
            val more = line.value > line.usual!!
            return feeling(line)?.let { if (more) it.up else it.down } ?: Way("${line.name}|${if (more) "多" else "少"}一些", 0)
        }
        val moved = told.sortedByDescending { it.distance }.filter { it.distance >= 5 }
        val most = moved.firstOrNull() ?: return "和平时差不多。"
        val near = feeling(most)?.near
        val next = moved.drop(1).find { it.distance * 2 >= most.distance && (near == null || feeling(it)?.near != near) }
        val first = way(most)
        val begins = "比平时" + first.says.replace("|", "")
        val second = next?.let(::way) ?: return "$begins。"
        return if (first.feels * second.feels >= 0) "$begins，${second.says.replace("|", "也")}。"
            else "$begins，${if (first.feels > 0) "只是" else "不过"}${second.says.replace("|", "")}。"
    }

    private val Lane.did get() = when (this) {
        Lane.REVIEW -> "主动思考过"
        Lane.DAILY -> "回顾过今天"
        Lane.ENRICHMENT -> "整理过记忆"
        Lane.PREPARATION -> null // what was made ready, and for whom, nobody can tell
    }
    private val Lane.doing get() = when (this) {
        Lane.REVIEW -> "正在思考"
        Lane.DAILY -> "正在回顾今天"
        Lane.ENRICHMENT -> "正在整理记忆"
        Lane.PREPARATION -> "正在提前准备"
    }
    internal val phaseWords = mapOf("awake" to "清醒", "settling" to "渐入静谧", "resting" to "休息中", "waking" to "刚醒来")
    /** 心跳每分钟 66 下，慢慢静下来: her heart, and which part of the day it is for her. */
    fun heartSays(state: NowState): String? = listOfNotNull(state.pulse?.let { "心跳每分钟 $it 下" }, state.phase).joinToString("，").ifEmpty { null }

    internal val beatWords = mapOf("ok" to "已完成", "complete" to "已完成", "running" to "运行中", "idle" to "空闲", "paused" to "已暂停", "failed" to "执行失败",
        "deferred" to "稍后执行", "waiting" to "等待时机", "skipped" to "已跳过", "disabled" to "未启用", "deepseek-foreground-priority" to "等待对话结束")
    /** 18 分钟前想过一遍, 正在整理记忆, 等聊完再继续: one of the things that go on in her on their own. */
    fun beatSays(beat: Beat, now: Long, zone: ZoneId = here): String? =
        if (beat.running) beat.lane.doing else beat.waits ?: beat.lane.did?.let { did -> beat.done?.let { sayAgo(it, now, zone = zone) + did } ?: beat.rest }

    /** Two or three lines under her thought: 下次想起 and 25 分钟后, 上次主动找你 and 今天 11:02. */
    fun mindLines(state: NowState, now: Long, zone: ZoneId = here): List<Pair<String, String>> = listOfNotNull(
        // What is due already comes any moment.
        state.nextThought?.let { "下次思考" to if (it <= now) "马上" else sayIn(it, now, zone = zone) },
        state.reachedOut?.let { "上次主动联系" to sayWhen(it, now, zone = zone) },
        state.wentOut?.let { "上次自主探索" to sayWhen(it, now, zone = zone) },
        state.newWish?.let { "上次产生心愿" to sayWhen(it, now, zone = zone) },
    )

    /** 正在回你, 正在想, 歇着: what she is busy with this minute, null when with nothing. */
    fun nowSays(state: NowState, health: Health? = null): String? = when {
        health?.asleep != null -> "已暂停"
        health?.replying == true -> "正在回复"
        health?.delivering == true -> "正在发送消息"
        else -> (health?.busy ?: state.beats.find { it.running }?.lane)?.doing ?: if (state.resting) "休息中" else if (state.bored) "想找点事做" else null
    }

    // You

    /** Why a reading is what it is, in half a line; what you said yourself comes first. */
    fun whySays(axis: OwnerAxis): String? = if (axis.yourWord) "手动调整，6 小时内有效" else axis.reasons.take(2).joinToString("，").ifEmpty { null }
    /** 细线是你平时的样子，照过去 14 天算的。10 分钟前看的。 */
    fun ownerBasis(reading: OwnerReading, now: Long, zone: ZoneId = here): String? = listOfNotNull(
        reading.comparedDays?.takeIf { it > 0 }?.let { "细线是你平时的样子，照过去 $it 天算的。" }, reading.at?.let { "${sayAgo(it, now, zone = zone)}看的。" },
    ).joinToString("").ifEmpty { null }
    /** The sentence under your three waves. */
    fun ownerLine(reading: OwnerReading): String? =
        if (reading.resting) "今日已暂停状态推测。" else if (reading.learning) "正在熟悉你的节律，几天后生成基线。" else reading.sentence

    // The sky

    /** 17°, with a real minus below zero. */
    fun sayDegrees(celsius: Double?): String? = celsius?.let { round(it) }?.let { (if (it < 0) "−" else "") + "${abs(it)}°" }
    /** 小雨 17°, for now or for an hour of the day. */
    fun saySky(weather: String?, celsius: Double?): String? = listOfNotNull(weather, sayDegrees(celsius)).joinToString(" ").ifEmpty { null }
    /** 东京 · 晴 8° */
    fun sayPlace(sky: SkyNow): String? = listOfNotNull(sky.place, saySky(sky.weatherName, sky.temp)).joinToString(" · ").ifEmpty { null }
    /** The town, or the first name in the label; coordinates are not a name. */
    internal fun placeName(city: String?, district: String?, label: String?): String? =
        listOf(city, district, label?.split(pattern("[·,，/|]"))?.first()).firstNotNullOfOrNull { name -> name(name)?.takeIf { it.any(Char::isLetter) } }

    /** 白天 9 小时 46 分，比昨天多 1 分钟. The one place where two units are right. For another day than today, than is 前一天. */
    fun sayDaylight(sky: AstronomySnapshot, dayBefore: AstronomySnapshot? = null, than: String = "昨天"): String? {
        fun light(of: AstronomySnapshot?) = if (of?.sunriseMs == null || of.sunsetMs == null) null else (of.sunsetMs - of.sunriseMs) / MINUTE.toDouble()
        return if (sky.isPolarDay) "太阳整天都不落" else if (sky.isPolarNight) "太阳整天都不出来" else light(sky)?.let { sayDaylight(it, light(dayBefore), than) }
    }
    internal fun sayDaylight(light: Double, before: Double?, than: String = "昨天"): String {
        val minutes = round(light).toInt()
        val rest = minutes % 60
        val long = "白天 " + if (minutes < 60) "$rest 分钟" else "${minutes / 60} 小时" + if (rest == 0) "" else " $rest 分"
        val more = round(light - (before ?: return long))
        return "$long，" + if (more == 0L) "和${than}一样长" else "比$than${if (more > 0) "多" else "少"} ${abs(more)} 分钟"
    }

    /** 下弦月，23:12 升起 */
    fun sayMoon(sky: AstronomySnapshot, zone: ZoneId = here): String =
        sayMoon(sky.moonPhase.slug, sky.moonriseMs?.let { sayTime(it, zone) }, sky.moonsetMs?.let { sayTime(it, zone) }, sky.moonVisibleTonight)
    internal fun sayMoon(phase: MoonPhaseSlug, rises: String?, sets: String?, visible: Boolean = true): String = phase.labelZh + when {
        phase == MoonPhaseSlug.NEW || !visible -> "，今晚看不见"
        rises != null -> "，$rises 升起"
        sets != null -> "，$sets 落下"
        else -> ""
    }

    private val dangers = listOf("台风" to "台风要来了，尽量待在屋里", "冰雹" to "可能下冰雹，别停在外面", "雷" to "会打雷，别待在空旷的地方", "暴雨" to "雨会很大，少出门",
        "暴雪" to "雪会很大，路上当心", "寒潮|降温" to "要降温了，多穿一点", "结冰" to "路上会结冰，走慢一点", "低温|霜冻|冰冻|寒冷" to "夜里会很冷，注意保暖",
        "高温" to "会很热，多喝点水", "雾" to "雾很大，路上慢一点", "霾" to "空气不太好，少开窗", "沙尘" to "有沙尘，关好窗", "火险|火灾" to "天干，小心火",
        "洪" to "可能涨水，离河边远一点", "地质|滑坡|泥石流" to "山边不太安全，绕开走", "风" to "风会很大，出门当心").map { (sign, says) -> pattern(sign) to says }
    private val bulletin = pattern("""^.*?(?:发布|更新|变更为?|升级为?|继续发布).*?预警(?:信号)?(?:\s*[[［【(（][^\]］】)）]*[\]］】)）])?\s*[:：,，。]?\s*""")
    private val level = pattern("""(?:蓝|黄|橙|红)色(?:预警)?(?:信号)?|[ⅠⅡⅢⅣ]\s*级|\bI[IV]{0,2}\s*级|预警(?:信号)?""")
    private val noNews = pattern("^(?:受.*影响|目前|预计|请.*(?:防范|准备|关注).*|.*(?:注意|做好).*(?:防范|防御|准备).*)$")
    /** The sentence of a warning without its bureaucracy or its level; the dot carries the level. */
    internal fun warningSays(headline: String?, type: String?): String {
        val kind = human(type)?.swap(level, "")?.trim().orEmpty()
        val parts = human(headline.orEmpty().swap(bulletin, "")).orEmpty().swap(level, "").split(pattern("[，,。；;！!]"))
            .map { it.trim().removePrefix("预计") }.filter { it.length > 3 && !noNews.matches(it) }
        var text = parts.firstOrNull() ?: return dangers.find { it.first.containsMatchIn(kind) }?.second ?: if (kind.isEmpty()) "天气要变，多留意" else "可能有$kind，多留意"
        for (part in parts.drop(1)) if (text.length + part.length >= 26) break else text += "，$part"
        return text
    }
    /** 到今天 17:31 */
    fun warningUntil(warning: SkyWarning, now: Long, zone: ZoneId = here): String? = warning.until?.let { "到" + sayWhen(it, now, zone = zone) }

    /** 停在东京 18:30 的大雪天: what the settings hold still, for the corner. Null when nothing is held. */
    fun sayHeld(place: String? = null, hour: Float? = null, weather: String? = null): String? {
        val spot = place.orEmpty() + hour?.let { " ${sayHour(it)}" }.orEmpty()
        val day = weather?.let { "${it}天" }.orEmpty()
        return if (spot.isEmpty() && day.isEmpty()) null else "停在$spot" + (if (spot.isEmpty() || day.isEmpty()) "" else if (hour != null) " 的" else "的") + day
    }

    /** Where the next stronger wind begins, in km/h: 1 级风, 2 级风 and so on. */
    private val winds = intArrayOf(1, 6, 12, 20, 29, 39, 50, 62, 75, 89, 103, 118)
    /** 40% 会下，3 级风: what an hour has besides its sky. A chance nobody would take an umbrella for is not mentioned. */
    fun rainAndWind(hour: SkyHour): String? = listOfNotNull(
        hour.rain?.takeIf { it >= 20 }?.let { "$it% 会下" }, winds.count { (hour.wind ?: 0.0) >= it }.takeIf { it > 0 }?.let { "$it 级风" },
    ).joinToString("，").ifEmpty { null }

    /** 18 点前后可能下雨: the next change worth knowing within the coming hours, null when the sky stays as it is. */
    fun sayNextRain(hours: List<SkyHour>, now: Long, zone: ZoneId = here): String? {
        fun wet(hour: SkyHour) = hour.weatherName.orEmpty().any { it in "雨雪雹" } || (hour.rain ?: 0) >= 60
        if (hours.isEmpty() || wet(hours.first())) return null
        val next = hours.drop(1).take(15).find(::wet) ?: return null
        val day = sayDay(dateOf(next.at, zone), dateOf(now, zone)).takeUnless { it == "今天" }
        return listOfNotNull(day, "${local(next.at, zone).hour} 点前后可能下${if ('雪' in next.weatherName.orEmpty()) "雪" else "雨"}").joinToString(" ")
    }

    /** 多云 17°，专注投入: the weather at an hour of a day and how she felt then. Past [nowHour] nobody has felt anything yet. */
    fun hourSays(story: DayStory, hour: Float, nowHour: Float = 24f): String? {
        val sky = story.weather.minByOrNull { abs(it.hour - hour) }?.takeIf { abs(it.hour - hour) <= .75f }
        val felt = story.moods.minByOrNull { abs(it.hour - hour) }?.takeIf { hour <= nowHour && abs(it.hour - hour) <= 1.5f }
        return listOfNotNull(sky?.let { saySky(it.weatherName, it.temp) }, human(felt?.feeling)).joinToString("，").ifEmpty { null }
    }

    // What comes round again

    private val period = pattern("生理期|月经|例假|姨妈|经期")
    /** Whether it is a period by its name; the host may also say so itself. */
    fun isPeriod(name: String?): Boolean = name != null && period.containsMatchIn(name)
    private val roundAbout = pattern("(?:的?(?:更换)?周期|周期事项)$")
    /** 生理期, 定期复查. A period of any name is 生理期. */
    fun cycleName(title: String?, isPeriod: Boolean = isPeriod(title)): String = if (isPeriod) "生理期" else asWritten(title)?.swap(roundAbout, "")?.ifEmpty { null } ?: "到日子的事"

    /** What stands under the number in the ring: 大约 28 天一轮, 来的第 2 天 while it is here. That it is late is said by the sentence beside it. */
    fun cycleUnder(cycle: Cycle, today: LocalDate): String? =
        cycle.hereDay(today)?.let { "来的第 $it 天" } ?: if (cycle.length > 0) "大约 ${cycle.length} 天一轮" else null

    /** 大概到周五。 while it is here, as far as one knows how long it stays. */
    private fun staysSays(cycle: Cycle, today: LocalDate): String? {
        val until = cycle.staysUntil() ?: return null
        return if (until == today) "大概今天就结束了。" else "大概到${sayDay(until, today)}。"
    }

    /** The one sentence beside the ring: 大约 5 天后来，前后差两天。 Null while it is here and nobody knows for how long. */
    fun cycleSays(cycle: Cycle, today: LocalDate): String? {
        val comes = if (cycle.isPeriod) "来" else ""
        val spread = cycle.spread?.let { "，前后差${howMany(it, "天")}" }.orEmpty()
        if (cycle.resting) return "已暂停推算。"
        if (cycle.last == null) return "告诉我上次是哪天${if (cycle.isPeriod) "来的" else ""}，就能推算下一次。"
        if (cycle.hereDay(today) != null) return staysSays(cycle, today)
        val ahead = cycle.daysUntil(today) ?: return null
        val late = cycle.daysLate(today)
        return when {
            cycle.isForgotten(today) -> "有一阵没记了，上次是 ${sayDate(cycle.last!!)}。"
            late != null -> "比推算的晚了 $late 天。"
            ahead == 1 -> "大概明天$comes。"
            ahead <= 0 || cycle.from != null && today >= cycle.from -> "就这两天了。"
            ahead <= 7 -> "大约 $ahead 天后$comes$spread。"
            else -> "下次大概 ${sayDate(cycle.next!!)}$spread。"
        }
    }

    /** 今天来了, or 就是今天 for what does not come but falls due. */
    fun cycleAct(cycle: Cycle): String = if (cycle.isPeriod) "今天来了" else "就是今天"
    /** 前几天来的 for a day before today, 不是这天来的 once one has been written down. */
    fun cycleOther(cycle: Cycle, isHere: Boolean): String =
        if (cycle.isPeriod) if (isHere) "更正开始日期" else "前几天来的" else if (isHere) "更正日期" else "是前几天"
    /** 12月28日来的？ while the light is being turned to the right day. */
    fun cycleGuess(cycle: Cycle, day: LocalDate, today: LocalDate): String = sayDay(day, today) + if (cycle.isPeriod) "来的？" else "？"

    /** 生理期大概后天来, seen from a day: today, or the day of the page the line stands on. */
    fun cycleNews(note: CycleNote, from: LocalDate): String {
        val ahead = between(from, note.expected ?: return note.name)
        if (ahead < 0) return note.name + if (note.isPeriod) "来了吗" else "，该到了"
        val at = when (ahead) {
            0 -> "大概今天"
            1 -> "大概明天"
            2 -> "大概后天"
            in 3..7 -> "大约 $ahead 天后"
            else -> "大概 ${sayDate(note.expected)}"
        }
        return beside(note.name, at, if (note.isPeriod) "来" else null)
    }

    /** 11月24日 and 29 天: one round in the row of rounds. */
    fun cycleTurn(round: CycleRound): Pair<String, String> = sayDate(round.start) to "${round.days} 天"
    /** 最近几次都差不多，平均 28 天。 A gap where one was forgotten does not count. */
    fun cycleHabit(cycle: Cycle): String? {
        val days = cycle.rounds.take(6).map { it.days }.filter { cycle.usual <= 0 || it >= cycle.usual * .6 && it <= cycle.usual * 1.65 }
        if (days.isEmpty()) return null
        if (days.size == 1) return "上一轮是 ${days.single()} 天。"
        val spread = days.max() - days.min()
        return (if (spread <= 3) "最近几次都差不多" else if (spread <= 7) "最近几次有早有晚" else "最近几次早晚差得不少") + "，平均 ${round(days.average())} 天。"
    }
    /** 她自己定, or 提前两天，09:30. */
    fun cycleLead(cycle: Cycle): String = if (cycle.leadDays == null) "她自己定"
        else listOfNotNull(if (cycle.leadDays == 0) "当天" else "提前${howMany(cycle.leadDays, "天")}", cycle.remindAt).joinToString("，")

    /** What a widget, a notice or the studio may say of an entry: nothing about a period leaves the calendar. */
    const val somethingInTheAlmanac = "日历册里有件事"
    fun itemDiscreet(item: DayItem, today: LocalDate): String =
        if (item.cycle?.isPeriod == true || isPeriod(item.title)) somethingInTheAlmanac else item.titleOn(today)
    internal fun discreet(title: String): String = if (isPeriod(title) || forHer.containsMatchIn(title)) somethingInTheAlmanac else title
    /** A reminder the calendar wrote for a cycle carries instructions for her, not words for you. */
    internal val forHer = pattern("^周期(?:预告|待确认)：|kin_cycle")

    // Days

    internal const val someItem = "一件小事"
    /** 提前 15 分钟告诉你 */
    fun leadSays(minutes: Int?, whom: String = you): String? = minutes?.takeIf { it > 0 }?.let { beside("提前 ${saySpan(it * MINUTE)}告诉", whom) }

    private val dayNotes = mapOf("已暂停" to "已暂停", "已提前提醒" to "已提前提醒", "已跳过本次" to "已跳过本次", "提醒任务已失效" to "此提醒已失效", "在做了" to "进行中",
        "还在外面" to "探索中", "主动发的" to "主动发出", "转告的" to "转达消息", "还在做" to "", "做完了" to "", "重复" to "")
    internal val idleNotes = setOf("已跳过本次", "已暂停", "提醒任务已失效")
    private val noNote = pattern("""^(?:完成于|到\s|推算周期|已过推算日|每(?:天|周[一二三四五六日、]*|\s?\d+\s?(?:天|周|小时|分钟))$)""")
    private val nextStep = pattern("^下一步：(.+) · [^·]+$")
    private val justAState = pattern("^(?:还在做|做完了)：")
    /** What the small line of an entry means to you; what the calendar reckoned with is not for reading. */
    internal fun noteSays(note: String?, now: Long? = null, zone: ZoneId = here): String? {
        val said = note?.trim() ?: return null
        dayNotes[said]?.let { return it.ifEmpty { null } }
        return if (noNote.containsMatchIn(said)) null else human(said.swap(nextStep, "接下来，$1").swap(justAState, ""), now, zone)
    }
    /** The small line under an entry, only when it is of use: 提前 15 分钟告诉你, 到周日，每天只安排一件事. */
    fun itemSays(item: DayItem, now: Long, zone: ZoneId = here): String? {
        if (item.cycle != null) return item.note
        val lasts = if (item.start == null || item.end == null || dateOf(item.end, zone) <= dateOf(item.start, zone)) null
            else "到" + sayDay(dateOf(item.end, zone), dateOf(now, zone))
        val lead = if (item.done) null else leadSays(item.remindBefore, if (item.forHerself) she else item.forWhom ?: you)
        return listOfNotNull(lasts, item.note, lead).take(2).joinToString("，").ifEmpty { null }
    }

    private val ruleDays = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
    private fun weekdaysSay(on: List<Int>): String = when (val days = on.distinct().sorted()) {
        (0..6).toList() -> "每天"
        (0..4).toList() -> "工作日"
        listOf(5, 6) -> "周末"
        else -> "每周" + days.joinToString("、") { "一二三四五六日"[it].toString() }
    }
    private val plainRule = pattern("""^(daily|weekly|weekdays?|weekends?)?\s*([1-7](?:\s*,\s*[1-7])*)?\s*(\d{1,2}:\d{2})$""", RegexOption.IGNORE_CASE)
    private val daysOfMonth = Regex("\\d+(,\\d+)*")
    private fun dayOfMonth(days: String): String = if (days == "-1") "最后一天" else if (daysOfMonth.matches(days)) "${days.replace(",", "、")} 号" else ""
    /** 每天 08:30, 每周日 20:00, 工作日 09:00, 每月 1 号 09:00: when something fixed comes round. Null for a rule that cannot be read. */
    fun ruleSays(rule: String?): String? {
        val text = rule?.trim().orEmpty()
        if ("FREQ=" in text.uppercase()) {
            fun part(name: String) = pattern("(?:^|[;:\\s])$name=([^;\\s]+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.uppercase()
            val often = (part("INTERVAL") ?: "1").toIntOrNull()?.takeIf { it >= 1 && part("COUNT") != "1" } ?: return null
            val on = part("BYDAY").orEmpty().split(',').map(ruleDays::indexOf).filter { it >= 0 }
            val each = when (part("FREQ")) {
                "DAILY" -> if (often == 1) "每天" else beside("每", howMany(often, "天"))
                "MONTHLY" -> beside(if (often == 1) "每月" else beside("每", howMany(often, "个月")), dayOfMonth(part("BYMONTHDAY").orEmpty()))
                "YEARLY" -> if (often == 1) "每年" else return null
                "WEEKLY" -> if (often > 1) beside("每", howMany(often, "周")) else if (on.isEmpty()) "每周" else weekdaysSay(on)
                else -> return null
            }
            return listOfNotNull(each, part("BYHOUR")?.let { sayTime("$it:${(part("BYMINUTE") ?: "0").padStart(2, '0')}") }).joinToString(" ")
        }
        val (kind, on, clock) = plainRule.find(text)?.destructured ?: return null
        val each = if (on.isNotEmpty()) weekdaysSay(on.split(',').map { it.trim().toInt() - 1 })
            else if (kind.startsWith("weekday", true)) "工作日" else if (kind.startsWith("weekend", true)) "周末" else "每天"
        return "$each ${sayTime(clock) ?: return null}"
    }
    /** 每天 08:30, and after a comma what is out of the ordinary: 先停着, 下次跳过. */
    fun routineSays(routine: Routine): String? =
        listOfNotNull(routine.rhythm, if (!routine.on) "已暂停" else if (routine.frozen) "后台暂停中" else if (routine.skipped) "下次跳过" else null).joinToString("，").ifEmpty { null }

    /** 还有 7 天, 明天就能拆, 今天 09:00 能拆, 可以拆了, 12月27日拆开的. */
    fun letterSays(letter: Letter, now: Long, zone: ZoneId = here): String? {
        val today = dateOf(now, zone)
        val until = letter.sealedUntil ?: return letter.opened?.let { sayDay(dateOf(it, zone), today) + "已拆封" } ?: "已拆封"
        if (until == Long.MAX_VALUE) return null
        val left = between(today, dateOf(until, zone))
        return if (until <= now) "可以拆封了" else if (left == 0) "今天 ${sayTime(until, zone)} 可拆封" else if (left == 1) "明天可拆封" else "还有 $left 天"
    }

    internal const val someWish = "一个还没说出口的心愿"
    /** 想做出来, 正在做, 等时机. */
    fun wishSays(wish: Wish): String? = wish.kind?.takeIf { wish.state == WishState.WANTED }?.word ?: wish.state?.word
    /** 接下来，等你允许重启: the step a plan is waiting for. */
    fun planSays(plan: Plan, now: Long, zone: ZoneId = here): String? {
        if (plan.resting) return "已暂停"
        val step = plan.steps.find { !it.done } ?: return null
        return listOfNotNull("接下来，${step.text}", step.held ?: step.notBefore?.let { sayWhen(it, now, zone = zone) }).joinToString("，")
    }
    /** 她在外面逛，找「…」, 她在做手作，「…」: the one live line on the shelf. */
    fun outingSays(outing: OutingNow): String = when (outing.kind) {
        OutingKind.WANDER -> outing.title?.let { "正在探索「$it」" } ?: "正在自主探索"
        OutingKind.MAKE -> "正在创作手作" + outing.title?.let { "「$it」" }.orEmpty()
    }
    /** 下次探索 1 小时后: when she may go out again. */
    fun cadenceSays(habits: ExploreHabits, now: Long, zone: ZoneId = here): String? =
        habits.next?.takeIf { habits.cadence == Cadence.WAITING }?.let { "下次探索 ${sayIn(it, now, zone = zone)}" } ?: habits.cadence?.word

    // Pages and memories

    /** What a memory rests on: 梦里的, 她猜的, 亲口说的. */
    internal val basisWords = mapOf("direct" to "亲口所说", "explicit" to "亲口所说", "observed" to "观察所得", "inferred" to "推测得出", "internal_thought" to "自我思考",
        "imagined" to "梦境内容", "documented" to "已有记录", "log" to "已有记录", "studio" to "工作室记录", "design" to "讨论设计时提到", "manual" to "手动记录", "owner_edited" to "你编辑过")
    /** 会收起来三条，合起来两条: what the night would do with her memories, or without 会 what it did. */
    fun nightSays(plan: TidyUp): String = tidied(if (plan.ran) plan.letGo.size else plan.archiveTotal, plan.merged.size, plan.ran)
    private fun tidied(away: Int, joined: Int, ran: Boolean): String {
        val steps = listOfNotNull(counted("归档", away, "条"), counted("合并", joined, "条"))
        return if (steps.isNotEmpty()) (if (ran) "" else "预计") + steps.joinToString("，") else if (ran) "整理完成，暂无需要归档的记忆" else "暂无需要整理的记忆"
    }
    private fun counted(done: String, n: Int, measured: String): String? = if (n > 0) "$done $n $measured" else null
    /** 18 分钟前看过, 正在看, 没开: how it is with the old chats she may look into. */
    fun archiveSays(link: WeChatLink, now: Long, zone: ZoneId = here): String =
        if (!link.on) "未启用" else if (link.busy) "同步中" else if (!link.ready) "未就绪" else link.seenAt?.let { "${sayAgo(it, now, zone = zone)}同步" } ?: "尚未同步"
    /** 她 or 对方: who said it somewhere else. */
    fun speaker(turn: ElsewhereTurn): String = if (turn.byKin) she else someone

    // People

    const val you = "你"
    const val she = "她"
    const val herself = "她自己"
    const val someone = "对方"
    /** Somebody whose name nobody has told: in a sentence, and in the list of people. */
    const val thisPerson = "这个人"
    const val nameless = "还不知道名字"
    const val namelessGroup = "未命名群聊"
    internal const val someGroup = "群聊"
    fun personName(person: Person): String = if (person.isYou) you else person.name

    /** 可以主动联系，今日剩余 2 次。 or why she does not: 安静的时候，先不打扰。 */
    fun reachSays(reach: Reach, now: Long, zone: ZoneId = reach.clock ?: here): String {
        val reason = reach.why?.word
        return when {
            !reach.allowed -> "${ReachReason.OFF.word}。"
            reach.why == ReachReason.ASKED_TO_WAIT && reach.waitsUntil != null -> "已约定 ${sayWhen(reach.waitsUntil, now, zone = zone)} 之后再联系。"
            reach.isGroup && (reason == null || reach.why == ReachReason.PROACTIVE_OFF) -> "仅在被提及时回复。"
            reason != null -> "$reason。"
            reach.failed -> "上次联系失败，稍后重试。"
            reach.left == null -> "可以主动联系。"
            reach.left > 0 -> "可以主动联系，今日剩余 ${reach.left} 次。"
            else -> "${ReachReason.ENOUGH_TODAY.word}。"
        }
    }
    /** 23:00 到 08:00 */
    fun quietSays(rules: ContactRules): String? = if (rules.quietFrom == null || rules.quietTo == null || rules.quietFrom == rules.quietTo) null
        else "${sayHour(rules.quietFrom)} 至 ${sayHour(rules.quietTo)}"
    /** 送到了, 等着发，明天 08:00 以后, 不确定送到没有: what became of something she sent. */
    fun deliverySays(delivery: Delivery, now: Long, zone: ZoneId = here): String? {
        val word = delivery.state?.word ?: return null
        return when {
            delivery.state == DeliveryState.WAITING && delivery.notBefore != null -> "$word，${sayWhen(delivery.notBefore, now, zone = zone)} 之后"
            (delivery.state == DeliveryState.UNSURE || delivery.state == DeliveryState.REVIEW) && delivery.checkAt != null -> "$word，${sayIn(delivery.checkAt, now, zone = zone)}复查"
            else -> word
        }
    }
    /** 建议修改为「…」, 想拿掉这句: what she would like to change in what she knows of somebody. */
    fun suggestionSays(change: ImpressionChange): String? = if (change.retires) "建议移除此条" else change.text?.let { "建议修改为「$it」" }
    /** Maya 的理好了, 还有一些没理完，再理一次: after going through what she knows of somebody. */
    fun refreshSays(refresh: ImpressionRefreshUi, name: String? = null): String? = when {
        refresh.running -> "正在整理印象"
        refresh.failedReason != null -> beside(name ?: "这次", "整理失败，请重试")
        refresh.hasMore -> "还有未整理完的内容，请继续"
        refresh.done -> if (name == null) "已整理" else beside(name, "已更新")
        refresh.message != null -> "均已是最新"
        else -> null
    }?.let { line -> if (refresh.running || refresh.summary == null) line else "$line。${refresh.summary}" }

    // After something was done, some of them beside 撤销.

    internal const val noted = "已保存"
    internal const val deleted = "已删除"
    internal const val letGo = "已放下"
    internal const val wishHeld = "还有关联事项，完成后再放下"
    internal const val takenAway = "已移除"
    internal const val forgotten = "已遗忘"
    internal const val saved = "已保存"
    internal const val recipeKept = "已保存为技能"
    internal const val sealed = "已封存"
    internal const val corrected = "已修正"
    internal const val treasured = "已记住"
    internal const val hushed = "不再提及"
    internal const val unhushed = "恢复提及"
    internal const val broughtBack = "已恢复"
    internal const val stopping = "正在停止"
    internal const val stillAtIt = "正在处理，请稍后查看"

    // Why something was not even tried.

    internal const val timeOver = "请选择未来的时间"
    internal const val letterDays = "请选择明天起一年内的日期"
    internal const val notArrived = "消息尚未送达，请稍后查看"
    internal const val nodFirst = "此帮手需要逐项审批，请先批准本次操作"
    internal const val pickSomebody = "选一位帮手"
    internal const val pictureTooBig = "这张图太大了，换小一点的"
    internal const val notAPicture = "这张图打不开，换一张"

    private val traitTidy = mapOf("empty" to "无需整理", "waiting" to "稍后整理", "withheld" to "暂未调整")
    /** 理好了，合起来一条，淡掉两条: after going through her traits. */
    internal fun traitsTidied(answer: JsonObject): String? {
        if (answer.str("state") != "complete") return traitTidy[answer.str("state")]
        val steps = listOfNotNull(counted("合并", answer.int("merged") ?: 0, "条"), counted("淡化", (answer.int("fadedStale") ?: 0) + (answer.int("fadedMerged") ?: 0), "条"))
        return if (steps.isEmpty()) "已检查，暂无需要调整的内容" else "已整理，" + steps.joinToString("，")
    }
    /** 收起来三条，合起来两条: what the night did with her memories. */
    internal fun nightTidied(answer: JsonObject): String = tidied(answer.int("archived") ?: answer.rows("archiveProposed").size, answer.int("synthesized") ?: answer.rows("synthesisProposed").size, true)
    /** 新来 12 句，理出一件新的事: after looking into the chats once more. */
    internal fun chatsRead(answer: JsonObject): String {
        val report = answer.obj("report")
        fun n(key: String) = report.int(key) ?: 0
        return listOfNotNull(counted("新增", n("messagesAdded"), "条消息"), counted("新建", n("eventsCreated"), "个事件"),
            counted("更新", n("eventsUpdated"), "个事件"), counted("结束", n("eventsClosed"), "个事件"))
            .joinToString("，").ifEmpty { "已是最新，暂无新增内容" }
    }

    // The studio

    internal const val confidential = "私密任务"
    internal const val takenBack = "（内容已撤回）"
    /** The wish under a new task that everybody answers alone first. The app has written it, so it is taken off again where one reads one's own words. */
    internal const val apart = "先各答各的，写完再一起看。"
    private val wished = Regex("\\n\\n(?:$apart|一起商量，最后给我一个答案。)$")
    internal fun withoutWish(text: String): String = text.replace(wished, "")
    private val toEveryone = Regex("^大家[，,：:]\\s*")
    internal fun forEveryone(text: String): String = "大家：$text"
    internal fun isForEveryone(text: String?): Boolean = text != null && toEveryone.containsMatchIn(text)
    internal fun withoutAddress(text: String): String = text.replace(toEveryone, "")
    /** The name of a task, without what a program put into it. */
    internal fun taskName(label: String?, creation: Boolean = false): String =
        if (label == takenBack) "已撤回的任务" else asWritten(label) ?: if (creation) "手作任务" else "未命名任务"

    private val signed = pattern("""^(Kin|Claude(?: Code)?|Codex|AGY|Antigravity|Gemini|OpenAI|Opus|Astra|Neon)(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    /** Whom a sentence begins with, as an id. */
    internal fun signature(text: String?): String? =
        signed.find(text.orEmpty())?.groupValues?.get(1)?.lowercase()?.substringBefore(' ')?.let { if (it == "antigravity") "agy" else it }
    private val withOthers = pattern("""^\s*[的和与跟及、，/]""")
    private val afterAName = pattern("""^[\s：:]+""")
    /** What somebody says, without the name in front of it. Codex 和 Gemini 都写完了 is not signed. */
    internal fun unsigned(text: String?, name: String? = null): String {
        val said = text.orEmpty()
        val own = name?.takeIf { it.isNotEmpty() && said.startsWith(it) } ?: signed.find(said)?.value.orEmpty()
        val rest = said.drop(own.length)
        return if (own.isNotEmpty() && withOthers.containsMatchIn(rest)) said else rest.swap(afterAName, "")
    }

    /** It says itself how it goes on after a name: 正在找, 已经写好, 等你点头. Anything else needs a colon or 正在. */
    private val goesOn = pattern("^(?:正(?![确常式文则面好负数])|在(?![线场])|已(?!知)|刚|还(?![原款])|准备(?!工作)|等(?!级|比|待|号)|快(?![照递捷速])|都(?!市))")
    internal fun goesOn(says: String) = goesOn.containsMatchIn(says)
    /** Codex 正在读 notes.md, Codex：构建完成: what somebody says of the own work, behind the name. */
    internal fun told(name: String, says: String): String = if (says.startsWith(name)) says else if (goesOn(says)) beside(name, says) else "$name：$says"

    private val runWords = mapOf("preflight" to "准备中", "queued" to "排队中", "starting" to "启动中", "parked" to "等待回复", "ending" to "即将完成", "ended" to "已完成")
    private val runRoles = mapOf("work" to "进行中", "audit" to "审查中", "polish" to "润色中")
    /** Codex 正在用昨晚的记录重放这个补丁: a helper at work, in one line. */
    internal fun runSays(id: String?, state: String?, role: String?, progress: String?): String {
        val name = helperName(id)
        return runWords[state]?.let { beside(name, it) } ?: told(name, progressSays(unsigned(progress, name)) ?: runRoles[role] ?: "进行中")
    }
    /** Codex 等你点头, Gemini 在等 Codex 回话: a helper that waits. Null for a wait nobody has put into words. */
    internal fun waitSays(id: String?, kind: String?, forYou: Boolean, on: String?): String? = when (kind) {
        "permission" -> if (forYou) "等待审批" else "等待 Kin 审批"
        "peer" -> beside("等待", helperName(on), "回复")
        "needs" -> "等待 Kin 提供材料"
        else -> null
    }?.let { beside(helperName(id), it) }

    private fun people(n: Int) = howMany(n, "位帮手")
    /** 三个人都写完了: how a round of separate answers came out. */
    private fun wrote(batch: BlindBatch) = if (batch.written == 0) "本次均未完成" else "${people(batch.written)}${if (batch.written < batch.seats) "" else "全部"}已完成"
    private val waitsForYou = Regex("揭晓|揭开|霜雾")
    /** Where a task stands in its own words. Nobody waits any more for answers that have been [opened]. */
    internal fun progressOf(text: String?, opened: BlindBatch?): String? = if (opened != null && waitsForYou.containsMatchIn(text.orEmpty())) wrote(opened) else progressSays(text)
    /** One sentence for where a task stands: Codex 等你点头, 三个人都写完了，等待揭晓, Codex 正在…, 做完了. */
    fun taskSays(task: WorkTask): String {
        val waiting = maxOf(task.approvals.size, task.nods)
        val ended = task.state.word.takeUnless { task.running }
        val sealed = task.sealed
        val blind = task.blind
        return when {
            task.takenBack -> ended ?: "进行中"
            waiting > 0 -> inARow(task.approvals.mapNotNull { it.by?.name }).ifEmpty { null }?.let { beside(it, "等待审批") }
                ?: "有 $waiting 项操作等待审批"
            sealed != null -> wrote(sealed) + if (sealed.written == 0) "" else "，等待揭晓"
            task.questions.isNotEmpty() -> beside(task.questions.first().by.name, "有待你回复")
            ended != null -> if (task.objection == null) ended else "$ended，但${task.objection!!.word}"
            blind != null -> {
                val left = blind.seats - blind.written
                if (left <= 0) "${people(blind.seats)}均已完成" else if (task.busy.size == left) beside(inARow(task.busy.map { it.helper.name }), "作答中") else "还有${people(left)}作答中"
            }
            task.rethinking -> "Kin 正在调整方案"
            else -> task.busy.maxByOrNull { it.active ?: 0 }?.says ?: task.progress ?: "进行中"
        }
    }
    /** 检查过了, 还要改一改，退回过两次: how the check of the result went. */
    fun gateSays(task: WorkTask): String? = listOfNotNull(task.check?.word, task.sentBack.takeIf { it > 0 }?.let { beside("退回过", howMany(it, "次")) }).joinToString("，").ifEmpty { null }
    /** What came of it, in a clause short enough for a list: 已整理四天行程. */
    internal fun taskGist(text: String?): String? = plainly(text)?.split(pattern("[，。；！？]"))?.first()?.takeIf { it.length in 1..24 }
    /** 5 小时 while it runs; afterwards the clock or the day it ended: 14:20, 昨天, 12月28日. */
    fun taskTime(task: WorkTask, now: Long, zone: ZoneId = here): String? {
        if (task.running) return task.since?.let { if (now - it < MINUTE) "刚刚" else saySpan(now - it) }
        val ended = dateOf(task.ended ?: return null, zone)
        return if (ended == dateOf(now, zone)) sayTime(task.ended, zone) else sayDay(ended, dateOf(now, zone))
    }

    /** 已经 5 小时: the same where nothing beside it tells what the time is about. */
    fun taskLasts(task: WorkTask, now: Long, zone: ZoneId = here): String? {
        val time = taskTime(task, now, zone)
        return if (task.running && time != null && time != "刚刚") "已经 $time" else time
    }
    /** 37% */
    fun percent(measure: Float): String = "${round(measure * 100.0)}%"

    private val countedStep = pattern("""(?<![\d/／])(第\s*)?(\d[\d,]*)(\s*[/／]\s*)(\d[\d,]*)(?!\s*[/／])\s*([张个件条封页份段篇次位名首部行步项轮卷只块]?)""")
    private val countedPercent = pattern("""(?:完成|进度)[^\d%]{0,6}(\d{1,3}(?:\.\d+)?)\s*%""")
    /** How far "1,210 / 3,310" or "第 3/5 步" has come; the date 12/30 is no such thing. */
    internal fun fractionIn(text: String?): Float? {
        countedPercent.find(text.orEmpty())?.let { return it.groupValues[1].toFloat() / 100 }
        val match = countedStep.find(text.orEmpty()) ?: return null
        val (step, done, slash, all, unit) = match.destructured
        val total = all.replace(",", "").toDouble()
        if (total <= 1 || unit.isEmpty() && slash.length == 1 && ',' !in match.value) return null
        return ((done.replace(",", "").toDouble() - if (step.isEmpty()) 0 else 1) / total).toFloat()
    }

    /** Codex 想删掉 data 这个文件夹: what the card asks for. */
    internal fun wants(by: Helper?, does: String): String = beside(by?.name ?: "有个帮手", "想", does)
    /** The same where nothing more is known, or may be told, than who asks and with which tool. */
    internal fun askSays(by: Helper?, summary: String?, tool: String?): String = wants(by, Requests.says(Request(tool, summary)).does)

    private fun comingUp(at: Long?, now: Long, zone: ZoneId) = at?.takeIf { it > now }?.let { sayWhen(it, now, zone = zone) }
    /** 还剩 18%, and only below 30; 歇着，明天 02:00 回来 when it is used up. */
    fun leftWord(quota: Quota?, now: Long, zone: ZoneId = here): String? = when {
        quota == null -> null
        quota.usedUp -> comingUp(quota.back, now, zone)?.let { "配额已用尽，$it 恢复" } ?: "配额已用尽"
        quota.left != null && quota.left < .3f -> "剩余 ${percent(quota.left)}"
        else -> null
    }
    /** 这五个小时还剩 18%，今天 22:47 回满: every allowance of a helper, for whoever opens it to look. */
    fun leftLines(quota: Quota, now: Long, zone: ZoneId = here): List<String> =
        quota.windows.map { "${it.span}剩余 ${percent(it.left)}" + comingUp(it.back, now, zone)?.let { back -> "，$back 重置" }.orEmpty() } +
            if (quota.usedUp) listOf(listOfNotNull(quota.limit?.word, leftWord(quota, now, zone)).joinToString("，")) else emptyList()
    private val quotaSpans = mapOf("5h" to "近 5 小时", "weekly" to "本周")
    internal fun quotaSpan(window: String?, minutes: Long?): String = quotaSpans[window] ?: minutes?.takeIf { it > 0 }?.let { "近 ${saySpan(it * MINUTE)}" } ?: "当前窗口"
    /** What stands under a helper's name: 先问 Kin; 在这儿放手做，还剩 18%; 总指挥. */
    fun seatSays(seat: Seat, now: Long, zone: ZoneId = here): String? {
        if (seat.leads) return "总指挥"
        val left = leftWord(seat.quota, now, zone)
        return if (seat.quota?.usedUp == true || seat.tier == null) left else listOfNotNull(seat.tier.word, left).joinToString("，")
    }
    /** Codex 先问 Kin, Gemini 在这儿放手做，还剩 18%, Kin 总指挥: the same with the name. */
    fun helperSays(seat: Seat, now: Long, zone: ZoneId = here): String = beside(seat.helper.name, seatSays(seat, now, zone))

    /** 都这么说, 说法不一, 只有 Gemini 提到: what a knot of the threads means. */
    fun stanceSays(claim: Claim): String? =
        if (claim.stance == Stance.ALONE && claim.by.isNotEmpty()) beside("仅", inARow(claim.by.map { it.name }), "提及") else claim.stance?.word
    /** 你点头了, Kin 没放行, Kin 拿不准，留给你: an answered card, folded into the record. */
    fun verdictSays(decision: Decision): String =
        if (decision.byKin) "Kin ${decision.answer.word}" else if (decision.answer == DecisionAnswer.YES) "你已批准" else "你已拒绝"
    /** 应用这个补丁之前: a point in time a task can go back to. */
    internal fun pointSays(label: String?): String = if (label == "before restore") "上次恢复之前" else plainly(label) ?: "历史快照"
    /** 动了一个文件，多 8 行，少 1 行 */
    fun changeSays(change: Change): String = if (change.files == 0) "暂无变动" else listOfNotNull("改动 ${change.files} 个文件",
        change.added.takeIf { it > 0 }?.let { "新增 $it 行" }, change.removed.takeIf { it > 0 }?.let { "删除 $it 行" }).joinToString("，")
    /** 看过两次，还没到: how the goal of 一直做到…… is going. */
    fun goalSays(goal: Goal): String = when (goal.state) {
        GoalState.REACHED -> "已达成目标"
        GoalState.RESTING -> "已暂停跟踪"
        GoalState.WORKING -> if (goal.looked > 0) "已检查 ${goal.looked} 次，尚未达成" else "已开始跟踪"
    }
    /** 可以跑一条命令: something you allowed for the whole of a task. */
    internal fun allowSays(summary: String?, tool: String?): String = human(summary) ?: toolDoes(tool)?.let { "允许$it" } ?: "已放行规则"

    // What she and the helpers reach for

    private enum class Sort { THINK, LOOK, NOTE, TELL, HAND, GLANCE, OTHER }
    private class Tool(val sort: Sort, val did: (JsonObject) -> String)
    private val softStop = pattern("[。，；]$")
    private fun JsonObject.quoted(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { human(this[it].scalar()) }?.takeIf { it.length <= 24 }?.let { "「${it.swap(softStop, "")}」" }
    private val theMatter = pattern("的?事情?$")
    private val site = pattern("""^https?://(?:www\.)?([\w.-]+)""", RegexOption.IGNORE_CASE)
    private val aPerson = pattern("""^[\p{L} .-]{1,20}$""")

    private val hers = mapOf(
        "kin_recall" to Tool(Sort.THINK) { args ->
            val about = human(args["about"].scalar() ?: args["query"].scalar())?.swap(theMatter, "").orEmpty()
            if (about.length in 1..16) beside("想了想", about, "的事") else "想了想以前的事"
        },
        "web_search" to Tool(Sort.LOOK) { "查了查" + (it.quoted("query", "q") ?: "网上怎么说") },
        "web_fetch" to Tool(Sort.LOOK) { args -> site.find(args["url"].scalar().orEmpty())?.let { "看了看 ${it.groupValues[1]}" } ?: "看了一个网页" },
        "kin_remind" to Tool(Sort.NOTE) { "记了个提醒" + it.quoted("text", "title", "what").orEmpty() },
        "kin_daily_plan" to Tool(Sort.NOTE) { "记了件要做的事" + it.quoted("text", "title").orEmpty() },
        "kin_calendar_mark" to Tool(Sort.NOTE) { "在日历册上圈了几天" + it.quoted("text", "title").orEmpty() },
        "kin_routine" to Tool(Sort.NOTE) { "定了件固定的事" + it.quoted("what", "title").orEmpty() },
        "kin_cycle" to Tool(Sort.NOTE) { args -> if (isPeriod(human(args["title"].scalar()))) "记了生理期的日子" else args.quoted("title")?.let { "记了${it}的日子" } ?: "记了个日子" },
        "kin_quiet" to Tool(Sort.NOTE) { "记下了什么时候别打扰" },
        "kin_tell" to Tool(Sort.TELL) { args -> (args["to_name"].scalar() ?: args["to"].scalar())?.takeIf(aPerson::matches)?.let { beside("给", it, "捎了句话") } ?: "捎了句话" },
        "kin_send_file" to Tool(Sort.TELL) { "递过来一个文件" },
        "kin_delegate" to Tool(Sort.HAND) { "把${it.quoted("title", "task") ?: "这件事"}交给了帮手" },
        "kin_background" to Tool(Sort.HAND) { "把${it.quoted("title", "task", "goal") ?: "这件事"}放在后面慢慢做" },
        "subagent" to Tool(Sort.HAND) { "叫了个帮手" },
        "send_message" to Tool(Sort.HAND) { "给帮手捎了句话" },
        "kin_work_tell" to Tool(Sort.HAND) { "给帮手捎了句话" },
        "kin_work_stop" to Tool(Sort.HAND) { "停止了一个帮手" },
        "kin_work_answer" to Tool(Sort.HAND) { if (it.flag("allow")) "替你批准了" else "替你拒绝了" },
        "kin_calendar" to Tool(Sort.GLANCE) { "翻了翻日历册" },
        "kin_work" to Tool(Sort.GLANCE) { "看了看工作室" },
        "list_agents" to Tool(Sort.GLANCE) { "看了看帮手们在忙什么" },
    )
    private val fromThePhone = listOf("usage" to "看了看手机用了多久", "sleep" to "看了看睡得怎么样", "heart" to "看了看心率", "steps" to "看了看走了多少路",
        "location" to "看了看你在哪儿", "notify" to "给手机发了条通知", "battery" to "看了看手机还有多少电", "status" to "看了看手机在不在线", "network" to "看了看手机在不在线")
    private fun toolOf(name: String): Tool? = hers[name] ?: if (!name.startsWith("ext_") && !name.startsWith("phone_")) null
        else (fromThePhone.find { it.first in name.lowercase() }?.second ?: "看了看外面的情况").let { said -> Tool(Sort.GLANCE) { said } }

    fun toolStepGlyph(status: ToolStepStatus) = when (status) {
        ToolStepStatus.RUNNING -> "◌"
        ToolStepStatus.ERROR -> "✕"
        ToolStepStatus.DONE -> "✓"
    }

    private fun toolLine(text: String?): String? = text?.let { displayText(it, emptyMap()) }
        ?.takeUnless { it.any { c -> c in "{}[]/\\" } }
        ?.let { plainly(it) }?.takeIf(::hasHan)

    fun toolStepSummary(name: String, args: JsonObject, summary: String?, status: ToolStepStatus, count: Int?): String {
        toolLine(summary)?.let { return it }
        val action = if (status == ToolStepStatus.RUNNING) {
            val doing = when (name) {
                "kin_recall" -> "回想以前的事"
                "web_search" -> "搜索网页"
                "web_fetch" -> "查看网页"
                else -> toolDoes(name) ?: "处理"
            }
            "正在$doing"
        } else toolWord(name, args)
        val said = displayText(action, emptyMap()).lines().joinToString(" ")
        return if (count != null && count >= 0) "$said · ${count}项" else said
    }

    fun toolHeadline(steps: List<ToolStepUi>, serverSummary: String?): String? {
        val active = steps.lastOrNull { it.status == ToolStepStatus.RUNNING }
        val done = steps.count { it.status == ToolStepStatus.DONE }
        val failed = steps.size - done - steps.count { it.status == ToolStepStatus.RUNNING }
        if (active != null) return listOfNotNull(active.summary, "已完成 $done 步".takeIf { done > 0 },
            "$failed 步失败".takeIf { failed > 0 }).joinToString(" · ")
        toolLine(serverSummary)?.let { return it }
        return when {
            steps.isEmpty() -> null
            steps.size == 1 -> steps.first().summary
            failed > 0 -> "已完成 $done 步 · $failed 步失败"
            else -> "已完成 $done 步"
        }
    }

    /** 想了想温室的事, 查了查「弹簧阻尼」: one line of what she did. A tool nobody knows is 动手做了点事. */
    fun toolWord(tool: String?, args: JsonObject = emptyObject): String = toolOf(tool.orEmpty())?.did?.invoke(args) ?: "动手做了点事"

    private fun together(sort: Sort, n: Int) = when (sort) {
        Sort.THINK -> "想了想以前的事"
        Sort.LOOK -> beside("查了", howMany(n, "样东西"))
        Sort.NOTE -> beside("记下了", howMany(n, "件事"))
        Sort.TELL -> "捎了几句话"
        Sort.HAND -> "跟帮手说了几句"
        Sort.GLANCE -> "到处看了看"
        Sort.OTHER -> beside("做了", howMany(n, "件事"))
    }
    /** 她想了想温室的事, 她查了两样东西: everything she reached for before one answer, in one line. */
    fun toolsSay(calls: List<Pair<String, JsonObject>>): String? {
        // What nobody has a word for comes last.
        val groups = calls.groupBy({ toolOf(it.first)?.sort ?: Sort.OTHER }) { toolWord(it.first, it.second) }.toList().sortedBy { it.first == Sort.OTHER }
        val says = groups.map { (sort, did) -> if (did.distinct().size == 1) did.first() else together(sort, did.size) }
        return when (says.size) {
            0 -> null
            1 -> "她${says.single()}"
            2 -> "她${says[0]}，又${says[1]}"
            else -> "她${says[0]}，又" + beside("做了", howMany(groups.drop(1).sumOf { it.second.size }, "件事"))
        }
    }

    private val helpersDo = mapOf("work_host_find" to "找电脑里的材料", "work_host_read" to "看电脑里的材料", "work_stage_file" to "备材料", "work_stage_note" to "写任务的来龙去脉",
        "work_recall_memory" to "翻以前的记忆", "work_read_wechat_context" to "翻 微信里的话", "work_search_files" to "找文件", "work_exec_command" to "跑一条命令",
        "work_call_specialist" to "叫帮手", "work_room_relay" to "传话", "work_room_post" to "说进展", "work_room_status" to "看大家的进展", "work_run_gate" to "检查做得对不对",
        "work_each" to "请大家各答各的", "work_read_run" to "看大家的回答", "work_board" to "看做到哪儿了", "write" to "写文件", "write_file" to "写文件", "read_image" to "看图片", "view_image" to "看图片",
        "update_plan" to "整理任务步骤", "todo_write" to "整理任务步骤", "task" to "叫帮手", "agent" to "叫帮手")
    /** What a tool the host has a name of its own for does. */
    internal fun helpersDo(name: String): String? = helpersDo[name]
    /** 跑一条命令, 改文件: what a tool of the helpers does, read after 正在 or 可以; null for one nobody knows. */
    internal fun toolDoes(tool: String?): String? = Craft.inOneCase(tool.orEmpty()).let { helpersDo[it] ?: Craft.of(it)?.does }
    /** 正在整理照片, 构建完成，全部测试通过: what a helper says it is doing. 正在 stands only before a verb. Null when nothing of it is for people. */
    internal fun progressSays(text: String?): String? = Progress.says(text)

    // The house

    internal const val someTrouble = "有 1 项异常需要检查"
    /** 都好, 有几件事要看看, 歇着，明天 08:00 醒. */
    fun healthSays(health: Health, now: Long, zone: ZoneId = here): String = when {
        health.asleep != null -> health.asleep.until?.let { "已暂停，${sayWhen(it, now, zone = zone)} 恢复" } ?: "已暂停，等待手动恢复"
        health.troubles.isEmpty() -> "运行正常"
        else -> health.troubles.singleOrNull()?.title ?: "有多项异常需要检查"
    }
    /** 3 分钟前看过: when it was last looked after, whoever did it. */
    fun checkedSays(health: Health, now: Long, zone: ZoneId = here): String? = health.looked?.let { "${sayAgo(it, now, zone = zone)}检查过" }
    /** 都连着, 飞书 要重新扫码: how the chats are, in one line for the list of settings. */
    fun channelsSay(house: HouseState): String {
        val told = listOf("微信" to house.wechat, "飞书" to house.feishu).mapNotNull { (name, link) -> link?.takeUnless { it == AppLink.OFF }?.let { name to it.word } }
        if (told.isEmpty()) return "未连接"
        if (told.size == 2 && told[0].second == told[1].second) return "均${told[0].second}"
        // Where one of them is not well, that one is named.
        val unwell = told.filter { it.second != AppLink.CONNECTED.word }
        return (if (told.size == 2 && unwell.size == 1) unwell else told).joinToString("，") { (name, word) -> "$name $word" }
    }
    /** 很快, 不慢, 有点慢, 很慢: how long she takes to answer. Never in seconds. */
    fun paceWord(ms: Long): String? = if (ms < 0) null else if (ms < 3_000) "很快" else if (ms < 10_000) "较快" else if (ms < 30_000) "较慢" else "很慢"

    private val modelId = pattern("""^[a-z](?:[\w.:-]|/(?!/)){1,59}$""", RegexOption.IGNORE_CASE)
    private val modelEdition = pattern("""-(?:latest|preview|\d{8})$""")
    private val spelt = mapOf("gpt" to "GPT", "deepseek" to "DeepSeek", "glm" to "GLM", "local" to "本机")
    /** Claude Opus 4.6, GPT-5.4 Mini, Gemini 2.5 Pro: a model by the name on its box. */
    fun modelWord(id: String?): String? {
        val key = id?.trim()?.takeIf(modelId::matches) ?: return null
        return key.substringAfterLast('/').swap(modelEdition, "").split(pattern("""[-_\s]+""")).filter(String::isNotEmpty)
            .joinToString(" ") { part -> spelt[part.lowercase()] ?: part.replaceFirstChar { if (it in 'a'..'z') it.uppercaseChar() else it } }
            .swap(pattern("""(?<=\d) (?=\d+(?: |$))"""), ".").swap(pattern("""^GPT (?=\d)"""), "GPT-")
    }

    private val rooted = pattern("""^(?:~?/|[A-Za-z]:\\)""")
    private val aFolder = pattern("""^[\p{L}\p{N}][\p{L}\p{N} .+-]{0,39}$""")
    private val nobodyNamedIt = pattern("""^(?=.*\d)[0-9a-f-]{8,}$|^临时工作区$""", RegexOption.IGNORE_CASE)
    /** The last name of a path, which is what people call the folder: greenhouse-pi. Null for one nobody named. */
    fun folderWord(path: String?): String? = path?.takeIf(rooted::containsMatchIn)?.split('\\', '/')?.lastOrNull(String::isNotEmpty)?.replace('_', ' ')?.trim()
        ?.takeIf { aFolder.matches(it) && !nobodyNamedIt.matches(it) }
    /** 在「greenhouse-pi」里做, 在临时沙箱里做: where a task works. Null for a place nobody could read out. */
    fun folderSays(path: String?): String? = folderWord(path)?.let { "目录「$it」" } ?: if (path == "临时工作区") "临时沙箱" else null

    /** 微信, 飞书, 这里: where something was said. */
    fun app(id: String?): String? = when (id?.substringBefore(':')) {
        "wechat" -> "微信"
        "feishu" -> "飞书"
        "app" -> "这里"
        "group" -> "群聊"
        else -> null
    }
}

// One word for each value a screen may meet. A value the host invents tomorrow has no name here, and stays off the screen.

val DayKind.word get() = when (this) {
    DayKind.REMINDER -> "提醒"
    DayKind.ROUTINE -> "例行事项"
    DayKind.DAILY -> "待办事项"
    DayKind.CYCLE -> "周期事项"
    DayKind.HELD -> "稍后回复"
    DayKind.WAITING -> "待发送"
    DayKind.LETTER -> "时光信"
    DayKind.DARKROOM -> "封存日记"
    DayKind.REVIEW -> "再想想"
    DayKind.STEP -> "计划步骤"
    DayKind.PLAN -> "计划"
    DayKind.WORK -> "工作室任务"
    DayKind.WISH -> "心愿"
    DayKind.PROMISE -> "约定"
    DayKind.SENT -> "已发出"
    DayKind.DIARY -> "日记"
    DayKind.DREAM -> "梦境"
    DayKind.OUTING -> "探索"
    DayKind.CREATION -> "手作"
    DayKind.SPAN -> "多日日程"
    DayKind.ANNIVERSARY -> "纪念日"
}
val Author.word get() = when (this) { Author.YOU -> "你记的"; Author.KIN -> "她记的" }
val WishKind.word get() = when (this) { WishKind.REACH_OUT -> "想找你"; WishKind.FIND_OUT -> "想了解"; WishKind.MAKE -> "想创作" }
val WishState.word get() = when (this) { WishState.WANTED -> "想做"; WishState.WAITING -> "等待时机"; WishState.UNDER_WAY -> "进行中" }
val OwnerAxisName.word get() = when (this) { OwnerAxisName.ENERGY -> "精力"; OwnerAxisName.COMPANY -> "陪伴"; OwnerAxisName.LOAD -> "负荷" }
val OwnerBand.word get() = when (this) { OwnerBand.LOW -> "偏低"; OwnerBand.STEADY -> "平稳"; OwnerBand.HIGH -> "偏高" }
val PageKind.word get() = when (this) {
    PageKind.CREATION -> "手作"
    PageKind.OUTING -> "探索"
    PageKind.STICKER -> "表情包"
    PageKind.DIARY -> "日记"
    PageKind.LETTER -> "时光信"
    PageKind.DREAM -> "梦境"
    PageKind.NOTE -> "便签"
    PageKind.TRAIT -> "性格"
}
fun OutingEnd.word(kind: OutingKind): String = when (kind) {
    OutingKind.WANDER -> when (this) { OutingEnd.DONE -> "探索完成"; OutingEnd.PARTLY -> "部分完成"; OutingEnd.STOPPED -> "已中断"; OutingEnd.FAILED -> "未找到结果" }
    OutingKind.MAKE -> when (this) { OutingEnd.DONE -> "已完成"; OutingEnd.PARTLY -> "未完成"; OutingEnd.STOPPED -> "已中断"; OutingEnd.FAILED -> "制作失败" }
}
val OutingPace.word get() = when (this) { OutingPace.BY_MOOD -> "随心情"; OutingPace.SELDOM -> "偶尔探索"; OutingPace.SOMETIMES -> "适中频率"; OutingPace.OFTEN -> "高频探索" }
val Cadence.word get() = when (this) { Cadence.WAITING -> "冷却中"; Cadence.READY -> "随时可出发" }
val TraitState.word get() = when (this) { TraitState.SETTLED -> "已稳定"; TraitState.FORMING -> "观察中"; TraitState.UNSURE -> "待你确认" }
val WeChatState.word get() = when (this) { WeChatState.ONGOING -> "进行中"; WeChatState.WAITING -> "待跟进"; WeChatState.SETTLED -> "已结束"; WeChatState.AWAY -> "已归档" }
val TidyReason.word get() = when (this) { TidyReason.EXPIRED -> "已过期"; TidyReason.SAME -> "内容重复"; TidyReason.ALIKE -> "内容相近" }
val ImpressionGroup.word get() = when (this) { ImpressionGroup.KNOWN -> "事实记录"; ImpressionGroup.LIKES -> "习惯偏好"; ImpressionGroup.DATES -> "重要日期"; ImpressionGroup.LATELY -> "近期动态" }
val ReachReason.word get() = when (this) {
    ReachReason.OFF -> "当前未开启主动联系"
    ReachReason.PROACTIVE_OFF -> "未开启主动联系"
    ReachReason.NOT_ACQUAINTED -> "尚未互动过"
    ReachReason.QUIET_HOURS -> "当前为免打扰时段"
    ReachReason.ASKED_TO_WAIT -> "已约定暂不打扰"
    ReachReason.WAITING_FOR_REPLY -> "等待对方回复"
    ReachReason.JUST_TALKED -> "刚刚聊过"
    ReachReason.ENOUGH_TODAY -> "今日主动次数已达上限"
    ReachReason.PAUSED -> "通道异常，已暂停"
    ReachReason.NOTHING_TO_SAY -> "暂无需要主动说的事"
    ReachReason.STILL_THINKING -> "正在判断是否发消息"
    ReachReason.ON_ITS_WAY -> "消息正在发送"
    ReachReason.LET_IT_BE -> "考虑后决定暂不发送"
    ReachReason.LISTENING -> "选择先观察"
    ReachReason.NOTHING_NEW -> "群聊暂无新消息"
    ReachReason.NOT_WRITTEN -> "草稿生成失败"
    ReachReason.THEY_SPOKE -> "对方刚发来消息，先等待"
}
val DeliveryState.word get() = when (this) {
    DeliveryState.ARRIVED -> "已送达"
    DeliveryState.WAITING -> "待发送"
    DeliveryState.UNSURE -> "送达状态未知"
    DeliveryState.REVIEW -> "需确认送达"
    DeliveryState.FAILED -> "发送失败"
    DeliveryState.CALLED_OFF -> "已取消"
    DeliveryState.TAKEN_BACK -> "已撤回"
}
val DeliveryKind.word get() = when (this) {
    DeliveryKind.REPLY -> "回复"
    DeliveryKind.CONTACT -> "主动联系"
    DeliveryKind.CHIME -> "群聊插话"
    DeliveryKind.RELAY -> "转达消息"
    DeliveryKind.REMINDER -> "提醒"
    DeliveryKind.NOTICE -> "通知"
}
val TaskGroup.word get() = when (this) { TaskGroup.NEEDS_YOU -> "待审批"; TaskGroup.UNDER_WAY -> "进行中"; TaskGroup.DONE -> "已完成"; TaskGroup.AWAY -> "已归档" }
val TaskState.word get() = when (this) {
    TaskState.RUNNING -> "进行中"
    TaskState.DONE -> "已完成"
    TaskState.STOPPED -> "已停止"
    TaskState.FAILED -> "执行失败"
    TaskState.CUT_OFF -> "已中断"
}
/** For the menu, where there is room to say it whole. */
val Tier.word get() = when (this) { Tier.ASK_YOU -> "逐项审批"; Tier.ASK_KIN -> "Kin 预审"; Tier.FREE_HERE -> "工作区自动"; Tier.FREE -> "完全自动" }
/** For the row of helpers. */
val Tier.note get() = when (this) {
    Tier.ASK_YOU -> "每步操作都需要你确认"
    Tier.ASK_KIN -> "由 Kin 审核后放行"
    Tier.FREE_HERE -> "仅可在任务目录内自动修改"
    Tier.FREE -> "可修改工作区外的文件"
}
val Stance.word get() = when (this) { Stance.AGREE -> "达成共识"; Stance.DIFFER -> "存在分歧"; Stance.ALONE -> "独立观点"; Stance.OPEN -> "待定" }
val DecisionAnswer.word get() = when (this) { DecisionAnswer.YES -> "已批准"; DecisionAnswer.NO -> "已拒绝"; DecisionAnswer.ASKED_YOU -> "交由你决定" }
val Check.word get() = when (this) {
    Check.PASSED -> "已通过检查"
    Check.NEEDS_CHANGES -> "需要修改"
    Check.CLASHED -> "代码合并冲突"
    Check.FAILED -> "检查未通过"
    Check.CUT_SHORT -> "检查中断"
}
val QuotaLimit.word get() = when (this) { QuotaLimit.TOO_OFTEN -> "请求频率受限"; QuotaLimit.USED_UP -> "配额已用尽" }
val RecallTier.word get() = when (this) { RecallTier.USED -> "直接引用"; RecallTier.BESIDE -> "上下文联想" }
val AnswerEnd.word get() = when (this) { AnswerEnd.IN -> "已完成"; AnswerEnd.FAILED -> "执行失败"; AnswerEnd.LATE -> "已超时"; AnswerEnd.STOPPED -> "已中止" }
val FileKind.word get() = when (this) {
    FileKind.PATCH -> "补丁"
    FileKind.DOCUMENT -> "文档"
    FileKind.SHEET -> "表格"
    FileKind.DATA -> "数据"
    FileKind.PICTURE -> "图片"
    FileKind.PAGE -> "网页"
    FileKind.SLIDES -> "幻灯片"
    FileKind.CODE -> "代码"
    FileKind.SOUND -> "录音"
    FileKind.VIDEO -> "视频"
    FileKind.ARCHIVE -> "压缩包"
    FileKind.LOG -> "记录"
    FileKind.OTHER -> "文件"
}
private val FileKind.inASentence get() = when (this) {
    FileKind.DOCUMENT, FileKind.DATA, FileKind.SLIDES, FileKind.LOG -> "这份$word"
    FileKind.SHEET -> "这张表"
    FileKind.PICTURE -> "这张图"
    FileKind.CODE, FileKind.SOUND, FileKind.VIDEO -> "这段$word"
    else -> "这个$word"
}
val AppLink.word get() = when (this) {
    AppLink.CONNECTED -> "已连接"
    AppLink.REACHABLE -> "可连接"
    AppLink.CONNECTING -> "连接中"
    AppLink.NEEDS_LOGIN -> "需重新扫码"
    AppLink.OFF -> "未启用"
    AppLink.FAILED -> "连接失败"
}
val Feature.word get() = when (this) {
    Feature.DREAMS -> "梦境"
    Feature.DIARY_REPLIES -> "允许在日记下留言"
    Feature.LETTERS -> "时光信"
    Feature.ANNIVERSARIES -> "纪念日提醒"
    Feature.WINDOW_NOTES -> "对话后生成便签"
    Feature.CAREFUL_RECALL -> "记忆相关性重排"
    Feature.IMPRESSIONS -> "人物印象卡"
}
val AnswerWay.word get() = when (this) { AnswerWay.ALWAYS -> "每条必回"; AnswerWay.AS_SHE_LIKES -> "自主决定" }
val VoiceTone.word get() = when (this) { VoiceTone.STELLA -> "海星"; VoiceTone.TIDE -> "暗潮" }
val Pace.word get() = when (this) { Pace.LIVELY -> "高频"; Pace.EVEN -> "均衡"; Pace.SPARING -> "省流"; Pace.OWN -> "自定义" }
