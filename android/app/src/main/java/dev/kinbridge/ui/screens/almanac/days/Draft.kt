package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DayKind
import dev.kinbridge.ui.Recipient
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.DayDraft
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

internal enum class DraftKind { REMINDER, DAILY, SPAN }

/** Who a thing is for when nobody says otherwise. */
internal val You = Ref("person:person_a")
internal val Herself = Ref("own")

/**
 * A line that is still open: something new, or something of yours being changed.
 *
 * @property changes the entry that is being changed, by its [id]; null for something new.
 * @property early minutes of warning; null leaves it as it is.
 */
@Immutable
internal data class Draft(
    val kind: DraftKind, val text: String, val day: LocalDate, val time: LocalTime? = null, val last: LocalDate? = null, val early: Int = 0, val whom: Ref = You,
    val changes: String? = null,
) {
    val minute: Int? get() = time?.minuteOfDay

    /** What the host is told. Where nothing was changed about whom it is for, nothing is said about it. */
    fun written(before: DayItem?): DayDraft {
        val said = text.trim().replace(Regex("\\s+"), " ")
        val to = whom.takeUnless { before != null && it == (before.whom ?: You) }
        val ahead = early.takeUnless { before != null && it == (before.remindBefore ?: 0) }
        return when (kind) {
            DraftKind.DAILY -> DayDraft.Daily(said, day, time, to, ahead)
            DraftKind.REMINDER -> DayDraft.Reminder(said, day, time ?: LocalTime.of(9, 0), last, to, ahead)
            DraftKind.SPAN -> DayDraft.Span(said, day, last ?: day, to, ahead)
        }
    }

    companion object {
        /** What was typed survives a look at another page. */
        val Kept: Saver<Draft?, Any> = Saver(
            save = { it?.run { arrayListOf(kind.name, text, day.toString(), time?.toString().orEmpty(), last?.toString().orEmpty(), early.toString(), whom.raw, changes.orEmpty()) } ?: false },
            restore = { kept ->
                (kept as? List<*>)?.map { it.toString() }?.let { (kind, text, day, time, last) ->
                    Draft(DraftKind.valueOf(kind), text, LocalDate.parse(day), time.ifEmpty { null }?.let(LocalTime::parse), last.ifEmpty { null }?.let(LocalDate::parse),
                        kept[5].toString().toInt(), Ref(kept[6].toString()), kept[7].toString().ifEmpty { null })
                }
            },
        )
    }
}

/** An entry, opened to be written anew. Null for what is not yours to change. */
internal fun DayItem.opened(zone: ZoneId): Draft? {
    val day = firstDay(zone) ?: return null
    val last = lastDay(zone)
    val kind = if (cycle != null) return null else if (handles.daily != null) DraftKind.DAILY else if (handles.reminder != null) DraftKind.REMINDER
        else if (handles.span != null) DraftKind.SPAN else return null
    return Draft(kind, title, day, if (allDay) null else start?.let { timeOf(minuteOf(it, zone)) }, last.takeIf { kind == DraftKind.SPAN || it != day }, remindBefore ?: 0, whom ?: You, id)
}

private val DraftKind.asks: String
    get() = when (this) {
        DraftKind.REMINDER -> "到时候提醒什么？"
        DraftKind.DAILY -> "要做什么？"
        DraftKind.SPAN -> "这几天叫什么？"
    }

private val usualLeads = listOf(0, 10, 30, 60, 1440)
internal fun leadWords(minutes: Int): String = if (minutes > 0) "提前 ${Words.saySpan(minutes * 60_000L)}" else "准点告诉你"

/** How early she says it. What is set now is always among the choices. */
internal fun leadLines(now: Int, choose: (Int) -> Unit): List<MenuItem> =
    (usualLeads + now).distinct().sorted().map { minutes -> MenuItem(leadWords(minutes), isChosen = minutes == now) { choose(minutes) } }

internal fun recipientName(whom: Ref, recipients: List<Recipient>): String = when (whom) {
    You -> Words.you
    Herself -> "Kin"
    else -> recipients.find { it.ref == whom }?.name ?: Words.someone
}

internal fun recipientLines(now: Ref, recipients: List<Recipient>, choose: (Ref) -> Unit): List<MenuItem> {
    val all = recipients.map { it.ref }.let { known -> if (You in known) known else listOf(You) + known }
    return all.map { one -> MenuItem(recipientName(one, recipients), detail = if (recipients.find { it.ref == one }?.isGroup == true) "群" else null, isChosen = one == now) { choose(one) } }
}

/**
 * The open line itself: one field, and under it what one may say more, all of it already answered.
 *
 * @param seen the day one looks at. Another one is said.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DraftForm(
    draft: Draft, seen: LocalDate, today: LocalDate, recipients: List<Recipient>, onChange: (Draft) -> Unit, onKeep: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier,
    before: @Composable RowScope.() -> Unit = {},
) {
    val menus = LocalMenus.current
    var asksForDay by remember { mutableStateOf<Boolean?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val said = if (draft.last != null) dayRange(draft.day, draft.last, today) else if (draft.day == seen) null else Words.sayDay(draft.day, today)

    fun askForDay() = menus.open("哪一天", listOfNotNull(
        MenuItem(if (draft.kind == DraftKind.SPAN) "从哪天" else "换一天", GlassIcons.Tomorrow, Words.sayDay(draft.day, today)) { asksForDay = false },
        MenuItem("到哪天", GlassIcons.Ribbon, draft.last?.let { Words.sayDay(it, today) }) { asksForDay = true }.takeIf { draft.kind != DraftKind.DAILY },
        MenuItem("就这一天", GlassIcons.Close) { onChange(draft.copy(last = null)) }.takeIf { draft.kind == DraftKind.REMINDER && draft.last != null },
    ))

    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            before()
            OneLine(draft.text, draft.kind.asks, { onChange(draft.copy(text = it)) }, onKeep, Modifier.weight(1f).focusRequester(focus))
        }
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), Arrangement.Center) {
            if (draft.kind == DraftKind.SPAN || draft.time != null) Choice(if (draft.kind == DraftKind.SPAN && draft.early == 0) "不用提醒" else leadWords(draft.early), "提前说") {
                menus.open("提前说", leadLines(draft.early) { onChange(draft.copy(early = it)) })
            }
            Choice(Words.beside("给", recipientName(draft.whom, recipients)), "给谁") {
                menus.open("给谁", recipientLines(draft.whom, recipients) { onChange(draft.copy(whom = it)) })
            }
            Choice(said ?: "换一天", "哪一天", ::askForDay)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.End), Alignment.CenterVertically) {
            LivingGlassButton("算了", onClose, style = GlassButtonStyle.BARE)
            LivingGlassButton(if (draft.changes == null) "记下" else "改好了", onKeep, enabled = draft.text.isNotBlank())
        }
    }
    asksForDay?.let { isLast ->
        PickDay(if (isLast) "到哪天" else "哪一天", if (isLast) draft.last ?: draft.day else draft.day, today, { asksForDay = null },
            reach = if (isLast) draft.day..LocalDate.MAX else null) { day ->
            onChange(
                if (isLast) draft.copy(last = day.takeUnless { it == draft.day && draft.kind == DraftKind.REMINDER })
                else draft.copy(day = day, last = draft.last?.let { maxOf(it, day) }),
            )
        }
    }
}

/** 今天到周日, 1月1日到 1月3日. */
internal fun dayRange(from: LocalDate, last: LocalDate, today: LocalDate): String =
    if (from == last) Words.sayDay(from, today) else "${Words.sayDay(from, today)}到${Words.sayDay(last, today)}"

/** One line to write in, that says 记下 by its own key as well. */
@Composable
internal fun OneLine(value: String, hint: String, onChange: (String) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier, most: Int = 120, lines: Int = 1, about: String = hint) {
    val colors = glassColors
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    BasicTextField(
        field,
        { next ->
            val told = next.text.take(most)
            field = if (told == next.text) next else field
            if (field.text != value) onChange(field.text)
        },
        modifier.fillMaxWidth().semantics { contentDescription = about }.glassWell(colors, 16.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        singleLine = lines == 1, maxLines = lines, textStyle = type.body.copy(color = colors.ink), cursorBrush = SolidColor(colors.lum),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { input ->
            Box {
                if (field.text.isEmpty()) Words(hint, color = colors.ink3, lines = 1)
                input()
            }
        },
    )
}

/** Something that is already answered and can be answered otherwise. [about] is the question. */
@Composable
internal fun Choice(words: String, about: String, onClick: () -> Unit) {
    val colors = glassColors
    Row(
        Modifier
            .glassClickable(22.dp, onClick = onClick)
            .clearAndSetSemantics { contentDescription = "$about，$words" }
            .heightIn(min = 44.dp)
            .padding(horizontal = 9.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) {
        Words(words, style = type.label, color = colors.ink2, lines = 1)
        GlassIcon(GlassIcons.ChevronDown, colors.ink3, 13.dp)
    }
}

/** What a new line begins with: an hour that is still free, a full one, not in the night. */
internal fun freeTime(day: LocalDate, today: LocalDate, now: LocalTime, taken: List<Int>): LocalTime {
    var hour = if (day == today) now.hour + if (now.minute < 24) 1 else 2 else 9
    while (hour < 22 && taken.any { abs(it - hour * 60) < 24 }) hour++
    val at = LocalTime.of(hour.coerceAtMost(23), 0)
    return if (day == today && at <= now) LocalTime.of(23, 59) else at
}

internal val doors = setOf(DayKind.DIARY, DayKind.DREAM, DayKind.LETTER, DayKind.DARKROOM, DayKind.OUTING, DayKind.CREATION, DayKind.WORK)
