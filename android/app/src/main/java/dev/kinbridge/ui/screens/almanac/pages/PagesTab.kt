package dev.kinbridge.ui.screens.almanac.pages

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.OutingKind
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.actions.PickedPicture
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.arrives
import dev.kinbridge.ui.glass.fadesAtItsEnds
import dev.kinbridge.ui.glass.unfolds
import dev.kinbridge.ui.screens.Field
import dev.kinbridge.ui.screens.almanac.days.LocalShelfWish
import dev.kinbridge.ui.screens.panel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** By then a pane has folded back into its paper. */
private const val FoldedMs = 1_200L

/** So many stickers are easier to search than to look through. */
private const val ManyStickers = 12

/** What lies open over the shelf. */
private sealed interface Opened {
    data class Page(val key: String) : Opened
    data object Writing : Opened
    data object Ways : Opened
    data class NewOne(val picture: PickedPicture) : Opened
}

/** 日历册 › 书页: a shelf on which everything lies on paper of its own. Touched, a paper grows into its page and goes back to its place. */
@Composable
internal fun PagesTab(state: KinUiState, vm: KinViewModel) {
    var kind by rememberSaveable { mutableStateOf<PageKind?>(null) }
    var wanted by rememberSaveable { mutableStateOf("") }
    var opened by remember { mutableStateOf<Opened?>(null) }
    var doubted by remember { mutableStateOf<String?>(null) }
    val now by rememberMinute()
    val began = remember { now }
    val list = rememberLazyListState()
    val places = remember { Places() }
    val called = remember { Called() }
    val scope = rememberCoroutineScope()
    val nights = rememberNights(state)
    val zone = remember { ZoneId.systemDefault() }
    val lying = remember(state.shelf, state.days.wishes, kind, began) { state.leaves(kind, began) }
    val shown = remember(lying, kind, wanted) {
        if (kind != PageKind.STICKER || wanted.isBlank()) lying else lying.filter { it is Leaf.OneSticker && it.sticker.answersTo(wanted.trim()) }.toImmutableList()
    }
    val pages = remember(shown) { shown.filterNot { it.isCollection }.toImmutableList() }

    fun choose(next: PageKind?) {
        kind = next
        wanted = ""
        list.requestScrollToItem(0)
    }
    var wished by LocalShelfWish.current
    LaunchedEffect(wished) {
        choose(wished ?: return@LaunchedEffect)
        wished = null
    }
    // Whoever went to one kind of things comes back to all of them first.
    BackHandler(kind != null) { choose(null) }
    fun open(leaf: Leaf) = when (leaf) {
        is Leaf.StickerSheet -> choose(PageKind.STICKER)
        is Leaf.Herself -> choose(PageKind.TRAIT)
        else -> { doubted = null; places.openFrom(leaf.key); opened = Opened.Page(leaf.key) }
    }
    fun open(what: Opened, from: String) { places.openFrom(from); opened = what }
    val today = remember(now, zone) { Instant.ofEpochMilli(now).atZone(zone).toLocalDate() }
    fun talk(leaf: Leaf) {
        opened = null
        vm.talk(leaf.talkAbout(now))
    }
    val ways = LeafWays(vm, today, ::open, ::talk, { doubted = it.key }, { opened = null })
    // A letter that was sealed just now lies on the shelf later than the sheet it was written on began.
    val lie by rememberUpdatedState(shown)
    suspend fun goTo(key: String) {
        list.bringIntoView(key, lie, kind)
        places.moveTo(key)
    }
    LaunchedEffect(opened == null) { if (opened == null) { delay(FoldedMs); places.settle() } }
    val pick = rememberStickerPicker { open(Opened.NewOne(it), AddKey) }

    CompositionLocalProvider(LocalNights provides nights) {
        LazyColumn(
            Modifier.fadesAtItsEnds(list, below = false), list, PaddingValues(bottom = LocalShellSpace.current.foot), verticalArrangement = Arrangement.spacedBy(ShelfGap),
        ) {
            item("head", "head") {
                ShelfHead(kind, shown.size, { state.kindsToChoose(kind, began, ::choose) }, Modifier.arrives(0)) {
                    KindKey(kind, state, places, { open(Opened.Ways, WaysKey) }, pick, vm)
                    LivingGlassButton("写一封信", { open(Opened.Writing, WriteKey) }, Modifier.unfolds(places.of(WriteKey)), icon = GlassIcons.Letter)
                }
            }
            val out = state.shelf.outNow.filter { it.kind.isSeenAt(kind) }
            if (out.isNotEmpty() || called.kinds.keys.any { it.isSeenAt(kind) }) item("out", "out") {
                OutNow(out, called, { stopOuting(it, called, vm) }, Modifier.animateItem().arrives(1))
            }
            if (kind == PageKind.STICKER) stickers(shown, lying.size, wanted, { wanted = it }, now, places, ways, ::open)
            else {
                val rows = rowsOf(shown)
                itemsIndexed(rows, { _, row -> row.key }, { _, row -> row.leaves.first()::class }) { i, row ->
                    Shelf(row, now, places, ways, ::open, Modifier.animateItem().arrives(i + 2))
                }
            }
            if ((kind == null || kind == PageKind.DIARY) && state.shelf.diaryCursor != null) item("olderDiary") {
                LivingGlassButton("加载更早", vm::loadOlderDiary)
            }
            if (shown.isEmpty()) item("nothing", "nothing") {
                if (wanted.isNotBlank()) Empty("没有这样的表情。") else NothingHere(kind, state.connectivity.linkState, { open(Opened.Writing, WriteKey) }, pick)
            }
        }
        when (val what = opened) {
            is Opened.Page -> OpenPage(what.key, pages, now, state, vm, doubted, places.open, ways::ofPage, { scope.launch { goTo(it) } }, ::talk) { opened = null }
            Opened.Writing -> WriteLetter(state.shelf.letters, now, vm, places.open, { sent ->
                val key = sent?.let { Leaf.Posted(it).key }
                if (key != null) {
                    if (kind != null && kind != PageKind.LETTER) choose(PageKind.LETTER)
                    withFrameNanos { }
                    goTo(key)
                }
                opened = null
            }) { opened = null }
            Opened.Ways -> state.shelf.exploring?.let { HowSheWanders(it, now, vm, places.open) { opened = null } }
            is Opened.NewOne -> NewSticker(what.picture, vm, places.open, { opened = null }) { opened = null }
            null -> Unit
        }
    }
}

private const val StickersKey = "sheet"
private fun stopOuting(kind: OutingKind, called: Called, vm: KinViewModel) {
    val before = vm.state.value.error
    vm.shelf.stop(kind).invokeOnCompletion { if (vm.state.value.error.let { it != null && it != before }) called.kinds -= kind }
}

/** The open page, among those one can leaf through. What went away under one's eyes stays until one puts it back. */
@Composable
private fun OpenPage(
    key: String, pages: ImmutableList<Leaf>, now: Long, state: KinUiState, vm: KinViewModel, doubted: String?, from: Unfold?, menu: (Leaf) -> List<MenuItem>, onTurn: (String) -> Unit,
    onTalk: (Leaf) -> Unit, close: () -> Unit,
) {
    val order = remember { pages.map { it.key } }
    val last = remember { HashMap<String, Leaf>() }
    // The order is that of the moment one opened it: what comes meanwhile does not push the page away.
    val leaves = remember(pages) {
        pages.forEach { last[it.key] = it }
        order.mapNotNull(last::get).toImmutableList()
    }
    val first = remember { order.indexOf(key).coerceAtLeast(0) }
    if (leaves.isEmpty()) return
    Reader(leaves, first, now, vm, state.shelf.diaryTakesReplies, doubted, from, menu, { onTurn(it.key) }, onTalk, close)
}

/** One line of the shelf. Two narrow papers beside each other are of one height. */
@Composable
private fun Shelf(row: ShelfRow, now: Long, places: Places, ways: LeafWays, open: (Leaf) -> Unit, modifier: Modifier = Modifier) {
    val isPair = row.leaves.size > 1
    Row(modifier.fillMaxWidth().then(if (row.leaves.first().isNarrow) Modifier.height(IntrinsicSize.Min) else Modifier), Arrangement.spacedBy(ShelfGap)) {
        row.leaves.forEach { leaf -> PaperLeaf(leaf, now, places.of(leaf.key), { ways.onShelf(leaf) }, { open(leaf) }, if (isPair) Modifier.weight(1f) else Modifier.fillMaxWidth()) }
    }
}

/** Her stickers lie on one large sheet, two in a row. */
private fun LazyListScope.stickers(
    shown: ImmutableList<Leaf>, all: Int, wanted: String, search: (String) -> Unit, now: Long, places: Places, ways: LeafWays, open: (Leaf) -> Unit,
) {
    if (all > ManyStickers) item("search", "search") {
        Row(Modifier.animateItem(), verticalAlignment = Alignment.CenterVertically) {
            Field(wanted, "找一张表情", Modifier.weight(1f), onChange = search)
            if (wanted.isNotEmpty()) RoundKey(GlassIcons.Close, "不找了", { search("") })
        }
    }
    if (shown.isNotEmpty()) item(StickersKey, StickersKey) {
        Column(Modifier.animateItem().arrives(2).fillMaxWidth().panel(PaperCorner).padding(12.dp), Arrangement.spacedBy(8.dp)) {
            shown.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { leaf -> PaperLeaf(leaf, now, places.of(leaf.key), { ways.onShelf(leaf) }, { open(leaf) }, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Brings the paper of [key] into sight, if it is not, with something of what lies above it. */
private suspend fun LazyListState.bringIntoView(key: String, shown: List<Leaf>, kind: PageKind?) {
    val rows = if (kind == PageKind.STICKER) emptyList() else rowsOf(shown)
    val row = rows.firstOrNull { row -> row.leaves.any { it.key == key } }
    val item = row?.key ?: StickersKey
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val lies = layoutInfo.visibleItemsInfo.firstOrNull { it.key == item }
    val above = layoutInfo.viewportSize.height / 6
    if (row != null) {
        if (lies == null || lies.offset < 0 || lies.offset + lies.size > end) scrollToItem(layoutInfo.totalItemsCount - rows.size + rows.indexOf(row), -above)
    } else if (lies != null) {
        // All stickers are one sheet, two in a line.
        val line = lies.size / ((shown.size + 1) / 2).coerceAtLeast(1)
        val top = line * (shown.indexOfFirst { it.key == key } / 2)
        if (lies.offset + top < 0 || lies.offset + top + line > end) scrollToItem(lies.index, top - above)
    }
}

/** The time, minute by minute. */
@Composable
internal fun rememberMinute() = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(60_000 - System.currentTimeMillis() % 60_000)
        value = System.currentTimeMillis()
    }
}
