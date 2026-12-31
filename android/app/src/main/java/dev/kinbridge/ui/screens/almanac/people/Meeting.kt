package dev.kinbridge.ui.screens.almanac.people

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.PeopleState
import dev.kinbridge.ui.Person
import dev.kinbridge.ui.Stranger
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.GroupChange
import dev.kinbridge.ui.actions.PersonChange
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingGlassSegmented
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.days.LivingRows
import dev.kinbridge.ui.screens.almanac.days.OneLine
import dev.kinbridge.ui.screens.almanac.days.dayOf
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Asks { WHO, NAME, WHERE, ACCOUNT, FIRST }
private const val Nowhere = "none"

@Immutable
private data class Answers(val name: String = "", val isGroup: Boolean = false, val app: String? = null, val account: String = "") {
    val place get() = Apps.toMap()[app]
}

/** A talk that is going on. It waits when one looks elsewhere in between. */
@Stable
private class Talk(stranger: Stranger?) {
    var at by mutableStateOf(if (stranger != null && !stranger.isGroup) Asks.WHO else Asks.NAME)
    var answers by mutableStateOf(Answers(isGroup = stranger?.isGroup == true))
    /** What is being typed, and the question it belongs to. */
    var typing by mutableStateOf<Pair<Asks, String>?>(null)
}

private data class Said(val key: String, val words: String, val isHers: Boolean, val asks: Asks? = null)

/** Getting to know somebody is a short talk: she asks, you answer, and an answer can be taken back by pressing it. */
@Composable
internal fun Meeting(stranger: Stranger?, people: PeopleState, now: Long, vm: KinViewModel, room: PeopleRoom) {
    val scope = rememberCoroutineScope()
    val name = "meeting ${stranger?.ref?.raw.orEmpty()}"
    val talk = room.begun(name) { Talk(stranger) }
    val at = talk.at
    val answers = talk.answers
    var isSending by remember(stranger) { mutableStateOf(false) }

    fun send(called: String, ask: (onKept: () -> Unit) -> Job?) {
        var isKept = false
        val job = ask { isKept = true } ?: return
        isSending = true
        scope.launch {
            job.join()
            isSending = false
            if (!isKept) return@launch
            room.finished(name)
            val known = vm.state.value.people
            val met = if (answers.isGroup) known.groups.lastOrNull { it.name == called }?.ref else known.people.lastOrNull { it.name == called }?.ref
            if (met != null) room.open(Guest.Somebody(met)) else room.close()
        }
    }
    fun finish(first: Boolean) {
        val address = if (stranger != null) stranger.address else answers.app?.takeIf { it != Nowhere && answers.account.isNotBlank() }?.let { mapOf(it to answers.account) }
        send(answers.name) { onKept ->
            if (answers.isGroup) vm.people.addGroup(GroupChange(answers.name, first, address), onKept)
            else vm.people.addPerson(PersonChange(answers.name, mayReachOut = first, accounts = address), onKept)
        }
    }
    fun bind(person: Person) {
        val address = stranger?.address ?: return
        send(person.name) { onKept -> vm.people.changePerson(person, PersonChange(accounts = address), onKept) }
    }

    val said = remember(stranger, at, answers, now) { talkSoFar(stranger, at, answers, now) }
    LivingRows(said, { it.key }, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) { line ->
        if (line.isHers) Words(line.words, Modifier.padding(end = 40.dp, top = 6.dp, bottom = 6.dp), type.voiceM.copy(fontSize = type.voiceM.fontSize * 1.09f))
        else YourAnswer(line.words) { if (!isSending) talk.at = line.asks ?: at }
    }
    Box(Modifier.padding(top = 10.dp, end = 6.dp, bottom = 4.dp)) {
        key(at) {
            Reply(talk, stranger, people, isSending, { next, to -> talk.answers = next; talk.at = to }, ::bind, ::finish)
        }
    }
    if (stranger == null && at != Asks.NAME) LivingGlassButton("取消", {
        room.close()
        room.finished(name)
    }, Modifier.padding(top = 6.dp), GlassButtonStyle.BARE)
}

/** Where they wrote from, as the book of people keeps it. */
private val Stranger.address: Map<String, String>? get() = appRef?.let { mapOf(it.raw to ref.raw) }

private fun orderOf(stranger: Stranger?, answers: Answers): List<Asks> = when {
    stranger != null -> if (stranger.isGroup) listOf(Asks.NAME, Asks.FIRST) else listOf(Asks.WHO, Asks.NAME, Asks.FIRST)
    answers.app == Nowhere -> listOf(Asks.NAME, Asks.WHERE, Asks.FIRST)
    else -> listOf(Asks.NAME, Asks.WHERE, Asks.ACCOUNT, Asks.FIRST)
}

/** What has been said until now; the last question is still open. */
private fun talkSoFar(stranger: Stranger?, at: Asks, answers: Answers, now: Long): List<Said> = buildList {
    val order = orderOf(stranger, answers)
    val group = answers.isGroup
    if (stranger != null) {
        val day = stranger.at?.let { Words.sayDay(dayOf(it), dayOf(now)) }.orEmpty()
        val place = stranger.app ?: "别处"
        val seen = if (group) Words.beside(day, "有个群在", place, "里说话") else Words.beside(day, "有人在", place, "里找我") + stranger.name?.let { "，叫「$it」" }.orEmpty()
        add(Said("seen", "$seen。", true))
    }
    for (asks in order.take(order.indexOf(at) + 1)) {
        add(Said("$asks?", when (asks) {
            Asks.WHO -> "是谁？"
            Asks.NAME -> if (stranger == null) "想让我认识谁？" else if (group) "这是哪个群？" else "怎么称呼？"
            Asks.WHERE -> Words.beside("在哪儿能找到", answers.name) + "？"
            Asks.ACCOUNT -> if (group) Words.beside("这个群在", answers.place, "里的编号是什么？") else Words.beside("在", answers.place, "上的账号是什么？")
            Asks.FIRST -> if (group) "没人叫我的时候，我也可以插句话吗？" else Words.beside("我可以先开口找", answers.name, "说话吗？")
        }, true))
        if (asks != at) add(Said("$asks!", when (asks) {
            Asks.WHO -> "添加联系人"
            Asks.NAME -> answers.name
            Asks.WHERE -> answers.place ?: "先不说"
            else -> answers.account.ifBlank { "先不说" }
        }, false, asks))
    }
}

@Composable
private fun YourAnswer(words: String, onBack: () -> Unit) {
    val colors = glassColors
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), Arrangement.End) {
        Box(Modifier.glassKey(colors, 20.dp).glassClickable(20.dp, onClick = onBack).heightIn(min = 44.dp).padding(horizontal = 18.dp, vertical = 9.dp), Alignment.Center) { Words(words) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reply(
    talk: Talk, stranger: Stranger?, people: PeopleState, isSending: Boolean, onAnswer: (Answers, Asks) -> Unit, onBind: (Person) -> Unit, onFinish: (Boolean) -> Unit,
) {
    val menus = LocalMenus.current
    val answers = talk.answers
    @Composable
    fun Choices(content: @Composable () -> Unit) = FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) { content() }
    when (talk.at) {
        Asks.WHO -> Choices {
            LivingGlassButton("添加联系人", { onAnswer(answers, Asks.NAME) }, enabled = !isSending)
            val known = { people.people.map { one -> MenuItem(if (one.isYou) "${one.name}，就是我" else one.name) { onBind(one) } } }
            LivingGlassButton("认识的人", { menus.open("是谁", known()) }, enabled = !isSending)
        }
        Asks.NAME -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Say(talk, answers.name.ifEmpty { stranger?.name.orEmpty() }, if (answers.isGroup) "群聊名称" else "姓名") {
                onAnswer(answers.copy(name = it), if (stranger == null) Asks.WHERE else Asks.FIRST)
            }
            if (stranger == null) LivingGlassSegmented(
                listOf("个人", "群聊"), if (answers.isGroup) 1 else 0, { talk.answers = answers.copy(isGroup = it == 1) }, Modifier.fillMaxWidth(0.62f),
            )
        }
        Asks.WHERE -> Choices {
            for ((key, app) in Apps) LivingGlassButton(app, { onAnswer(answers.copy(app = key, account = if (answers.app == key) answers.account else ""), Asks.ACCOUNT) })
            LivingGlassButton("先不说", { onAnswer(answers.copy(app = Nowhere, account = ""), Asks.FIRST) }, style = GlassButtonStyle.BARE)
        }
        Asks.ACCOUNT -> Say(talk, answers.account, if (answers.isGroup) "群聊编号" else "账号") { onAnswer(answers.copy(account = it), Asks.FIRST) }
        Asks.FIRST -> Choices {
            LivingGlassButton("可以", { onFinish(true) }, enabled = !isSending)
            LivingGlassButton(if (answers.isGroup) "仅被提及时回复" else "仅回复对方", { onFinish(false) }, enabled = !isSending)
        }
    }
}

/** One line to answer with. */
@Composable
private fun Say(talk: Talk, start: String, hint: String, onSay: (String) -> Unit) {
    val asks = remember { talk.at }
    val words = talk.typing?.takeIf { it.first == asks }?.second ?: start
    val focus = remember { FocusRequester() }
    // The page it stands on is still on its way in, and the keyboard would push it.
    LaunchedEffect(Unit) {
        delay(320)
        focus.requestFocus()
    }
    fun say() {
        if (words.isBlank()) return
        talk.typing = null
        onSay(words.trim())
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        OneLine(words, hint, { talk.typing = asks to it }, ::say, Modifier.weight(1f).focusRequester(focus), most = 60)
        RoundKey(GlassIcons.Send, "发送", ::say, isEnabled = words.isNotBlank())
    }
}
