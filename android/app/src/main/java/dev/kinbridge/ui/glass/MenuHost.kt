package dev.kinbridge.ui.glass

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long a chosen line stays lit before the menu goes. */
private const val LitMs = 90L

/**
 * Shows the menu that is open in [state]. Stands once, at the root, over everything but the messages.
 *
 * @param onOpen how far it is open, 0..1, for what lies behind it.
 */
@Composable
fun MenuHost(state: MenuState, modifier: Modifier = Modifier, onOpen: (Float) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val rise = remember { Rise(scope) }
    rise.isReduced = LocalReducedMotion.current
    rise.density = LocalDensity.current.density
    val asked = state.menu
    // The lines stay readable while the pane leaves.
    var shown by remember { mutableStateOf<Menu?>(null) }
    LaunchedEffect(asked) {
        if (asked != null) {
            shown = asked
            rise.come()
        } else if (shown != null) {
            rise.leave { shown = null }
        }
    }
    LaunchedEffect(rise) { snapshotFlow { rise.open }.collect(onOpen) }
    val menu = shown ?: return
    MenuPane(menu, rise, modifier, isOpen = asked != null, close = state::close)
}

@Composable
private fun MenuPane(menu: Menu, rise: Rise, modifier: Modifier, isOpen: Boolean, close: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val scope = rememberCoroutineScope()
    var level by remember(menu) { mutableStateOf<String?>(null) }
    val lines = menu.items()
    val inner = lines.firstOrNull { it.label == level && it.within.isNotEmpty() }
    rise.onLetGo = { velocity -> if (rise.letGo(velocity)) close() }
    LeavesByBack(isOpen, rise) {
        if (inner != null) {
            level = null
            rise.come()
        } else {
            close()
        }
    }

    Scrim(rise, isOpen, close)
    val shell = LocalShellSpace.current
    val foot = sheetInsets(WindowInsets.ime, WindowInsets(bottom = paneFoot(shell)))
    BoxWithConstraints(modifier.fillMaxSize().padding(top = shell.head).windowInsetsPadding(foot), Alignment.BottomCenter) {
        Column(
            Modifier
                .padding(horizontal = 8.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(max = min(maxHeight * 0.88f, 744.dp))
                .layout { measurable, constraints ->
                    val pane = measurable.measure(constraints)
                    layout(pane.width, pane.height) {
                        val here = coordinates
                        rise.way = (here?.let { it.findRootCoordinates().size.height - it.positionInRoot().y } ?: pane.height.toFloat()).coerceAtLeast(1f)
                        pane.place(0, if (rise.isReduced) 0 else (rise.away * rise.way).roundToInt())
                    }
                }
                .graphicsLayer { if (rise.isReduced) alpha = rise.open }
                .risingGlass(30.dp)
                .pointerInput(Unit) { detectTapGestures { } }
                .nestedScroll(rise.nested)
                .draggable(
                    rememberDraggableState { rise.follow(it) }, Orientation.Vertical, onDragStopped = { rise.onLetGo(it) },
                )
                .semantics {
                    paneTitle = menu.title ?: "菜单"
                    dismiss { close(); true }
                },
        ) {
            Grip(Modifier.align(Alignment.CenterHorizontally))
            AnimatedContent(
                targetState = inner?.label,
                transitionSpec = {
                    val way = if (targetState != null) 1 else -1
                    val arrive = slideInHorizontally(tween(260, 30)) { way * (it * 0.08f).toInt() } + fadeIn(tween(180, 40))
                    val leave = slideOutHorizontally(tween(LivingMotion.LeaveMs)) { -way * (it * 0.05f).toInt() } + fadeOut(tween(110))
                    (arrive togetherWith leave).using(SizeTransform(clip = false) { _, _ -> LivingSizes })
                },
                label = "level",
            ) { name ->
                val within = lines.firstOrNull { it.label == name }
                MenuLevel(
                    title = within?.label ?: menu.title, hint = if (within == null) menu.hint else null, lines = within?.within ?: lines,
                    onBack = if (within != null) ({ level = null }) else null,
                ) { item ->
                    if (item.within.isNotEmpty() && within == null) {
                        level = item.label
                    } else {
                        scope.launch {
                            delay(LitMs)
                            if (!item.keepsOpen) close()
                            item.act()
                        }
                    }
                }
            }
        }
    }
}

private val LivingSizes = LivingMotion.sizes(273f, 28f)

@Composable
private fun MenuLevel(title: String?, hint: String?, lines: List<MenuItem>, onBack: (() -> Unit)?, onPick: (MenuItem) -> Unit) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    var asked by remember { mutableStateOf("") }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth()) {
        if (title != null || onBack != null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                // The key is wider than its sign, and the title keeps close to the sign.
                if (onBack != null) Box(Modifier.width(30.dp).wrapContentWidth(unbounded = true).offset(x = (-4).dp)) { RoundKey(GlassIcons.Back, "返回", onBack) }
                BasicText(
                    title.orEmpty(), Modifier.weight(1f).semantics { heading() }, type.title3.copy(color = colors.ink, fontSize = 22.sp, lineHeight = 30.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (hint != null) AskField(asked, hint) { asked = it }
        val found = if (asked.isBlank()) lines else (lines + lines.flatMap { it.within }).filter { it.within.isEmpty() && it.label.contains(asked.trim(), true) }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .fadesAtItsEnds(scroll)
                .verticalScroll(scroll)
                .padding(start = 9.dp, top = 6.dp, end = 9.dp, bottom = 10.dp),
        ) {
            found.forEachIndexed { i, item ->
                if (i > 0 && asked.isBlank() && (item.opensGroup || (item.isDanger && !found[i - 1].isDanger))) Hair(Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                MenuLine(item, i) { onPick(item) }
            }
            if (found.isEmpty()) BasicText(
                "没有叫这个名字的", Modifier.fillMaxWidth().padding(vertical = 18.dp), type.label.copy(color = colors.ink3, textAlign = TextAlign.Center),
            )
        }
    }
}

@Composable
private fun MenuLine(item: MenuItem, index: Int, onPick: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val haptics = rememberLivingGlassHaptics()
    val touches = remember { MutableInteractionSource() }
    val isPressed by touches.collectIsPressedAsState()
    var isPicked by remember { mutableStateOf(false) }
    val light = animateFloatAsState(
        if (isPicked) 1.5f else if (isPressed) 1f else 0f, tween(if (isPressed || isPicked) 60 else 220), label = "lens",
    )
    val arrival = remember { Animatable(0f) }
    val isReduced = LocalReducedMotion.current
    LaunchedEffect(Unit) {
        if (isReduced) {
            arrival.snapTo(1f)
        } else {
            delay(40L + 16L * index.coerceAtMost(LivingMotion.StaggerMost))
            arrival.animateTo(1f, LivingMotion.Words)
        }
    }
    LaunchedEffect(isPicked) {
        if (isPicked) {
            delay(LitMs * 3)
            isPicked = false
        }
    }
    val ink = if (item.isDanger) colors.danger else colors.ink
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .graphicsLayer {
                alpha = arrival.value.coerceIn(0f, 1f) * if (item.isEnabled) 1f else 0.45f
                translationY = (1f - arrival.value) * 14.dp.toPx()
            }
            .rowLens(colors, 20.dp, item.isDanger) { light.value }
            .selectable(item.isChosen, touches, null, item.isEnabled, Role.Button) {
                haptics.tick()
                isPicked = true
                onPick()
            }
            .semantics { if (item.isChosen) stateDescription = "现在是这个" }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        if (item.icon != null) GlassIcon(item.icon, if (item.isDanger) colors.danger else colors.ink2, 18.dp)
        BasicText(
            item.label, Modifier.weight(1f), type.body.copy(color = ink, fontSize = 16.sp, lineHeight = 22.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (item.detail != null) BasicText(
            item.detail, Modifier.widthIn(max = 150.dp), type.small.withNumerals().copy(color = colors.ink3), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (item.isChosen) ChosenDot()
        if (item.within.isNotEmpty()) GlassIcon(GlassIcons.ChevronRight, colors.ink3, 16.dp)
    }
}

/** The present choice: a point of light. */
@Composable
internal fun ChosenDot(modifier: Modifier = Modifier) {
    val colors = LivingGlassTheme.colors
    val glow = remember(colors) { Glow(colors.lum) }
    Spacer(
        modifier.size(7.dp).drawBehind {
            inDp { width, height ->
                drawGlow(glow, width / 2f, height / 2f, 9f, 0.60f)
                drawCircle(colors.lum, 3.5f, Offset(width / 2f, height / 2f))
            }
        },
    )
}

/** The field above a long menu, and above whatever else is looked through by name. */
@Composable
internal fun AskField(value: String, hint: String, onChange: (String) -> Unit) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val words = type.body.copy(color = colors.ink, fontSize = 16.sp, lineHeight = 22.sp)
    BasicTextField(
        value, onChange, Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 2.dp), textStyle = words, singleLine = true,
        cursorBrush = SolidColor(colors.lum),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 46.dp).glassWell(colors, 20.dp).padding(horizontal = 17.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                GlassIcon(GlassIcons.Search, colors.ink3, 17.dp)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) BasicText(hint, style = words.copy(color = colors.ink3), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            }
        },
    )
}

/** The short bar in the middle that says: this can be pulled. */
@Composable
internal fun Grip(modifier: Modifier = Modifier) {
    val ink = LivingGlassTheme.colors.ink
    Box(modifier.height(20.dp), Alignment.Center) { Spacer(Modifier.size(38.dp, 4.dp).background(ink.copy(alpha = 0.32f), CircleShape)) }
}

/** What parts two groups. */
@Composable
fun Hair(modifier: Modifier = Modifier) {
    val hair = LivingGlassTheme.colors.hair
    Spacer(modifier.fillMaxWidth().height(1.dp).drawWithContent { drawRect(hair) })
}

/** The dimness behind a pane from below. A touch on it sends the pane away. */
@Composable
internal fun Scrim(rise: Rise, isOpen: Boolean, close: () -> Unit) {
    val canvas = LivingGlassTheme.colors.canvas
    Spacer(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(canvas, alpha = 0.34f * rise.open) }
            .then(if (isOpen) Modifier.pointerInput(close) { detectTapGestures { close() } } else Modifier)
            .clearAndSetSemantics { },
    )
}

/** Back sends the topmost pane away; while the gesture is held the pane already gives way a little. */
@Composable
internal fun LeavesByBack(isOpen: Boolean, rise: Rise, leave: () -> Unit) {
    PredictiveBackHandler(isOpen) { progress ->
        try {
            progress.collect { rise.hint(it.progress) }
            leave()
        } catch (gone: CancellationException) {
            rise.come()
            throw gone
        }
    }
}
