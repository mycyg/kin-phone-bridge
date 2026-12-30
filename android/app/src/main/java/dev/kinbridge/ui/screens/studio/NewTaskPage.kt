package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Tier
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkState
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.SendKey
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassLens
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.note
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word
import kotlinx.coroutines.launch

/**
 * A new task. Whoever is lit takes part, and one field says what is to be done; writing it and pressing
 * the round key is enough. It lies over the list like a room, because it becomes one.
 */
@Composable
internal fun NewTaskPage(work: WorkState, plan: Plan, desk: RoomDesk, onKeep: (String) -> Unit, onCrew: () -> Unit, onBack: () -> Unit, onGone: () -> Unit, modifier: Modifier = Modifier) {
    val space = LocalShellSpace.current
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val isTyping = keyboard > space.dockTop
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var isGoing by remember { mutableStateOf(false) }
    val isLying = isOnItsSide()
    val people = work.crew.present()
    val mists = remember { Mists() }
    LaunchedEffect(Unit) { onCrew() }

    fun write(said: String) {
        plan.text = said
        onKeep(said)
    }
    fun start() {
        if (plan.text.isBlank()) return field.requestFocus()
        if (isGoing || desk.files.blocked) return
        isGoing = true
        focus.clearFocus()
        val job = desk.launch(plan.taskOf(plan.text, work.crew), plan.tier) {
            onKeep("")
            onGone()
        }
        scope.launch {
            job?.join()
            isGoing = false
        }
    }

    Column(
        modifier.fillMaxSize().padding(bottom = (keyboard + 8.dp).coerceAtLeast(space.dockTop + AboveTheDock)).panel(30.dp).clip(RoundedCornerShape(30.dp)).then(mists.paint())
            .pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }.semantics { paneTitle = "新任务" },
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, end = 6.dp), Arrangement.End) { RoundKey(GlassIcons.Close, "关上", onBack) }
        val who: @Composable (Modifier) -> Unit = { place ->
            Column(place.verticalScroll(rememberScrollState()), Arrangement.Center, Alignment.CenterHorizontally) {
                // With the keyboard up there is room for the balls only.
                Grows(!isTyping) {
                    Words(
                        "想让大家一起做什么？", Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = if (isLying) 18.dp else 34.dp).semantics { heading() },
                        type.title2.copy(fontSize = 25.sp, lineHeight = 34.sp, textAlign = TextAlign.Center),
                    )
                }
                Beads(people, work.quotas, plan.lit, mists, { plan.lit = it }, Modifier.padding(horizontal = 8.dp), isShut = isGoing)
                Spacer(Modifier.size(if (isTyping || isLying) 4.dp else 40.dp))
            }
        }
        val what: @Composable () -> Unit = {
            val choices = dev.kinbridge.ui.attachmentMenu(desk.files)
            val menus = LocalMenus.current
            dev.kinbridge.ui.AttachmentStrip(desk.files)
            dev.kinbridge.ui.glass.LivingGlassButton("带上材料", { menus.open("带上材料", choices) }, enabled = !isGoing && !desk.files.uploading)
            Where(plan, work, isGoing)
            Say(plan, work, field, isGoing, ::write, ::start, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp))
        }
        if (isLying) Row(Modifier.weight(1f)) {
            who(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.Bottom) { what() }
        } else {
            who(Modifier.weight(1f))
            what()
        }
    }
}

/** 临时沙箱 | 选择项目, and beside it who comes along. */
@Composable
private fun Where(plan: Plan, work: WorkState, isShut: Boolean) {
    val menus = LocalMenus.current
    val colors = glassColors
    val lit = plan.chosenOf(work.crew)
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Row(Modifier.glassWell(colors, 22.dp).padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
            Choice("临时沙箱", plan.place == null, "一个新的文件夹，外面的都不会动") { if (!isShut) { plan.place = null; plan.hasCopies = false } }
            Choice(plan.place?.name ?: "选择项目", plan.place != null, "在哪个文件夹里做", opens = true) {
                if (!isShut) menus.open("在哪儿做") { placesMenu(plan, work) }
            }
        }
        val says = when {
            work.crew?.together == false -> "工作室还没开"
            lit.isEmpty() -> if (work.crew == null) "" else "没点的话，Kin 来挑人"
            lit.size == 1 -> Words.beside(lit[0].helper.name, "已激活")
            else -> "${lit.size} 位专家已激活"
        }
        Words(says, Modifier.weight(1f), type.label.copy(textAlign = TextAlign.End), colors.ink2, 2)
    }
}

private fun placesMenu(plan: Plan, work: WorkState): List<MenuItem> = work.places.map { place ->
    MenuItem(place.name, GlassIcons.Folder, isChosen = plan.place?.ref == place.ref) { plan.place = place }
}.ifEmpty { listOf(MenuItem("还没有做过事的文件夹", detail = "先在电脑上选一次", isEnabled = false)) } +
    if (work.crew?.apart == true && plan.place != null) listOf(MenuItem("另抄一份来改", GlassIcons.Copy, "原来的先不动", isChosen = plan.hasCopies, opensGroup = true, keepsOpen = true) { plan.hasCopies = !plan.hasCopies }) else emptyList()

@Composable
private fun Choice(label: String, isChosen: Boolean, about: String, opens: Boolean = false, onPress: () -> Unit) {
    val colors = glassColors
    Row(
        (if (isChosen) Modifier.glassLens(colors, 19.dp) else Modifier).glassClickable(19.dp, onClick = onPress).semantics(mergeDescendants = true) { contentDescription = "$label，$about" }
            .heightIn(min = 38.dp).padding(horizontal = 14.dp),
        Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
    ) {
        Words(label, Modifier.weight(1f, fill = false), type.label, if (isChosen) colors.ink else colors.ink2, 1)
        if (opens) GlassIcon(GlassIcons.ChevronDown, colors.ink3, 12.dp)
    }
}

/** The field: what is to be done, what goes along, and how far they may go. */
@Composable
private fun Say(plan: Plan, work: WorkState, field: FocusRequester, isGoing: Boolean, onWrite: (String) -> Unit, onGo: () -> Unit, modifier: Modifier) {
    val colors = glassColors
    var isFocused by remember { mutableStateOf(false) }
    val rim = animateFloatAsState(if (isFocused) 1f else 0f, tween(200), label = "focus")
    Column(
        modifier.fillMaxWidth().glassWell(colors, 28.dp).drawWithCache {
            val width = 1.5.dp.toPx()
            val line = Stroke(width)
            val round = CornerRadius(28.dp.toPx() - width / 2f)
            onDrawWithContent {
                drawContent()
                if (rim.value > 0f) drawRoundRect(colors.lum, Offset(width / 2f, width / 2f), Size(size.width - width, size.height - width), round, line, 0.62f * rim.value)
            }
        }.padding(8.dp),
    ) {
        Writing(
            plan.text, onWrite, type.body.copy(fontSize = 17.sp, lineHeight = 26.sp), "说说你想做的事", "想让大家一起做什么",
            Modifier.fillMaxWidth().focusRequester(field).onFocusChanged { isFocused = it.isFocused }.heightIn(min = 46.dp).padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 6.dp),
            lines = 6, isClosed = isGoing, options = KeyboardOptions(KeyboardCapitalization.Sentences),
        )
        Grows(plan.name != null) {
            Along(GlassIcons.Pencil, "不起名字了", { plan.name = null }) {
                Writing(plan.name.orEmpty(), { plan.name = it.take(80) }, type.body, "给它起个名字", "名字", Modifier.weight(1f).padding(vertical = 10.dp))
            }
        }
        Grows(plan.isApart) {
            Along(GlassIcons.Apart, "不用各写各的了", { plan.isApart = false }) { Words("先各写各的，写完一起揭开", Modifier.weight(1f), type.body, lines = 1) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Besides(plan, isGoing)
            HowFar(plan, isGoing)
            Spacer(Modifier.weight(1f))
            val shown = animateFloatAsState(if (isGoing) 0.55f else 1f, tween(240), label = "going")
            SendKey("交给他们", plan.text.isNotBlank() && work.crew?.together != false, onGo, Modifier.graphicsLayer { alpha = shown.value }, isEnabled = !isGoing)
        }
    }
}

/** One thing that goes along, with the way to leave it here after all. */
@Composable
private fun Along(icon: ImageVector, about: String, onRemove: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = 13.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        GlassIcon(icon, glassColors.ink2, 16.dp)
        content()
        RoundKey(GlassIcons.Close, about, onRemove)
    }
}

@Composable
private fun Besides(plan: Plan, isShut: Boolean) {
    val menus = LocalMenus.current
    RoundKey(GlassIcons.Plus, "还要说清楚什么", {
        menus.open("还要说清楚什么") {
            listOf(
                MenuItem("起个名字", GlassIcons.Pencil, "不起也行，会从你的话里取", isEnabled = plan.name == null) { plan.name = "" },
                MenuItem("先各写各的", GlassIcons.Apart, "写完一起揭开", isChosen = plan.isApart) { plan.isApart = !plan.isApart },
            )
        }
    }, isEnabled = !isShut)
}

/** How far they may go in this one task. */
@Composable
private fun HowFar(plan: Plan, isShut: Boolean) {
    val menus = LocalMenus.current
    val colors = glassColors
    val says = plan.tier?.word ?: "跟平时一样"
    Row(
        Modifier.glassClickable(22.dp, !isShut) {
            menus.open("动手之前") {
                listOf(MenuItem("跟平时一样", detail = "照设置里各自的规矩", isChosen = plan.tier == null) { plan.tier = null }) +
                    Tier.entries.mapIndexed { at, tier -> MenuItem(tier.word, detail = tier.note, isChosen = plan.tier == tier, opensGroup = at == 0) { plan.tier = tier } }
            }
        }.semantics(mergeDescendants = true) { contentDescription = "动手之前，$says" }.heightIn(min = 44.dp).padding(horizontal = 10.dp),
        Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
    ) {
        Words(says, style = type.label, color = colors.ink2, lines = 1)
        GlassIcon(GlassIcons.ChevronDown, colors.ink3, 12.dp)
    }
}
