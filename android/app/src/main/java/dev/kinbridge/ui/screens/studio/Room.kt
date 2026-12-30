package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.FilePreviewUi
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Question
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Room
import dev.kinbridge.ui.RoomEvent
import dev.kinbridge.ui.Seat
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.everyone
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.rememberUnfold
import dev.kinbridge.ui.kinHelper
import dev.kinbridge.ui.screens.Notices
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.word
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A phone on its side has no height for one thing above the other. */
@Composable
internal fun isOnItsSide(): Boolean = LocalConfiguration.current.let { it.screenHeightDp < 480 && it.screenWidthDp > 600 }

/** How far above the dock the room ends. */
internal val AboveTheDock = 8.dp

/** One task from the inside: who works on it, what was said, what waits for a word, and the field to say something oneself. */
@Composable
internal fun RoomPane(
    task: WorkTask, room: Room?, link: LinkState, conflict: String?, preview: FilePreviewUi?, isLoadingOlder: Boolean, isWatching: Boolean, now: Long,
    vm: KinViewModel, desk: RoomDesk, deeds: TaskDeeds, onBack: () -> Unit, modifier: Modifier = Modifier,
) {
    val talk = desk.talkIn(task.ref)
    val space = LocalShellSpace.current
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val isTyping = keyboard > space.dockTop
    val isLying = isOnItsSide()
    val results = rememberUnfold()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var corner by rememberSaveable { mutableStateOf<Corner?>(null) }
    var fromKey by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf<Ref?>(null) }
    var file by remember { mutableStateOf<WorkFile?>(null) }
    val focus = LocalFocusManager.current
    // Without the keyboard nobody is writing.
    LaunchedEffect(isTyping) {
        if (isTyping) return@LaunchedEffect
        focus.clearFocus()
        if (talk.text.isBlank()) talk.isWhy = false
    }
    LaunchedEffect(task.ref, conflict) { desk.takeUp(task.ref) }

    val asks = remember(task.approvals, task.questions, link) { task.approvals.map { Asked.Nod(it, it.unseen(link)) } + task.questions.map(Asked::Word) }
    var turn by remember(task.ref) { mutableIntStateOf(0) }
    val asked = asks.getOrNull(turn.coerceAtMost((asks.size - 1).coerceAtLeast(0)))
    val question = (asked as? Asked.Word)?.question
    val menuOf = messageMenu(task, talk, desk) { run -> fromKey = false; original = run; corner = Corner.WORDS }

    val seatsMenu = { seat: Seat ->
        seatMenu(
            task, seat, now, vm.state.value.work.crew?.veiled, { talk.address(seat.helper.ref.takeUnless { seat.leads }) }, { deeds.setTier(task, seat, it) }, deeds::veil,
            { seat.busy?.let { desk.halt(task, it) } },
        ) {
            talk.address(null)
            desk.write(task.ref, "这件事先不用 ${seat.helper.name} 了。")
        }
    }
    val card: @Composable (Asked) -> Unit = { one ->
        val by = (one as? Asked.Nod)?.approval?.by
        AskCard(
            one, task.seats.find { it.helper.ref == by?.ref }?.quota?.left, asks.size - 1,
            { verdict -> (one as? Asked.Nod)?.let { desk.answer(it.approval, verdict) } },
            { (one as? Asked.Nod)?.let { desk.answer(it.approval, Verdict.NO) }; talk.explain(by?.ref?.takeUnless { desk.needsNod(task, it) || !task.together }) },
            { choice -> (one as? Asked.Word)?.question?.let { desk.reply(it, choice, it.asksFor?.takeIf { tier -> choice == "可以，${tier.word}吧" }) } },
            { turn = (turn + 1) % asks.size.coerceAtLeast(1) },
        )
    }
    // A question that is asked in private can still be answered; nothing else leaves from there.
    val foot: @Composable () -> Unit = { if (!task.confidential || question != null) RoomFoot(task, talk, question, conflict, desk) { scope.launch { list.animateScrollToItem(0) } } }

    Column(
        modifier.fillMaxSize().padding(bottom = (keyboard + 8.dp).coerceAtLeast(space.dockTop + AboveTheDock)).panel(30.dp)
            .pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }.semantics { paneTitle = task.title },
    ) {
        if (!isLying || !isTyping) RoomHead(
            task, results, deeds.renaming == task.ref, onBack, { fromKey = true; corner = Corner.FILES },
            { name -> deeds.renaming = null; if (name != null) deeds.rename(task, name) }, if (isLying && !task.confidential) ({ LineupInShort(task, now, seatsMenu) }) else null,
        ) { deeds.of(task, roomMenu(task, room) { fromKey = false; corner = it } + deeds.watch(isWatching), onAway = onBack) }
        if (task.confidential) PrivateLine()
        else if (!isLying) Grows(!isTyping && task.seats.size > 1) { Lineup(task, now, seatsMenu, Modifier.padding(bottom = 4.dp)) }
        RoomLight(task.measure?.takeIf { it < 1f && !isCounted(task) })
        val story: @Composable ColumnScope.() -> Unit = { Conversation(task, room, talk, link, isLoadingOlder, now, list, desk, deeds, menuOf, { file = it }, Modifier.weight(1f)) }
        if (isLying) Row(Modifier.weight(1f)) {
            Column(Modifier.weight(1f)) {
                story()
                foot()
            }
            AskBeside(asked, card)
        } else {
            story()
            AskPlace(asked, Modifier.padding(horizontal = 8.dp)) { one -> Box(Modifier.padding(bottom = 10.dp)) { card(one) } }
            foot()
        }
    }

    corner?.let { ResultsSheet(task, room, it, original, results.takeIf { fromKey }, vm, deeds, { file = it }) { corner = null; original = null } }
    file?.let { one -> OpenFile(one, preview, { desk.read(task, one) }) { file = null; desk.closeFile() } }
}

/** On its side a phone has no height for a card above the field: it stands beside the talk. */
@Composable
private fun RowScope.AskBeside(asked: Asked?, card: @Composable (Asked) -> Unit) {
    val last = remember { arrayOfNulls<Asked>(1) }
    if (asked != null) last[0] = asked
    AnimatedVisibility(asked != null, Modifier.weight(0.9f), enter = fadeIn(LivingMotion.hush()), exit = fadeOut(LivingMotion.hush())) {
        Column(Modifier.fillMaxHeight().padding(top = 4.dp, end = 8.dp, bottom = 8.dp), Arrangement.Bottom) {
            (asked ?: last[0])?.let { card(it) }
        }
    }
}

/** The field, with what has to be known before its words go. */
@Composable
private fun RoomFoot(task: WorkTask, talk: RoomTalk, question: Question?, conflict: String?, desk: RoomDesk, onSaid: () -> Unit) {
    val text = talk.text
    val voice = Addressed(task, talk, question.takeIf { conflict == null }, desk)
    fun send(nod: Boolean) {
        if (voice.missingRecipient) return
        if (voice.send(text, nod)) onSaid()
    }
    val before = when {
        text.isBlank() -> null
        voice.missingRecipient -> Before("原来的收件人不在了", "改发给 Kin") { talk.address(null) }
        voice.needsNod -> Before("${voice.to.name} 动手前都先问你，发给它就是答应它做这一次", "答应，发给它") { send(nod = true) }
        conflict != null -> Before("刚刚有变动，这句没发出去", "再发一次") { send(nod = false) }
        else -> null
    }
    Composer(
        voice.to, task.seats.find { it.helper.ref == voice.to.ref }?.quota?.left, text, voice.hint, talk.calls, before,
        { if (task.confidential) emptyList() else peopleMenu(task, talk.to) { talk.address(it) } },
        { desk.write(task.ref, it) }, { if (!voice.needsNod) send(nod = false) }, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
    )
}

/** Whom the field speaks to and what becomes of its words. */
private class Addressed(private val task: WorkTask, private val talk: RoomTalk, question: Question?, private val desk: RoomDesk) {
    private val chosen = if (talk.to == everyone.ref) everyone.takeIf { task.isACircle } else task.seats.find { it.helper.ref == talk.to }?.helper
    val missingRecipient = !task.confidential && talk.to != null && chosen == null
    /** While a question stands there the words are its answer, unless somebody else was chosen. */
    private val answers = question?.takeIf { task.confidential || !talk.isWhy && (chosen == null || chosen.ref == it.by.ref) }
    private val alone = if (task.seats.none { it.leads }) task.helpers.singleOrNull() else null
    val to = answers?.by ?: chosen ?: alone ?: kinHelper
    val needsNod = answers == null && !talk.isWhy && chosen != null && desk.needsNod(task, chosen.ref)
    val hint = when {
        talk.isWhy && !task.confidential -> "说说为什么不行"
        answers != null -> if (choicesIn(answers.text).isEmpty() && answers.asksFor == null) Words.beside("回答", answers.by.name) else "或者用你自己的话说"
        chosen != null -> Words.beside("对", chosen.name, "说")
        task.running -> "说说你的想法"
        else -> "还想要点什么"
    }

    fun send(text: String, nod: Boolean): Boolean {
        val said = text.trim().ifEmpty { return false }
        if (answers != null) desk.reply(answers, said) else desk.say(task, said, chosen?.ref, nod)
        return true
    }
}

@Composable
private fun Conversation(
    task: WorkTask, room: Room?, talk: RoomTalk, link: LinkState, isLoadingOlder: Boolean, now: Long, list: LazyListState, desk: RoomDesk, deeds: TaskDeeds,
    menuOf: (RoomEvent) -> List<MenuItem>, onOpen: (WorkFile) -> Unit, modifier: Modifier,
) {
    val parts by remember(room, task, talk) { derivedStateOf { tell(room, task, talk.echoes.toList(), now) } }
    val quotas = remember(task.seats) { task.seats.mapNotNull { seat -> seat.quota?.let { seat.helper.ref.raw to it } }.toMap() }
    val isRead = room != null && (room.generation != null || room.events.isNotEmpty())
    var isLate by remember(task.ref) { mutableStateOf(false) }
    LaunchedEffect(isRead, link) {
        // Without a way to her there is little to wait for: what was read before comes at once.
        if (!isRead) delay(if (link == LinkState.ONLINE) 9_000 else 1_200)
        isLate = !isRead
    }
    val reading = if (isRead) (if (task.confidential) Reading.NOT_FOR_HERE else Reading.THERE) else if (isLate) Reading.LATE else Reading.COMING
    val feed = remember(task, talk, desk, menuOf) {
        FeedDeeds(
            onOpen, menuOf,
            { busy -> if (busy.run == null) emptyList() else listOf(MenuItem("停下手上的事", GlassIcons.Pause, "别人接着做", isDanger = true) { desk.halt(task, busy) }) },
            { echo -> listOf(MenuItem("改一改再说", GlassIcons.Pencil) { talk.address(echo.to?.ref); desk.write(task.ref, echo.text) }) },
            { batch -> desk.unseal(task, batch) }, { talk.explain(null) }, desk::older, deeds::refresh,
        )
    }
    Feed(
        // It comes as a whole: nothing that is known already stands there first and has to make room.
        if (reading == Reading.COMING) emptyList() else parts, reading, talk, quotas, "连上就送过去".takeIf { link != LinkState.ONLINE }, isLoadingOlder, room?.hasOlder == true, feed, list, modifier,
    )
}

/** What only the room can do, at the head of its menu. */
private fun roomMenu(task: WorkTask, room: Room?, onOpen: (Corner) -> Unit): List<MenuItem> = if (task.confidential) emptyList() else buildList {
    add(MenuItem("结果", GlassIcons.File, task.files.size.takeIf { it > 0 }?.let { Words.howMany(it, "个文件") }) { onOpen(Corner.FILES) })
    if (room?.checkpoints?.isNotEmpty() == true) add(MenuItem("走过的路", GlassIcons.Earlier) { onOpen(Corner.TRAIL) })
    if (task.running || room?.goal != null) add(MenuItem("一直做到……", GlassIcons.Moment, room?.goal?.let(Words::goalSays)) { onOpen(Corner.GOAL) })
    if (room?.recipes?.isNotEmpty() == true) add(MenuItem("存成做法", GlassIcons.Keep) { onOpen(Corner.RECIPES) })
    if (task.rules.isNotEmpty()) add(MenuItem("放行过的命令", GlassIcons.Shield, Words.howMany(task.rules.size, "条")) { onOpen(Corner.RULES) })
}

/** What can be done with something that was said. */
@Composable
private fun messageMenu(task: WorkTask, talk: RoomTalk, desk: RoomDesk, onOriginal: (Ref) -> Unit): (RoomEvent) -> List<MenuItem> {
    val clipboard = LocalClipboardManager.current
    val notices = Notices.current
    return remember(task, talk, desk, clipboard, notices) {
        { event ->
            val text = event.text.orEmpty()
            buildList {
                val by = event.by
                if (event.byYou) add(MenuItem("改一改再说", GlassIcons.Pencil) { talk.address(event.to?.ref); desk.write(task.ref, text) })
                else if (by != null && !task.confidential && (by.isKin || task.together)) add(MenuItem(Words.beside("回", by.name), GlassIcons.Reply) { talk.address(by.ref.takeUnless { by.isKin }) })
                if (text.isNotEmpty()) add(MenuItem("复制", GlassIcons.Copy) {
                    clipboard.setText(AnnotatedString(text))
                    notices.show("复制好了")
                })
                event.run?.takeIf { !event.byYou && !task.confidential }?.let { run -> add(MenuItem("看原话", GlassIcons.File, "当时写下的全部") { onOriginal(run) }) }
            }
        }
    }
}
