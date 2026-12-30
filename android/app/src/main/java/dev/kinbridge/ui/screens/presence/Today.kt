package dev.kinbridge.ui.screens.presence

import androidx.compose.runtime.Immutable
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.Count
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DayKind
import dev.kinbridge.ui.DaysState
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.comingUp
import dev.kinbridge.ui.ring
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal const val HourMs = 3_600_000L
internal const val DayMs = 24 * HourMs

/** What she says of herself: 安静而清醒, and under it 有点惦记温室的补丁. */
@Immutable
internal data class HerWords(val feeling: String, val more: String? = null)

/** The feeling has to fit on one line. */
private const val OneLine = 12

internal fun herWords(feeling: String?, undertone: String?): HerWords? {
    val text = feeling?.trim()?.trimEnd('。', '.')?.ifEmpty { null } ?: return null
    val cut = if (text.length > OneLine) text.indexOfFirst { it in "，；。" } else -1
    return if (cut in 2..OneLine) HerWords(text.take(cut), text.drop(cut + 1).trim().ifEmpty { null }) else HerWords(text, undertone)
}

/** Where the whole story of something stands. */
internal enum class Door { DAYS, PAGES, STUDIO }

/** Something on the ring: filled when she has done it, hollow while it is still to come. */
@Immutable
internal data class DayMark(val hour: Float, val id: String, val title: String, val more: String?, val door: Door?, val isDone: Boolean, val source: Ref? = null)

/** Closer than this two points on the ring would touch. */
private const val Touching = 8f / 60f

internal fun DaysState.marks(now: Long, zone: ZoneId): List<DayMark> {
    val today = dayOf(now, zone)
    val told = stories[today]?.moments.orEmpty().associateBy { it.ref }
    val planned = items.associateBy { it.ref }
    val marks = ring(now, zone).map { mark ->
        val more = if (mark.done) told[mark.ref]?.text else planned[mark.ref]?.let { Words.itemSays(it, now, zone) }
        DayMark(mark.hour, mark.ref.raw, mark.title, more, doorOf(mark.kind), mark.done, told[mark.ref]?.source)
    }
    return marks.fold(emptyList()) { all, mark ->
        val before = all.lastOrNull()
        val touches = before != null && mark.hour - before.hour < Touching && before.isDone == mark.isDone
        if (touches) all.dropLast(1) + before!!.copy(more = "还有「${mark.title}」") else all + mark
    }
}

private fun doorOf(kind: DayKind?): Door? = when (kind) {
    DayKind.WORK -> Door.STUDIO
    DayKind.DIARY, DayKind.DREAM, DayKind.DARKROOM, DayKind.LETTER, DayKind.CREATION, DayKind.OUTING -> Door.PAGES
    DayKind.DAILY, DayKind.REMINDER, DayKind.ROUTINE, DayKind.CYCLE, DayKind.SPAN, DayKind.ANNIVERSARY, DayKind.PROMISE, DayKind.PLAN, DayKind.STEP -> Door.DAYS
    else -> null
}

internal val Door.tab: AlmanacTab? get() = when (this) {
    Door.DAYS -> AlmanacTab.DAYS
    Door.PAGES -> AlmanacTab.PAGES
    Door.STUDIO -> null
}

/** What is ahead, each round told once: a period is announced before its day as well. */
@Immutable
internal data class Ahead(val next: DayItem?, val today: List<DayItem>, val later: List<DayItem>)

internal fun DaysState.ahead(now: Long, zone: ZoneId): Ahead {
    val coming = comingUp(now, zone)
    val told = HashSet<String>()
    fun once(items: List<DayItem>) = items.filter { item -> item.handles.cycle?.let { told.add(it.raw) } ?: true }
    val next = coming.next?.also { it.handles.cycle?.let { cycle -> told.add(cycle.raw) } }
    return Ahead(next, once(coming.today.filter { it != next }), once(coming.later.filter { it != next }))
}

/** How long until the next thing, and how much of the dial is still lit. */
@Immutable
internal data class Countdown(val figure: Count, val left: Float)

internal fun DayItem.countdown(now: Long, zone: ZoneId): Countdown? {
    val at = start ?: return null
    if (allDay) {
        val days = ChronoUnit.DAYS.between(dayOf(now, zone), dayOf(at, zone)).toInt()
        return Countdown(Count(days, "天"), (days / 7f).coerceIn(0f, 1f))
    }
    val figure = Words.countdown(at - now)
    val whole = when (figure.unit) {
        "分钟" -> HourMs
        "小时" -> DayMs
        else -> 7 * DayMs
    }
    return Countdown(figure, ((at - now).toFloat() / whole).coerceIn(0f, 1f))
}

/** 今天 16:00, or the day alone. */
internal fun DayItem.whenIs(now: Long, zone: ZoneId): String? = start?.let { Words.sayWhen(maxOf(it, if (allDay) now else it), now, allDay, zone) }

/** 2 小时后，今天 16:00，提前 30 分钟告诉你. From tomorrow on the day alone says it: 明天 18:30. */
internal fun DayItem.wholeStory(now: Long, zone: ZoneId): String {
    val until = start?.let { Words.sayIn(it, now, allDay, zone) }
    val time = whenIs(now, zone)
    return listOfNotNull(until?.takeUnless { time != null && time.startsWith(it) }, time, Words.itemSays(this, now, zone)).joinToString("，")
}

internal fun dayOf(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

/** 14.5 for half past two. */
internal fun hourOf(ms: Long, zone: ZoneId): Float = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().toSecondOfDay() / 3600f
