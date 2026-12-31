package dev.kinbridge.ui.screens.almanac.people

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Impression
import dev.kinbridge.ui.ImpressionCard
import dev.kinbridge.ui.ImpressionChange
import dev.kinbridge.ui.ImpressionGroup
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.ImpressionDraft
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.rowLens
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.days.Choice
import dev.kinbridge.ui.screens.almanac.days.LivingRows
import dev.kinbridge.ui.screens.almanac.days.OneLine
import dev.kinbridge.ui.screens.almanac.days.OpenPlace
import dev.kinbridge.ui.screens.almanac.days.PickDay
import dev.kinbridge.ui.screens.almanac.days.dayOf
import dev.kinbridge.ui.screens.almanac.days.overTheEdges
import dev.kinbridge.ui.screens.almanac.days.rememberGlow
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A sentence while it is being written. [one] is null for something new. */
@Immutable
private data class Writing(val one: Impression?, val group: ImpressionGroup, val text: String, val on: LocalDate? = null, val until: LocalDate? = null, val hint: String? = null) {
    val isReady get() = text.isNotBlank() && (group != ImpressionGroup.DATES || on != null)
    fun told() = ImpressionDraft(group, text.trim().replace(Regex("\\s+"), " "), on, until, hint)
}

private val ImpressionGroup.asks: String
    get() = when (this) {
        ImpressionGroup.KNOWN -> "一件真的事"
        ImpressionGroup.LIKES -> "喜欢什么"
        ImpressionGroup.DATES -> "什么日子"
        ImpressionGroup.LATELY -> "最近怎么样"
    }

/** Four short groups: what she knows, what they like, the days, and lately. A group with nothing in it is not there. */
@Composable
internal fun Facts(one: Someone, card: ImpressionCard?, now: Long, room: PeopleRoom, vm: KinViewModel) {
    val menus = LocalMenus.current
    val scope = rememberCoroutineScope()
    val today = dayOf(now)
    val items = card?.items.orEmpty()
    var writing by room.begun("fact ${one.ref.raw}") { mutableStateOf<Writing?>(null) }
    // Something new stands in the list at once, though the host has yet to give it a name of its own.
    var told by remember(one.ref) { mutableStateOf<Writing?>(null) }

    fun send(sent: Writing) {
        var isKept = false
        val job: Job = (if (sent.one == null) vm.people.addImpression(one.ref, sent.told()) { isKept = true }
            else vm.people.changeImpression(one.ref, sent.one, sent.told()) { isKept = true }) ?: return
        writing = null
        if (sent.one == null) told = sent
        scope.launch {
            job.join()
            if (isKept) return@launch
            told = null
            // What did not arrive comes back to where it was written.
            if (writing == null) writing = sent
        }
    }
    fun lines(fact: Impression) = listOf(
        MenuItem("改一改", GlassIcons.Pencil) { writing = Writing(fact, fact.group, fact.text, fact.on, fact.until) },
        MenuItem("换个地方放", GlassIcons.Branch, within = ImpressionGroup.entries.filter { it != fact.group }.map { group ->
            MenuItem(group.word) { Writing(fact, group, fact.text, fact.on, fact.until).let { if (it.isReady) send(it) else writing = it } }
        }),
        MenuItem("和她聊聊", GlassIcons.Presence) { vm.talk(fact.text) },
        MenuItem("拿掉", GlassIcons.Close, isDanger = true, opensGroup = true) { vm.people.forget(one.ref, fact) },
    )

    val open = writing
    BackHandler(open != null) { writing = null }
    val groups = ImpressionGroup.entries.filter { group -> items.any { it.group == group } || open?.group == group || told?.group == group }
    Column(Modifier.padding(top = 4.dp)) {
        card?.summary?.let { Words(it, style = type.label, color = glassColors.ink2) }
        for (group in groups) key(group) {
            val known = remember(items, group, today) { inOrder(group, items.filter { it.group == group }, today) }
            FactGroup(
                group, known, open?.takeIf { it.group == group }, told?.takeIf { it.group == group }, today,
                onAdd = { writing = Writing(null, group, "") }, lines = ::lines, onAnswer = { fact, yes -> vm.people.answerSuggestion(one.ref, fact, yes) },
            ) { now -> FactEditor(now, today, { writing = it }, { writing = null }) { send(now) } }
        }
        if (groups.isEmpty()) Words(Words.beside("她还不太认识", one.who) + "。", Modifier.padding(top = 20.dp, bottom = 6.dp), type.voiceM, glassColors.ink2)
        if (groups.size < ImpressionGroup.entries.size) LivingGlassButton(
            "告诉她一句", { menus.open("哪一类", ImpressionGroup.entries.map { group -> MenuItem(group.word, detail = group.asks) { writing = Writing(null, group, "") } }) },
            Modifier.padding(top = 8.dp), GlassButtonStyle.BARE, GlassIcons.Plus,
        )
    }
}

/** The nearest day first, and what is over after everything that still comes. */
private fun inOrder(group: ImpressionGroup, items: List<Impression>, today: LocalDate): List<Impression> =
    if (group != ImpressionGroup.DATES) items else items.sortedWith(compareBy({ it.on != null && it.on < today }, { it.on ?: LocalDate.MAX }))

@Composable
private fun FactGroup(
    group: ImpressionGroup, items: List<Impression>, open: Writing?, told: Writing?, today: LocalDate, onAdd: () -> Unit, lines: (Impression) -> List<MenuItem>,
    onAnswer: (Impression, Boolean) -> Unit, editor: @Composable (Writing) -> Unit,
) {
    Column(Modifier.padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Words(group.word, Modifier.weight(1f).semantics { heading() }, type.label.copy(fontWeight = FontWeight.SemiBold), glassColors.ink2)
            RoundKey(GlassIcons.Plus, "再记一句，${group.word}", onAdd)
        }
        Hair(Modifier.padding(end = 6.dp))
        val news = told?.told()
        val known = news?.let { items.find { one -> one.text == it.text } }
        val rows = items + listOfNotNull(news?.takeIf { known == null }, open?.takeIf { it.one?.group != group })
        LivingRows(rows, { if (it is Writing) "open" else if (it is ImpressionDraft || it == known) "told" else (it as Impression).ref }, Modifier.padding(top = 4.dp)) { row ->
            val written = open?.takeIf { row is Writing || (row as? Impression)?.ref == it.one?.ref && it.one != null }
            when {
                written != null -> OpenPlace(Modifier.padding(vertical = 4.dp)) { editor(written) }
                row is Impression -> Fact(row.text, row.on, group, today, row.change, { lines(row) }) { onAnswer(row, it) }
                row is ImpressionDraft -> Fact(row.text, row.on, group, today)
            }
        }
    }
}

/** One sentence in her hand. What she would like to change about it hangs right under it. */
@Composable
private fun Fact(
    text: String, on: LocalDate?, group: ImpressionGroup, today: LocalDate, change: ImpressionChange? = null, lines: (() -> List<MenuItem>)? = null, onAnswer: (Boolean) -> Unit = {},
) {
    val colors = glassColors
    val day = on?.takeIf { group == ImpressionGroup.DATES }?.let { Words.sayDay(it, today) }
    Column(
        Modifier.overTheEdges(8.dp).rowLens(colors, 16.dp, light = rememberGlow(text)).then(if (lines != null) Modifier.holdsMenu(text, lines) else Modifier)
            .padding(horizontal = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Words(text, Modifier.weight(1f).padding(vertical = 8.dp), type.voiceM)
            if (day != null) Words(day, style = type.small, color = colors.lum, lines = 1)
            if (lines != null) More("这句话", items = lines)
        }
        Wish(change, group, onAnswer)
    }
}

/** A yes goes up into the sentence, a no goes away. */
@Composable
private fun Wish(change: ImpressionChange?, group: ImpressionGroup, onAnswer: (Boolean) -> Unit) {
    val colors = glassColors
    val kept = remember { arrayOfNulls<String>(1) }
    val says = change?.let { wanted ->
        Words.suggestionSays(wanted)?.let { said -> said + wanted.group?.takeIf { it != group && !wanted.retires }?.let { "，放到「${it.word}」里" }.orEmpty() + wanted.because?.let { "\n$it" }.orEmpty() }
    }
    if (says != null) kept[0] = says
    val isReduced = LocalReducedMotion.current
    AnimatedVisibility(
        says != null, enter = fadeIn(tween(220)) + expandVertically(LivingMotion.sizes(273f, 30f)),
        exit = if (isReduced) fadeOut(LivingMotion.hush()) else fadeOut(tween(LivingMotion.LeaveMs)) + shrinkVertically(tween(230, 90)),
    ) {
        val line = colors.lum.copy(alpha = 0.45f)
        Column(
            Modifier.fillMaxWidth().padding(end = 44.dp, bottom = 10.dp).drawWithCache {
                val x = 5.dp.toPx()
                val y = 15.dp.toPx()
                val turn = 7.dp.toPx()
                val thread = Path().apply {
                    moveTo(x, -4.dp.toPx())
                    lineTo(x, y - turn)
                    quadraticTo(x, y, x + turn, y)
                    lineTo(x + turn + 3.dp.toPx(), y)
                }
                val thin = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round)
                onDrawBehind { drawPath(thread, line, style = thin) }
            }.padding(start = 24.dp).semantics { contentDescription = "她想改这一句" },
        ) {
            Words(kept[0].orEmpty(), Modifier.padding(top = 3.dp), type.voiceM.copy(fontSize = type.voiceM.fontSize * 0.94f), colors.ink2)
            Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(4.dp)) {
                LivingGlassButton("好", { onAnswer(true) })
                LivingGlassButton("不用", { onAnswer(false) }, style = GlassButtonStyle.BARE)
            }
        }
    }
}

/** The sentence, and what belongs to it: its day, until when it holds, what should bring it to her mind. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FactEditor(now: Writing, today: LocalDate, onChange: (Writing) -> Unit, onNever: () -> Unit, onKeep: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    var asksForDay by remember { mutableStateOf(false) }
    var asksWhen by remember { mutableStateOf(false) }
    val isDate = now.group == ImpressionGroup.DATES
    fun keep() {
        if (now.isReady) onKeep() else if (now.text.isNotBlank()) asksForDay = true // the day is still missing
    }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        OneLine(now.text, now.group.asks, { onChange(now.copy(text = it)) }, ::keep, Modifier.focusRequester(focus), most = 300, lines = 5)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
            if (isDate) Choice(now.on?.let { Words.sayDay(it, today) } ?: "哪一天", "哪一天") { asksForDay = true }
            if (now.group == ImpressionGroup.LATELY) Choice(now.until?.let { "记到${Words.sayDay(it, today)}" } ?: "记到哪天", "记到哪天") { asksForDay = true }
            if (!asksWhen) Choice("说到什么时想起", "说到什么时想起") { asksWhen = true }
        }
        if (asksWhen) OneLine(now.hint.orEmpty(), "说到什么时想起", { onChange(now.copy(hint = it)) }, ::keep, most = 80)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.End)) {
            LivingGlassButton("算了", onNever, style = GlassButtonStyle.BARE)
            LivingGlassButton(if (now.one == null) "记下" else "改好了", ::keep, enabled = now.text.isNotBlank())
        }
    }
    if (!asksForDay) return
    if (isDate) PickDay("哪一天", now.on ?: today, today, { asksForDay = false }) { onChange(now.copy(on = it)) }
    else PickDay("记到哪天", now.until ?: today, today, { asksForDay = false }, reach = today..LocalDate.MAX) { onChange(now.copy(until = it)) }
}
