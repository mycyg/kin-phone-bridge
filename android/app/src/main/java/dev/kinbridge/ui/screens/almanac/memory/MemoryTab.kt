package dev.kinbridge.ui.screens.almanac.memory

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Memory
import dev.kinbridge.ui.WeChatState
import dev.kinbridge.ui.Topic
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.Slow
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingGlassSegmented
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.PageBody
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.arrives
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.pages.Patiently
import dev.kinbridge.ui.screens.almanac.pages.excuse
import dev.kinbridge.ui.screens.almanac.pages.quiet
import dev.kinbridge.ui.screens.almanac.pages.rememberMinute
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where one looks. */
private enum class Place(val label: String) { KEPT("她记住的"), WECHAT("微信归档"), ELSEWHERE("其他对话") }

/** How long one has to stop before she begins to look, and longer while the keyboard still holds a word half written. */
private const val PauseMs = 360L
private const val HalfWrittenMs = 1_000L

/** So many of the last ones stand below the topics. */
private const val Lately = 8

internal fun recentMemories(found: List<Memory>) = found.filterNot { it.quiet }.take(Lately).toImmutableList()

/** 记忆: one field, three places to look in, and below them the long stories and what the night does with it all. */
@Composable
internal fun MemoryTab(state: KinUiState, vm: KinViewModel) {
    var place by rememberSaveable { mutableStateOf(Place.KEPT) }
    var filter by rememberSaveable { mutableStateOf<WeChatState?>(null) }
    var words by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(state.almanac.recallQuery.let { TextFieldValue(it, TextRange(it.length)) }) }
    var asked by rememberSaveable { mutableStateOf(words.text.trim()) }
    val now by rememberMinute()
    val focus = LocalFocusManager.current
    val menus = LocalMenus.current
    val flight = rememberFlight()
    val memory = state.memory
    fun lookFor(text: String) {
        words = TextFieldValue(text, TextRange(text.length))
        asked = text.trim()
    }
    BackHandler(words.text.isNotEmpty()) { lookFor("") }
    LaunchedEffect(words) {
        val wanted = words.text.trim()
        if (wanted == asked) return@LaunchedEffect
        if (wanted.isNotEmpty()) delay(if (words.composition == null) PauseMs else HalfWrittenMs)
        asked = wanted
    }
    val link = state.connectivity.linkState
    LaunchedEffect(place, memory.refresh) {
        if (place == Place.KEPT) vm.memories.readTopics()
        if (place == Place.WECHAT) vm.memories.readWeChatStatus()
    }
    val elsewhere = if (place == Place.ELSEWHERE) rememberReading(memory.refresh, vm, isThere = false) {
        vm.memories.readElsewhere()
    } else null
    val recall = if (place == Place.KEPT) rememberRecall(asked, vm, memory.refresh) else null
    val wechat = if (place == Place.WECHAT) rememberReading(Triple(filter, asked, memory.refresh), vm, isThere = false) {
        vm.memories.readWeChat(filter, asked)
    } else null
    val talk: (String) -> Unit = { vm.talk(aboutThis(it)) }
    val key = when {
        place == Place.WECHAT -> FieldKey(filter?.word ?: "全部") {
            menus.open("筛选") { (listOf<WeChatState?>(null) + WeChatState.entries).map { one -> MenuItem(one?.word ?: "全部", isChosen = one == filter) { filter = one } } }
        }
        place == Place.KEPT && memory.topics.isNotEmpty() -> FieldKey("话题") {
            menus.open("话题", hint = if (memory.topics.size > 12) "搜索话题" else null) {
                memory.topics.map { topic -> MenuItem(topic.title, detail = topic.at?.let { Words.sayAgo(it, now) }, isChosen = topic.title == asked) { lookFor(topic.title) } }
            }
        }
        else -> null
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { flight.page = it }) {
        PageBody(scroll = rememberScrollState(), gap = 10.dp) {
            SearchField(
                words, { words = it }, { asked = words.text.trim(); focus.clearFocus() }, { lookFor("") },
                isLooking = if (place == Place.WECHAT) wechat?.isBusy == true && asked.isNotEmpty() else recall?.isLookingFor(asked) == true,
                isLanding = flight.word != null, key = key, onPlaced = { flight.field = it }, modifier = Modifier.arrives(0),
            )
            LivingGlassSegmented(Place.entries.map { it.label }, place.ordinal, { place = Place.entries[it] }, Modifier.arrives(1).panel(24.dp))
            val grows = if (LocalReducedMotion.current) snap() else LivingMotion.sizes(200f, 27f)
            Box(Modifier.arrives(2).fillMaxWidth().panel().animateContentSize(grows).padding(8.dp, 6.dp, 4.dp, 8.dp)) {
                when (place) {
                    Place.KEPT -> Kept(
                        memory.found, memory.topics, asked, requireNotNull(recall), link, now, vm, talk, flight,
                        toWeChat = { place = Place.WECHAT },
                    ) { topic, from, size -> flight.go(topic.title, from, size); lookFor(topic.title); focus.clearFocus() }
                    Place.WECHAT -> {
                        val isReading = Slow.SYNC_WECHAT in state.busy || memory.wechatLink?.busy == true
                        WeChatPart(memory.wechat, memory.nextWeChat != null, filter, asked, requireNotNull(wechat), memory.wechatLink, isReading, link, now, vm, talk)
                    }
                    Place.ELSEWHERE -> ElsewherePart(memory.elsewhere, asked, requireNotNull(elsewhere), link, now, talk)
                }
            }
            // Beside what was said elsewhere the stories would only be in the way of the thumb.
            if (place == Place.KEPT) {
                Stories(memory.threads, memory.nextThreads != null, memory.refresh, asked, link, now, vm, talk, Modifier.arrives(3))
                Night(memory.tidyUp, memory.refresh, Slow.TIDY_MEMORY in state.busy, link, vm, Modifier.arrives(4))
            }
        }
        flight.word?.let { FlyingWord(it, flight) }
    }
}

/** The first words of something, to begin a talk about it. */
internal fun aboutThis(text: String): String {
    val short = if (text.length > 40) "${text.take(38)}…" else text
    return "说说这件事：「${short.trimEnd('。', '，', '；')}」"
}

/** What she keeps: the topics as long as nothing is looked for, and then what comes to her mind about it. */
@Composable
private fun Kept(
    found: ImmutableList<Memory>, topics: ImmutableList<Topic>, asked: String, recall: Recall, link: LinkState, now: Long, vm: KinViewModel, talk: (String) -> Unit, flight: Flight,
    toWeChat: () -> Unit, pick: (Topic, LayoutCoordinates?, TextUnit) -> Unit,
) {
    // What was found before stays until there is something new to show.
    var last by remember { mutableStateOf("" to persistentListOf<Memory>() as ImmutableList<Memory>) }
    val isLooking = recall.isLookingFor(asked)
    LaunchedEffect(asked, found, isLooking) { if (asked.isEmpty()) last = "" to persistentListOf() else if (!isLooking) last = asked to found }
    val shown = if (isLooking) last.second else found
    val query = if (isLooking) last.first else asked
    val excuse = link.excuse("重新搜索")
    val lately = remember(found, asked) { if (asked.isEmpty()) recentMemories(found) else persistentListOf() }
    when {
        asked.isEmpty() || (isLooking && shown.isEmpty() && flight.word != null) -> Column {
            if (topics.isNotEmpty()) Topics(topics, now, flight.word?.text, pick)
            else if (lately.isEmpty()) Patiently(3, link) { Empty("暂无常用话题") }
            if (lately.isNotEmpty()) {
                if (topics.isNotEmpty()) Hair(Modifier.padding(start = 14.dp, end = 10.dp))
                Words("最近记忆", Modifier.padding(start = 14.dp, top = 14.dp, bottom = 2.dp).semantics { heading() }, quiet, glassColors.ink2)
                MemoryRows(lately, "", now, false, vm, talk)
            }
        }
        shown.isNotEmpty() -> key(query) { MemoryRows(shown, query, now, isLooking, vm, talk) }
        isLooking -> Waiting(Modifier.padding(12.dp, 14.dp), 3)
        excuse != null -> Empty(excuse)
        recall.isLost -> Again({ recall.again() })
        else -> Empty("关于「$asked」，暂无相关记忆。", action = "搜索微信归档", onAction = toWeChat)
    }
}

/** What the memories in the state answer to. Until that is what was asked, she is looking. */
@Stable
internal class Recall(answered: String) {
    var answered by mutableStateOf(answered)
        internal set

    /** Nothing came, and not because there is nothing. */
    var isLost by mutableStateOf(false)
        internal set
    internal var turn by mutableIntStateOf(0)

    fun isLookingFor(asked: String) = asked.isNotEmpty() && asked != answered
    fun again() { answered = ""; turn++ }
}

/** Looks for [asked]; when the whole says nothing to her, for what it is made of. */
@Composable
private fun rememberRecall(asked: String, vm: KinViewModel, refresh: Int): Recall {
    val recall = remember { Recall("") }
    LaunchedEffect(asked, recall.turn, refresh) {
        if (asked.isEmpty()) {
            if (vm.state.value.almanac.recallQuery.isNotEmpty()) vm.memories.search("")
            recall.isLost = false
            recall.answered = ""
            return@LaunchedEffect vm.memories.lately()
        }
        recall.isLost = false
        for (part in listOf(asked) + partsOf(asked)) {
            recall.isLost = vm.memories.search(part)?.failedRead() == true
            if (recall.isLost || vm.state.value.memory.found.isNotEmpty()) break
        }
        recall.answered = asked
    }
    LaunchedEffect(Unit) { vm.whenSheIsBack { if (recall.isLost) recall.again() } }
    return recall
}

/** A word on its way up into the field. */
internal class Carried(val text: String, val size: TextUnit, val from: Offset, val to: Offset, val width: Int)

@Stable
internal class Flight(private val launch: (suspend () -> Unit) -> Unit) {
    var page: LayoutCoordinates? = null
    var field: LayoutCoordinates? = null
    var word: Carried? by mutableStateOf(null)
        private set
    val share = Animatable(0f)
    var isReduced = false

    fun go(text: String, from: LayoutCoordinates?, size: TextUnit) {
        val page = page?.takeIf { it.isAttached } ?: return
        val field = field?.takeIf { it.isAttached } ?: return
        if (isReduced || from == null || !from.isAttached) return
        word = Carried(text, size, page.localPositionOf(from, Offset.Zero), page.localPositionOf(field, Offset.Zero), from.size.width)
        launch {
            share.snapTo(0f)
            share.animateTo(1f, LivingMotion.springOf(260f, 30f))
            word = null
        }
    }
}

@Composable
private fun rememberFlight(): Flight {
    val scope = rememberCoroutineScope()
    val isReduced = LocalReducedMotion.current
    return remember { Flight { scope.launch { it() } } }.apply { this.isReduced = isReduced }
}

private val FlightEnd = 16.sp

/** It is written small where it lands, and as large as it was where it leaves. */
@Composable
private fun FlyingWord(word: Carried, flight: Flight) {
    val end = with(LocalDensity.current) { FlightEnd.toPx() / word.size.toPx() }
    Words(
        word.text,
        Modifier.clearAndSetSemantics { }.layout { measurable, constraints ->
            // The clear button appears after selection, narrowing the destination.
            val target = flight.field?.takeIf { it.isAttached }?.size?.width ?: word.width
            val width = lerp(word.width.toFloat(), target / end, flight.share.value.coerceIn(0f, 1f))
            val label = measurable.measure(constraints.copy(maxWidth = width.toInt().coerceIn(constraints.minWidth, constraints.maxWidth)))
            layout(label.width, label.height) { label.place(0, 0) }
        }.graphicsLayer {
            val share = flight.share.value
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = lerp(1f, end, share)
            scaleY = scaleX
            translationX = lerp(word.from.x, word.to.x, share)
            translationY = lerp(word.from.y, word.to.y, share)
            alpha = 1f - 0.1f * share
        },
        type.label.copy(fontSize = word.size, lineHeight = 19.sp), lines = 1,
    )
}
