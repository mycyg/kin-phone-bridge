package dev.kinbridge.ui.screens.dialogue

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import dev.kinbridge.ui.ChatTurnUi
import dev.kinbridge.ui.DialogueDetent
import dev.kinbridge.ui.DialogueState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Memory
import dev.kinbridge.ui.Recalled
import dev.kinbridge.ui.RecalledMemory
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.SaidAct
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassHaptics
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.ToastHostState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** So long, in ms, a menu takes to leave. */
private const val MenuGoes = 260L

/** So long nobody waits for her memories. */
private const val Patience = 15_000L

/** What one does in the conversation, and what of it shows only here: what is lit, what she keeps, what is being read out. */
@Stable
internal class Talk(
    private val vm: KinViewModel, private val scope: CoroutineScope, private val context: Context, private val notices: ToastHostState,
    private val haptics: LivingGlassHaptics, private val letter: Letter, private val flight: Flight, private val ear: Ear,
) : TurnDeeds, MemoryDeeds {
    private val now: DialogueState get() = vm.state.value.dialogue

    private val kept = mutableStateListOf<String>()
    private val hushed = mutableStateListOf<String>()

    /** The turn whose memories are looked for, or shown. */
    private var asked by mutableStateOf<String?>(null)
    private var isAsking by mutableStateOf(false)
    private var isBare by mutableStateOf(false)
    private var read by mutableStateOf<String?>(null)

    /** The question after which you stopped her. */
    private var cut by mutableStateOf<String?>(null)
    var opinion by mutableStateOf<kotlinx.serialization.json.JsonObject?>(null)
    var small by mutableStateOf<Small?>(null)

    // What one says

    /** Whatever one would do next with the one round key. */
    fun next(talk: DialogueState): Next = when {
        ear.hearing != null || !letter.isEmpty || !letter.isWhisper && vm.chatFiles.ready.isNotEmpty() -> Next.SEND
        isAnswering(talk) || talk.speech != null -> Next.STOP
        // Off the record there is no way to speak: the key waits for words.
        letter.isWhisper -> Next.SEND
        else -> Next.SPEAK
    }

    fun isAnswering(talk: DialogueState) = if (talk.shutterActive) talk.shutterSending else talk.sending

    fun press(next: Next) {
        when {
            ear.hearing != null -> ear.finish(::send)
            next == Next.SEND -> send()
            next == Next.STOP -> stop()
            else -> {
                haptics.heavyClick()
                ear.begin()
            }
        }
    }

    fun send() {
        val along = letter.carries
        if (!letter.isWhisper && vm.chatFiles.blocked) return
        val words = letter.words.ifEmpty { along?.alone ?: if (!letter.isWhisper && vm.chatFiles.ready.isNotEmpty()) "" else return }
        if (isAnswering(now)) {
            // Speaking up while she writes: she stops and listens. Until then the words stay in the field.
            if (letter.isWhisper) vm.abortChat() else return sendOnceSheHasStopped()
        }
        haptics.click()
        val files = if (letter.isWhisper) emptyList() else vm.chatFiles.ready.map { attachmentLabel(it.type == "image") }
        flight.begin(bubbleWords(files, words), letter.start)
        if (letter.isWhisper) vm.sendWhisper(words)
        else {
            vm.sendMessage(together(along, words), along?.answers, attachDraft = true)
            cut = null
            putOut()
        }
        letter.clear()
        if (now.detent == DialogueDetent.PEEK) vm.setDetent(DialogueDetent.HALF)
    }

    private fun sendOnceSheHasStopped() {
        if (letter.isWaiting) return
        letter.isWaiting = true
        vm.abortChat()
        scope.launch {
            val hasStopped = withTimeoutOrNull(20_000) { vm.state.first { !it.dialogue.sending } } != null
            letter.isWaiting = false
            if (hasStopped) send() else notices.show("她还没停下来，过一会儿再发")
        }
    }

    private fun stop() {
        haptics.click()
        if (now.speech != null) return vm.clearSpeech()
        if (now.shutterActive) return vm.abortChat()
        cut = now.messages.lastOrNull { it.role == "user" }?.id
        vm.abortChat()
    }

    override fun goOn() {
        cut = null
        vm.sendMessage("接着说")
    }

    // What shows beside a turn

    fun sideOf(row: TalkRow.Said, talk: DialogueState): HerSide {
        val id = row.turn?.id
        val isKept = id != null && id in kept
        if (row !is TalkRow.Hers) return if (isKept) Kept else Plain
        val isAsked = asked != null && asked == row.key
        val isRead = read != null && read == row.key
        val isCut = cut != null && row.key == "$cut/0" && !talk.sending
        if (!isAsked && !isRead && !isCut) return if (isKept) Kept else Plain
        val found = talk.recalled?.takeIf { isAsked && !isAsking }
        val lit = found?.litIn(row.turn?.text.orEmpty(), row.words).orEmpty()
        val rest = found?.restOf(lit)?.size ?: 0
        return HerSide(
            lit, open = (small as? Small.Source)?.memories?.singleOrNull(), isAsked = isAsked && isAsking,
            rest = if (rest == 0) null else (if (lit.isEmpty()) "想起了" else "还想起了") + Words.howMany(rest, "件事"),
            isBare = isBare && isAsked, isKept, isCut, reads = if (!isRead) null else if (talk.speech != null) "在念" else "马上念",
        )
    }

    private fun Recalled.restOf(lit: List<Lit>) = memories.filter { one -> !one.leftOut && lit.none { it.memory == one.memory.ref } }

    // The menu of a turn

    override fun menuOf(row: TalkRow.Said): List<MenuItem> {
        val copy = MenuItem("复制", GlassIcons.Copy) { copy(row.words) }
        val turn = row.turn?.takeUnless { row.isWhisper } ?: return if (row.words.isEmpty()) emptyList() else listOf(copy)
        if (row is TalkRow.Mine && row.way == Way.LOST) return listOf(MenuItem("再试一次", GlassIcons.Refresh) { again(row) }, copy)
        if (turn.status != "CONFIRMED") return listOf(copy)
        val isHers = row is TalkRow.Hers
        val isLit = asked == row.key && !isAsking
        return listOfNotNull(
            MenuItem("回这句", GlassIcons.Reply) { answer(turn, row.words) }.takeIf { isHers },
            copy,
            turn.selections(now.session?.raw).takeIf { it.isNotEmpty() && cut?.let { key -> row.key == "$key/0" } != true }?.let { choices ->
                if (choices.size == 1) MenuItem("听听别人怎么说") { opinion = choices.first() }
                else MenuItem("听听别人怎么说", within = choices.mapIndexed { i, selection ->
                    MenuItem("第${i + 1}段") { opinion = selection }
                })
            },
            MenuItem("念给我听", GlassIcons.Phones) { readOut(row) }.takeIf { isHers },
            MenuItem("她想起了什么", GlassIcons.Earlier, isChosen = isLit, opensGroup = true) { if (isLit) putOut() else lightUp(row, turn) }.takeIf { isHers },
            MenuItem("这句的记忆", GlassIcons.Keep, within = listOfNotNull(
                MenuItem("记住这句", GlassIcons.Keep, opensGroup = true) { remember(turn, SaidAct.TREASURE) }.takeIf { turn.id !in kept },
                (turn.id in hushed).let { MenuItem(if (it) "可以再提" else "别再提", GlassIcons.Mist) { remember(turn, if (it) SaidAct.UNHUSH else SaidAct.HUSH) } },
                MenuItem(if (isHers) "记错了" else "说错了", GlassIcons.Pencil) { small = Small.Wrong(row, placeOf(row)) },
                MenuItem("忘掉这句", GlassIcons.Trash, isDanger = true) { forget(turn) },
            )),
        )
    }

    /** Where the turn stands whose menu is open; the list knows. */
    var placeOf: (TalkRow.Said) -> Rect = { Rect(Offset.Zero, 0f) }

    private fun copy(words: String) {
        val board = context.getSystemService(ClipboardManager::class.java)
        board?.setPrimaryClip(ClipData.newPlainText("Kin", words))
        notices.show(if (board == null) "没复制上，再试一次" else "复制好了")
    }

    private fun answer(turn: ChatTurnUi, words: String) = bring(anAnswer(turn, words))

    /** Something goes along with the next words. */
    fun bring(what: Along) {
        letter.along = what
        if (now.detent == DialogueDetent.PEEK) vm.setDetent(DialogueDetent.HALF)
        scope.launch {
            delay(MenuGoes)
            runCatching { letter.focus.requestFocus() }
        }
    }

    private fun remember(turn: ChatTurnUi, act: SaidAct) {
        // The menu it was chosen in goes first, as it was.
        val menu = scope.launch { delay(MenuGoes) }
        vm.talk.remember(turn, act) {
            scope.launch {
                menu.join()
                when (act) {
                    SaidAct.TREASURE -> if (turn.id !in kept) kept += turn.id
                    SaidAct.HUSH -> if (turn.id !in hushed) hushed += turn.id
                    else -> hushed -= turn.id
                }
            }
        }
    }

    private fun forget(turn: ChatTurnUi) {
        kept -= turn.id
        putOut()
        vm.talk.forget(turn)
    }

    private fun readOut(row: TalkRow.Said) {
        read = row.key
        scope.launch {
            vm.speak(spoken(row.words)).join()
            if (now.speech == null) read = null
        }
    }

    fun hasRead() {
        read = null
        vm.clearSpeech()
    }

    // What came from a memory

    private fun lightUp(row: TalkRow.Said, turn: ChatTurnUi) {
        putOut()
        asked = row.key
        isAsking = true
        vm.talk.recalled(turn)
        scope.launch {
            val found = withTimeoutOrNull(Patience) { vm.state.first { it.dialogue.recalled != null || it.error != null || asked != row.key } }?.dialogue?.recalled
            if (asked != row.key) return@launch
            isAsking = false
            if (found == null) return@launch putOut()
            if (found.memories.isNotEmpty()) return@launch
            isBare = true
            delay(4_600)
            if (asked == row.key) putOut()
        }
    }

    /** The lights go out. */
    fun putOut() {
        asked = null
        isAsking = false
        isBare = false
        small = null
        if (now.recalled != null) vm.closeProvenance()
    }

    override fun openLit(lit: Lit, at: Rect) {
        haptics.tick()
        small = Small.Source(listOf(lit.memory), at)
    }

    override fun openRest(row: TalkRow.Hers, at: Rect) {
        val found = now.recalled ?: return
        val rest = found.restOf(found.litIn(row.turn?.text.orEmpty(), row.words))
        small = Small.Source(rest.map { it.memory.ref }, at)
    }

    override fun correct(memory: Memory, text: String, onDone: () -> Unit) {
        vm.memories.correct(memory, text) { small = null }
        onDone()
    }

    override fun leaveOut(one: RecalledMemory) {
        small = null
        vm.talk.leaveOut(one)
        if (!one.leftOut) notices.offer("这次先不提了") { vm.talk.leaveOut(one, out = false) } else notices.show("这次又可以提了")
    }

    override fun hush(one: RecalledMemory) {
        small = null
        val isQuiet = one.memory.quiet
        vm.memories.hush(one.memory, !isQuiet)
        if (!isQuiet) notices.offer("不再提了") { vm.memories.hush(one.memory, false) } else notices.show("又可以提了")
    }

    override fun forget(one: RecalledMemory) {
        small = null
        vm.memories.forget(one.memory)
    }

    override fun correct(row: TalkRow.Said, text: String, onDone: () -> Unit) {
        val turn = row.turn ?: return
        vm.talk.correct(turn, text, onDone)
    }

    // When something did not come through

    override fun again(row: TalkRow.Mine) {
        haptics.click()
        row.turn?.requestId?.let(vm::retryOutbox)
    }

    override fun fetchRest() {
        haptics.click()
        vm.refresh()
    }

    private companion object {
        val Plain = HerSide()
        val Kept = HerSide(isKept = true)
    }
}
