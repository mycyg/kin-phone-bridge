package dev.kinbridge.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.DialogueDetent
import dev.kinbridge.ui.DialogueState
import dev.kinbridge.ui.KinTab
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.glass.LocalShellState
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.dialogue.*
import dev.kinbridge.ui.screens.dialogue.aThought
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The conversation: one pane that stands as a field on Presence, opens over half the page and over all of it.
 *
 * @param onFind opens the search over everything; without it the menu of the field does not offer it.
 */
@Composable
internal fun DialogueSheet(state: KinUiState, vm: KinViewModel, chrome: State<Float>, onFind: (() -> Unit)? = null) {
    val talk = state.dialogue
    val list = rememberLazyListState()
    val stage = rememberStage(vm, list)
    val (reach, ground) = stage
    val doing = stage.doing
    val isOpen = talk.detent != DialogueDetent.PEEK
    val isAloud = stage.ear.phase != null
    // Closed it is only there on Presence.
    val isAtHome = state.selectedTab == KinTab.PRESENCE
    val field = animateFloatAsState(if (isAtHome || isOpen) 1f else 0f, tween(if (isAtHome) 240 else 90), label = "field")
    val aloud = animateFloatAsState(if (isAloud) 1f else 0f, tween(if (isAloud) 460 else 240), label = "aloud")
    val strength = remember(reach) { { chrome.value * max(field.value, min(1f, reach.open * 8f)) * (1f - aloud.value) } }

    KeepsUp(state, vm, stage, aloud)
    GoesBack(talk, vm, stage)
    val isRaised by remember(reach) { derivedStateOf { reach.open > 0f } }
    if (isOpen || isRaised) Spacer(Modifier.fillMaxSize().pointerInput(stage) { detectTapGestures { stage.down() } }.clearAndSetSemantics { })
    Conversation(state, vm, stage, list, strength, onFind)
    val showsAloud by remember { derivedStateOf { aloud.value > 0.01f } }
    if (isAloud || showsAloud) AloudLayer(stage.ear, isAtHome, { aloud.value }, stage.ear::end)
    doing.opinion?.let { selection ->
        Opinions(vm, selection, state.work.crew) { doing.opinion = null }
    }
    SmallPane(doing.small, talk.recalled?.memories.orEmpty(), doing) { doing.small = null }
    val notices = Notices.current
    Speech(talk.speech, doing::hasRead) { notices.show("没放出声音，再试一次") }
}

/** Everything of the conversation that lasts longer than one picture of it. */
private class Stage(
    val reach: Reach, val ground: Ground, val letter: Letter, val flight: Flight, val mist: Mist, val ear: Ear, val doing: Talk,
    val whispers: Whispers, val seen: Seen, val sayings: Sayings, val down: () -> Unit,
) {
    operator fun component1() = reach
    operator fun component2() = ground
}

@Composable
private fun rememberStage(vm: KinViewModel, list: LazyListState): Stage {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    val shell = LocalShellSpace.current
    val keyboard = WindowInsets.ime
    val notices = Notices.current
    val haptics = rememberLivingGlassHaptics()
    val focus = LocalFocusManager.current
    val isReduced = LocalReducedMotion.current
    val permissions = Permissions.current
    val letter = rememberLetter()
    val reach = remember(list) { Reach(scope, list) }
    val ground = remember(reach, density, keyboard, shell) { Ground(reach, density, keyboard, shell) }
    val flight = remember { Flight() }
    val ear = remember(vm) { Ear(voiceOf(vm), scope) { context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED } }
    val doing = remember(vm) { Talk(vm, scope, context, notices, haptics, letter, flight, ear) }
    val mist = remember { Mist() }
    val whispers = remember { Whispers() }
    val seen = remember { Seen() }
    val sayings = remember { Sayings() }
    fun land(at: DialogueDetent) {
        // Below the whole screen there is no room for a keyboard.
        if (at != DialogueDetent.FULL) focus.clearFocus()
        vm.setDetent(at)
        if (at == DialogueDetent.PEEK) {
            doing.putOut()
            // What was whispered does not wait behind a closed pane.
            if (vm.state.value.dialogue.shutterActive) vm.closeShutter()
        }
    }
    SideEffect {
        reach.isReduced = isReduced
        flight.isReduced = isReduced
        reach.density = density.density
        reach.onLand = {
            haptics.tick()
            land(it)
        }
        ear.askForMicrophone = permissions.microphone
        ear.onHeard = letter::add
        ear.onTrouble = { notices.show(it) }
    }
    return remember(reach, ground, vm) { Stage(reach, ground, letter, flight, mist, ear, doing, whispers, seen, sayings) { land(DialogueDetent.PEEK) } }
}

/** The pane follows what the rest of the app wants of it, and tells the page how far it has come. */
@Composable
private fun KeepsUp(state: KinUiState, vm: KinViewModel, stage: Stage, aloud: State<Float>) {
    val talk = state.dialogue
    val (reach, ground) = stage
    val shell = LocalShellState.current
    val density = LocalDensity.current.density
    val isReduced = LocalReducedMotion.current
    val focus = LocalFocusManager.current
    LaunchedEffect(talk.detent, reach) {
        if (reach.detent != talk.detent) reach.go(talk.detent)
        if (talk.detent == DialogueDetent.PEEK) focus.clearFocus()
    }
    LaunchedEffect(reach, shell) { snapshotFlow { max(min(1f, reach.open * 2.4f), aloud.value) }.collect { shell.talk = it } }

    // The glass clouds over and clears again, whoever asked for it.
    LaunchedEffect(talk.shutterActive) {
        val isOn = talk.shutterActive
        if (isOn == stage.mist.isOn) return@LaunchedEffect
        val key = Offset(ground.right - (if (isOn) 72f else 132f) * density, ground.headTop + 39f * density)
        val now = System.currentTimeMillis()
        if (isOn) {
            stage.doing.putOut()
            stage.whispers.begin(now)
        } else {
            stage.letter.forgetWhisper()
            launch { stage.whispers.evaporate(now, isReduced) }
        }
        stage.letter.isWhisper = isOn
        stage.mist.drift(isOn, key, ground.pane, density, isReduced)
    }

    // What another page brings up waits in the field: sent as it is, or with a few words.
    LaunchedEffect(talk.broughtUp) {
        val what = talk.broughtUp ?: return@LaunchedEffect
        stage.letter.along = aThought(what)
        vm.taken()
    }

    LaunchedEffect(ground, stage.doing.small == null) { ground.keepStill(stage.doing.small != null) }
    LifecycleStartEffect(stage) {
        onStopOrDispose {
            // Without somebody looking there are no pictures to fade in: it goes at once.
            if (stage.ear.phase != null) stage.ear.end()
            stage.letter.forgetWhisper()
            stage.whispers.vanish(System.currentTimeMillis())
            stage.sayings.forget()
        }
    }
    // Above and below, for the clock and the keys of the phone.
    fun isPaleAt(y: Float) = reach.past > 0.9f && stage.mist.isPale(Offset(ground.screen.width / 2f, y))
    val isPaleAbove by remember(stage) { derivedStateOf { isPaleAt(0f) } }
    val isPaleBelow by remember(stage) { derivedStateOf { isPaleAt(ground.screen.height.toFloat()) } }
    if (isPaleAbove) InkOfTheSystem(isAbove = true)
    if (isPaleBelow) InkOfTheSystem(isAbove = false)

    // Somebody wants to talk aloud, from the dock, from her bead, or from the lock screen.
    LaunchedEffect(talk.voiceActive) { if (talk.voiceActive) stage.ear.begin() else stage.ear.isOver() }
    // The question of the system whether she may listen lies over the app for a while.
    val wasAway = remember { booleanArrayOf(false) }
    LifecycleResumeEffect(stage) {
        if (wasAway[0]) stage.ear.askedInVain()
        wasAway[0] = false
        onPauseOrDispose { wasAway[0] = true }
    }
    val notices = Notices.current
    // What was told once the pane was down has been seen as soon as it is up.
    val told = remember { longArrayOf(0) }
    LaunchedEffect(talk.detent == DialogueDetent.PEEK) {
        if (talk.detent != DialogueDetent.PEEK) notices.dismiss(told[0])
    }
    val wasAloud = remember { booleanArrayOf(false) }
    LaunchedEffect(stage.ear.phase == null) {
        val isOver = stage.ear.phase == null
        if (!isOver) focus.clearFocus()
        if (isOver && wasAloud[0] && stage.ear.yours.isNotEmpty() && talk.detent == DialogueDetent.PEEK) {
            told[0] = notices.offer("刚才说的都在对话里", "看看") { vm.setDetent(DialogueDetent.HALF) }
        }
        wasAloud[0] = !isOver
    }
    // She answers while the pane is down.
    val wasSending = remember { booleanArrayOf(false) }
    val latest by rememberUpdatedState(talk)
    LaunchedEffect(talk.sending) {
        val isOver = wasSending[0] && !talk.sending
        wasSending[0] = talk.sending
        // The answer is written down a moment after its last letter.
        if (!isOver || withTimeoutOrNull(2_500) { snapshotFlow { latest.messages.lastOrNull()?.role }.first { it == "assistant" } } == null) return@LaunchedEffect
        if (latest.detent == DialogueDetent.PEEK && stage.ear.phase == null) {
            told[0] = notices.offer("Kin 回你了", "看看") { vm.setDetent(DialogueDetent.HALF) }
        }
    }
    // What can go along with the words is read once, when there is somebody to take it.
    val hasAround = remember { booleanArrayOf(false) }
    LaunchedEffect(talk.detent, state.connectivity.linkState) {
        if (talk.detent == DialogueDetent.PEEK || state.connectivity.linkState != LinkState.ONLINE || hasAround[0]) return@LaunchedEffect
        delay(700)
        hasAround[0] = true
        vm.talk.readAround()
    }
}

/** The clock and the keys of the phone stand on pale glass as well; each changes its ink when the mist passes it. */
@Composable
private fun InkOfTheSystem(isAbove: Boolean) {
    val view = LocalView.current
    DisposableEffect(view) {
        val bars = view.context.window?.let { WindowCompat.getInsetsController(it, view) }
        fun write(isDark: Boolean) {
            if (isAbove) bars?.isAppearanceLightStatusBars = isDark else bars?.isAppearanceLightNavigationBars = isDark
        }
        write(isDark = true)
        onDispose { write(isDark = false) }
    }
}

private val Context.window: Window?
    get() = generateSequence(this) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { (it as? Activity)?.window }

/** Back closes what lies on top first; the pane itself goes with the finger. */
@Composable
private fun GoesBack(talk: DialogueState, vm: KinViewModel, stage: Stage) {
    val reach = stage.reach
    PredictiveBackHandler(talk.detent != DialogueDetent.PEEK) { steps ->
        try {
            steps.collect { reach.hint(it.progress) }
            stage.down()
        } catch (stays: CancellationException) {
            reach.go(reach.detent)
            throw stays
        }
    }
    BackHandler(talk.shutterActive) { vm.closeShutter() }
    BackHandler(stage.ear.hearing == Hearing.LISTENS) { stage.ear.drop() }
}

@Composable
private fun Conversation(
    state: KinUiState, vm: KinViewModel, stage: Stage, list: LazyListState, strength: () -> Float, onFind: (() -> Unit)?,
) {
    val talk = state.dialogue
    val (reach, ground) = stage
    val doing = stage.doing
    val letter = stage.letter
    val menus = LocalMenus.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val now by rememberUpdatedState(state)
    val zone = remember { ZoneId.systemDefault() }
    val date = LocalDate.now(zone)
    val today = remember(date) { date }
    val isOpen = talk.detent != DialogueDetent.PEEK

    val isReached = state.connectivity.linkState == LinkState.ONLINE || talk.streamingText.isNotEmpty()
    val said = remember(talk.messages, talk.sending, talk.doing, isReached) { rowsOf(talk, isReached, zone, stage.sayings::of) }
    val whispered = remember(talk.shutterMessages, talk.shutterStreaming, talk.shutterSending) {
        whispersOf(talk.shutterMessages, talk.shutterStreaming, talk.shutterSending)
    }
    if (talk.shutterActive) SideEffect {
        stage.whispers.hear(whispered)
        stage.whispers.under = said.lastOrNull()?.key
    }
    val rows = remember(said, stage.whispers.rows, stage.whispers.gone) { (said.withTraces(stage.whispers.gone) + stage.whispers.rows).toImmutableList() }
    val before = rememberBefore(state, vm)
    val leftOver = rememberLeftOver(talk, vm, stage.ear)
    SideEffect {
        doing.placeOf = { row ->
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == row.key }
            val low = ground.fieldTop - with(density) { 4.dp.toPx() } - (item?.offset ?: 0)
            Rect(ground.pane.left, low - (item?.size ?: 0), ground.pane.right, low - with(density) { Gap.toPx() })
        }
    }
    val isThere by remember(strength) { derivedStateOf { strength() > 0.01f } }
    val next = doing.next(talk)
    val choices = dev.kinbridge.ui.attachmentMenu(vm.chatFiles)
    val canBring = !talk.shutterActive && !vm.chatFiles.uploading
    // Beside her bead, or in large letters, there is only room for the shorter one.
    val isTight = talk.detent == DialogueDetent.FULL || density.fontScale > 1.1f
    val says = when {
        !talk.shutterActive -> Words.chatSays(talk.sending && isReached, state.connectivity)
        isTight -> "说完就散"
        else -> "悄悄话，说完就散"
    }
    val corner = RoundedCornerShape(32.dp)
    TalkPane(
        ground, reach, isThere, isPulled = stage.ear.phase == null, strength,
        mist = { MistLayer(stage.mist, Modifier.fillMaxSize().clip(corner)) },
        head = {
            InkFor(stage.mist) {
                TalkHead(
                    reach, says, talk.shutterActive, onGrip = { reach.onLand(it) }, onClear = vm::closeShutter,
                    onMore = { menus.open("这段对话", linesOfTheTalk(now, { whisper(vm, now.dialogue.detent) }, doing::bring, vm::setDetent) +
                        if (talk.shutterActive) listOf(dev.kinbridge.ui.glass.MenuItem("带上她的心情", isChosen = talk.includeMood, act = vm::toggleMood)) else emptyList()) },
                    onDown = stage.down,
                )
            }
        },
        talk = {
            Transcript(
                rows, list, ground, reach, before.value, today, { doing.sideOf(it, talk) }, stage.flight, stage.mist, doing, stage.seen, stage.whispers,
                isOpen, before.ask, vm.liveReply,
            )
        },
        field = {
            InkFor(stage.mist) {
                androidx.compose.foundation.layout.Column {
                if (!talk.shutterActive) dev.kinbridge.ui.AttachmentStrip(vm.chatFiles)
                Composer(
                    letter, next, stage.ear.hearing, leftOver, canBring, { reach.open }, { stage.flight.isInTheField }, onFocus = {
                        ground.isWrittenIn()
                        vm.setDetent(DialogueDetent.FULL)
                    },
                    onPlus = { if (stage.ear.hearing != null) stage.ear.drop() else menus.open("带上点什么", choices + linesToBring(now, doing::bring, onFind)) },
                    onListen = { if (stage.ear.hearing == null) stage.ear.listen() else stage.ear.finish() }, onNext = { doing.press(doing.next(now.dialogue)) },
                )
                }
            }
        },
        newest = { ToNewest(list, stage.seen.unseen, doing.isAnswering(talk)) { scope.launch { list.goToNewest() } } },
        flight = { FlightLayer(stage.flight, ground) },
    )
}

/** Off the record at the height one has: only a conversation that is closed opens for it. */
private fun whisper(vm: KinViewModel, detent: DialogueDetent) {
    vm.openShutter()
    vm.setDetent(if (detent == DialogueDetent.PEEK) DialogueDetent.HALF else detent)
}

/** From far away the last bit is enough to see where one is going. */
private suspend fun LazyListState.goToNewest() {
    if (firstVisibleItemIndex > 6) scrollToItem(5)
    animateScrollToItem(0)
}

/** What there is before the first thing on the phone, and how to get it. */
private class Older(val value: Before, val ask: () -> Unit)

@Composable
private fun rememberBefore(state: KinUiState, vm: KinViewModel): Older {
    val talk = state.dialogue
    var hasFailed by remember { mutableStateOf(false) }
    val first = talk.messages.firstOrNull()?.id
    val asked = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(talk.loadingOlder) {
        if (talk.loadingOlder) asked[0] = first
        else {
            hasFailed = asked[0] != null && asked[0] == first && talk.hasMoreOlder
            asked[0] = null
        }
    }
    val value = when {
        !talk.hasMoreOlder || talk.messages.none { it.sessionSeq != null } -> Before.NOTHING
        talk.loadingOlder -> Before.READS
        state.connectivity.linkState != LinkState.ONLINE -> Before.ASLEEP
        hasFailed -> Before.FAILED
        else -> Before.MORE
    }
    return Older(value) { if (value == Before.MORE || value == Before.FAILED) vm.loadOlderChat() }
}

/** What was recorded and not written down yet, one after the other. */
@Composable
private fun rememberLeftOver(talk: DialogueState, vm: KinViewModel, ear: Ear): LeftOver? {
    val notices = Notices.current
    val leaves = remember { mutableStateListOf<String>() }
    val one = talk.voicePendingList.filter { it.id !in leaves }.minByOrNull { it.createdAtMs } ?: return null
    if (ear.isBusy) return null
    return LeftOver("${Words.sayWhen(one.createdAtMs, System.currentTimeMillis())}说的，还没写下来", { ear.again(one.id) }) {
        leaves += one.id
        // The only copy there is: it goes when nobody wants it back.
        notices.offer("录音删掉了", onGone = { vm.deleteVoicePending(one.id) }) { leaves -= one.id }
    }
}
