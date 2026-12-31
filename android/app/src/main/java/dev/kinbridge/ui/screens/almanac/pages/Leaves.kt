package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.runtime.Immutable
import dev.kinbridge.ui.Creation
import dev.kinbridge.ui.DiaryPage
import dev.kinbridge.ui.Dream
import dev.kinbridge.ui.FileKind
import dev.kinbridge.ui.Hunch
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.Letter
import dev.kinbridge.ui.Outing
import dev.kinbridge.ui.OutingEnd
import dev.kinbridge.ui.OutingKind
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.Paper
import dev.kinbridge.ui.Sticker
import dev.kinbridge.ui.Trait
import dev.kinbridge.ui.TraitState
import dev.kinbridge.ui.WindowNote
import dev.kinbridge.ui.Wish
import dev.kinbridge.ui.WishKind
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.word
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One thing on the shelf. What it is decides on which paper it lies, how it opens and what can be done with it. */
@Immutable
internal sealed interface Leaf {
    val key: String
    val kind: PageKind

    /** For the order on the shelf, and the day it belongs to. */
    val at: Long?

    /** An envelope and a strip of paper are narrow: two of them lie side by side. */
    val isNarrow: Boolean get() = false

    /** Something she made: a picture is shown as the picture. */
    data class Made(val creation: Creation) : Leaf {
        override val key get() = "made/${creation.ref.raw}"
        override val kind get() = PageKind.CREATION
        override val at get() = creation.at
        val picture get() = creation.files.firstOrNull { it.kind == FileKind.PICTURE }
    }

    /** A place she wandered to. */
    data class Wandered(val outing: Outing) : Leaf {
        override val key get() = "out/${outing.ref.raw}"
        override val kind get() = PageKind.OUTING
        override val at get() = outing.at
    }

    /** One line she brought back from outside. */
    data class Found(val outing: Outing, override val at: Long?) : Leaf {
        override val key get() = "found/${outing.ref.raw}"
        override val kind get() = PageKind.OUTING
        val text get() = outing.text ?: outing.title
    }

    /** Something she would like to do, on a strip of paper; it hangs where its deed will lie. */
    data class Wished(val wish: Wish, override val at: Long?) : Leaf {
        override val key get() = "wish/${wish.ref.raw}"
        override val kind get() = if (wish.kind == WishKind.MAKE) PageKind.CREATION else PageKind.OUTING
        override val isNarrow get() = true
    }

    /** All stickers on one sheet, as they lie among the other things. */
    data class StickerSheet(val stickers: ImmutableList<Sticker>, override val at: Long?) : Leaf {
        override val key get() = "stickers"
        override val kind get() = PageKind.STICKER
    }

    data class OneSticker(val sticker: Sticker) : Leaf {
        override val key get() = "sticker/${sticker.ref.raw}"
        override val kind get() = PageKind.STICKER
        override val at: Long? get() = null
    }

    data class FromDiary(val page: DiaryPage) : Leaf {
        override val key get() = "diary/${page.ref.raw}"
        override val kind get() = PageKind.DIARY
        override val at get() = page.at
    }

    data class Posted(val letter: Letter) : Leaf {
        override val key get() = "letter/${letter.ref.raw}"
        override val kind get() = PageKind.LETTER
        override val at get() = letter.opened ?: letter.written
        override val isNarrow get() = true
        val isSealed get() = letter.sealedUntil != null
    }

    data class Dreamt(val dream: Dream) : Leaf {
        override val key get() = "dream/${dream.ref.raw}"
        override val kind get() = PageKind.DREAM
        override val at get() = dream.at
    }

    data class Noted(val note: WindowNote) : Leaf {
        override val key get() = "note/${note.ref.raw}"
        override val kind get() = PageKind.NOTE
        override val at get() = note.at
    }

    /** What she thinks of herself, as one page among the others: the latest thing she found out. */
    data class Herself(val latest: Trait) : Leaf {
        override val key get() = "herself"
        override val kind get() = PageKind.TRAIT
        override val at get() = latest.at
    }

    data class OfHer(val trait: Trait) : Leaf {
        override val key get() = "trait/${trait.ref.raw}"
        override val kind get() = PageKind.TRAIT
        override val at get() = trait.at
    }

    data class Guessed(val hunch: Hunch) : Leaf {
        override val key get() = "guess/${hunch.ref.raw}"
        override val kind get() = PageKind.TRAIT
        override val at: Long? get() = null
    }

    /** All that is known of it while the computer at home sleeps: that it is there. */
    data class Glimpsed(val paper: Paper) : Leaf {
        override val key get() = "glimpse/${paper.kind}/${paper.ref.raw}"
        override val kind get() = paper.kind
        override val at get() = paper.at
        override val isNarrow get() = paper.kind == PageKind.LETTER
    }

    /** Collections are not read, they lead to what is in them. */
    val isCollection get() = this is StickerSheet || this is Herself
}

private const val DayMs = 86_400_000L

/** Stickers have no date: the sheet lies after the newest few, where one comes across it. */
private const val SheetsPlace = 4

/** Everything there is, the latest first. [kind] null is the mixed shelf: there the stickers are one sheet, and she herself is one page. */
internal fun KinUiState.leaves(kind: PageKind?, now: Long): ImmutableList<Leaf> {
    val (finds, trips) = shelf.outings.partition { it.at == null && it.end == null }
    val lastTrip = trips.maxOfOrNull { it.at ?: 0L } ?: now
    val dated = buildList<Leaf> {
        shelf.creations.mapTo(this, Leaf::Made)
        trips.mapTo(this, Leaf::Wandered)
        finds.mapIndexedTo(this) { i, find -> Leaf.Found(find, lastTrip - 1 - i) }
        // One that is about you belongs to her thoughts, not on this shelf.
        days.wishes.filter { it.kind != null && it.kind != WishKind.REACH_OUT }.mapIndexedTo(this) { i, wish -> Leaf.Wished(wish, now - DayMs - i) }
        shelf.diary.mapTo(this, Leaf::FromDiary)
        shelf.letters.mapTo(this, Leaf::Posted)
        shelf.dreams.mapTo(this, Leaf::Dreamt)
        shelf.notes.mapTo(this, Leaf::Noted)
        shelf.traits.filterNot { it.retired }.maxByOrNull { it.at ?: 0L }?.let { add(Leaf.Herself(it)) }
    }.sortedByDescending { it.at ?: Long.MIN_VALUE }
    return when (kind) {
        null -> {
            val place = minOf(SheetsPlace, dated.size)
            val sheet = if (shelf.stickers.isEmpty()) emptyList() else listOf(Leaf.StickerSheet(shelf.stickers, dated.getOrNull(place - 1)?.at))
            (dated.take(place) + sheet + dated.drop(place)).ifEmpty { shelf.glimpse.mapNotNull { it.glimpsed(now) } }
        }
        PageKind.STICKER -> shelf.stickers.map(Leaf::OneSticker)
        PageKind.TRAIT -> shelf.traits.filterNot { it.retired }.map(Leaf::OfHer) + shelf.hunches.map(Leaf::Guessed)
        else -> dated.filter { it.kind == kind }.ifEmpty { shelf.glimpse.filter { it.kind == kind }.mapNotNull { it.glimpsed(now) } }
    }.toImmutableList()
}

/** A letter that waits for its day says already all it has to say, while a note without its words says nothing. */
private fun Paper.glimpsed(now: Long): Leaf? = when {
    kind == PageKind.LETTER && at != null && at > now -> Leaf.Posted(Letter(ref, isDiary = false, hint = null, written = null, sealedUntil = at, opened = null, text = null))
    kind == PageKind.NOTE && title == null -> null
    else -> Leaf.Glimpsed(this)
}

/** One line of the shelf: a wide paper, or two narrow ones. */
@Immutable
internal data class ShelfRow(val leaves: ImmutableList<Leaf>) {
    val key get() = leaves.first().key
}

/** Lays the papers out so that no hole is left: a narrow one takes the next narrow one beside it, or the whole width when it is alone. */
internal fun rowsOf(leaves: List<Leaf>): ImmutableList<ShelfRow> {
    val rows = mutableListOf<ShelfRow>()
    val used = BooleanArray(leaves.size)
    leaves.forEachIndexed { i, leaf ->
        if (used[i]) return@forEachIndexed
        val beside = if (leaf.isNarrow) (i + 1..leaves.lastIndex).firstOrNull { !used[it] && leaves[it].isNarrow } else null
        if (beside != null) used[beside] = true
        rows += ShelfRow(if (beside == null) persistentListOf(leaf) else persistentListOf(leaf, leaves[beside]))
    }
    return rows.toImmutableList()
}

// What is said about a leaf.

/** The day a moment lies in, where one lives. */
internal fun dayOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
private fun sayDay(ms: Long?, now: Long, zone: ZoneId) = ms?.let { Words.sayDay(dayOf(it, zone), dayOf(now, zone)) }
private fun inOneLine(vararg parts: String?) = parts.filterNotNull().joinToString("，").ifEmpty { null }

/** The small line on the shelf: 今天, 写给下周一. Null where there is nothing worth saying. */
internal fun Leaf.whenSays(now: Long, zone: ZoneId = ZoneId.systemDefault()): String? = when (this) {
    is Leaf.Made, is Leaf.FromDiary, is Leaf.Noted -> sayDay(at, now, zone)
    is Leaf.Wandered -> inOneLine(sayDay(at, now, zone), outing.end?.takeIf { it != OutingEnd.DONE }?.word(OutingKind.WANDER))
    is Leaf.Found -> "带回来的一句"
    is Leaf.Wished -> Words.wishSays(wish)
    is Leaf.Posted -> letter.wrote(now, zone)
    is Leaf.Dreamt -> at?.let { nightSays(it, now, zone) }
    is Leaf.Herself -> "她眼里的自己"
    is Leaf.OfHer -> trait.state?.takeIf { it != TraitState.SETTLED }?.word
    is Leaf.Guessed -> hunch.says(now, zone)
    is Leaf.Glimpsed -> if (kind == PageKind.DREAM) at?.let { nightSays(it, now, zone) } else sayDay(at, now, zone)
    is Leaf.StickerSheet, is Leaf.OneSticker -> null
}

/** The same at the head of the open page, where there is room for the hour. */
internal fun Leaf.headSays(now: Long, zone: ZoneId = ZoneId.systemDefault()): String = when (this) {
    is Leaf.Made, is Leaf.Wandered, is Leaf.FromDiary, is Leaf.Noted -> at?.let { Words.sayWhen(it, now, zone = zone) }
    is Leaf.Dreamt -> at?.let { nightNoted(it, now, zone) }
    is Leaf.Wished -> "她的心愿"
    is Leaf.OfHer, is Leaf.Herself -> "她眼里的自己"
    is Leaf.Guessed -> "她猜的"
    else -> whenSays(now, zone)
} ?: kind.word

/** The name it goes by. */
internal fun Leaf.title(now: Long, zone: ZoneId = ZoneId.systemDefault()): String = when (this) {
    is Leaf.Made -> creation.title
    is Leaf.Wandered -> outing.title
    is Leaf.Found -> text
    is Leaf.Wished -> wish.title
    is Leaf.OneSticker -> sticker.name
    is Leaf.FromDiary -> page.title ?: opening(page.text)
    is Leaf.Posted -> Words.letterSays(letter, now, zone) ?: "已封存的时光信"
    is Leaf.Dreamt -> opening(dream.text)
    is Leaf.Noted -> note.text
    is Leaf.Herself -> latest.text
    is Leaf.OfHer -> trait.text
    is Leaf.Guessed -> hunch.text
    is Leaf.Glimpsed -> paper.title ?: kind.word
    is Leaf.StickerSheet -> kind.word
}

/** The day one can go to from here. What still lies ahead has none yet. */
internal fun Leaf.day(zone: ZoneId = ZoneId.systemDefault()): LocalDate? = when (this) {
    is Leaf.Made, is Leaf.Wandered, is Leaf.FromDiary, is Leaf.Noted, is Leaf.Dreamt, is Leaf.Glimpsed -> at?.let { dayOf(it, zone) }
    is Leaf.Posted -> letter.opened?.let { dayOf(it, zone) }
    else -> null
}

/** 写给下周一, 你写于12月20日. */
private fun Letter.wrote(now: Long, zone: ZoneId): String? {
    val until = sealedUntil ?: return written?.let { "${if (isDiary) Words.she else Words.you}写于${Words.sayDate(dayOf(it, zone))}" }
    return if (until == Long.MAX_VALUE) null else "${if (isDiary) "她封到" else "写给"}${sayDay(until, now, zone)}"
}

private fun Hunch.says(now: Long, zone: ZoneId): String = when {
    past -> "她猜过，还没对答案"
    until != null -> "她猜的，${Words.sayWhen(until, now, zone = zone)} 见分晓"
    else -> "她猜的"
}

/** A night belongs to the evening it began on: 今夜, 昨夜, 12月28日夜里. */
internal fun nightSays(ms: Long, now: Long, zone: ZoneId): String =
    when (val day = Words.sayDay(dayOf(ms - DayMs / 2, zone), dayOf(now, zone))) { "今天" -> "今夜"; "昨天" -> "昨夜"; else -> "${day}夜里" }

/** By daylight the clock would only confuse: then the night is enough. */
private fun nightNoted(ms: Long, now: Long, zone: ZoneId): String {
    val hour = Instant.ofEpochMilli(ms).atZone(zone).hour
    return nightSays(ms, now, zone) + if (hour >= 20 || hour < 8) " ${Words.sayTime(ms, zone)}" else ""
}

private val sentenceEnds = charArrayOf('。', '！', '？', '!', '?', '；', ';', '\n')
private val pauses = charArrayOf('，', ',', '、')

/** The first thing it says, where nobody gave it a name. */
internal fun opening(text: String, most: Int = 24): String {
    val said = plain(text)
    val end = said.indexOfAny(sentenceEnds)
    val first = (if (end < 0) said else said.take(end + 1)).trimEnd('。', '；', ';', ' ')
    if (first.length <= most) return first
    val pause = first.take(most).lastIndexOfAny(pauses)
    return first.take(if (pause > 6) pause else most)
}

private val fence = Regex("```[\\s\\S]*?(?:```|$)")
private val link = Regex("""!?\[([^\]]*)\]\((https?://[^)\s]+)\)""")
private val address = Regex("""https?://[^\s)\]，。、；」）]+""")
private val lineMark = Regex("""(?m)^\s*(?:#{1,6}|>|[-*+]|\d+\.)\s+""")
private val emphasis = Regex("""[*_~`]{1,3}(?=\S)|(?<=\S)[*_~`]{1,3}""")
private val gaps = Regex("""\s+""")

/** Her words without the marks of a program, for the small print on the shelf. */
internal fun plain(text: String): String =
    text.replace(fence, " ").replace(link, "$1").replace(address, "").replace(lineMark, "").replace(emphasis, "").replace(gaps, " ").trim()

/** The same paragraph by paragraph, for reading. */
internal fun paragraphs(text: String): List<String> = text.replace(fence) { it.value.trim('`').trim() }.replace(link, "$1").split(Regex("\n\\s*\n"))
    .map { part -> part.lines().joinToString("\n") { it.replace(lineMark, "").replace(emphasis, "").trimEnd() }.trim() }.filter { it.isNotEmpty() }

/** A place on the web that stands in a story. */
@Immutable
internal data class Seen(val url: String, val name: String)

/** Where she has been, each place once and by its name. */
internal fun seenIn(text: String): List<Seen> {
    val found = linkedMapOf<String, String>()
    link.findAll(text).forEach { found[it.groupValues[2]] = it.groupValues[1] }
    address.findAll(text).forEach { found.putIfAbsent(it.value, it.value.substringAfter("//").substringBefore('/').removePrefix("www.")) }
    return found.filterValues(String::isNotBlank).map { (url, name) -> Seen(url, name) }
}
