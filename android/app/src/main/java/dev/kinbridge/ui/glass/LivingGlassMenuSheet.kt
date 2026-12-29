package dev.kinbridge.ui.glass

import android.os.Build
import android.view.View
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LocalLivingGlassColors
import dev.kinbridge.ui.theme.LocalLivingGlassTypography
import dev.kinbridge.ui.theme.LocalSurfaceMode
import dev.kinbridge.ui.theme.SurfaceMode
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One row of the menu.
 *
 * @property detail a few quiet words at the end of the row: the current choice, a count.
 * @property danger set apart by a hairline and by its colour.
 * @property keepsOpen the sheet stays after this row is chosen, as for a setting one may try out.
 * @property children a second level. A row with children opens it instead of being chosen.
 */
@Immutable
data class MenuItem(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
    val detail: String? = null,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val keepsOpen: Boolean = false,
    val children: List<MenuItem> = emptyList(),
)

private val SheetShape = RoundedCornerShape(
    topStart = LivingGlassDimens.RadiusSheet,
    topEnd = LivingGlassDimens.RadiusSheet,
)

/** Let go beyond this part of its height, the sheet leaves. */
private const val DismissFraction = 0.34f

/** A flick faster than this many sheet heights per second also sends it away. */
private const val DismissHeightsPerSecond = 1.9f

/**
 * A menu that comes up from the foot of the screen, with room for a second level.
 *
 * Put it last inside a full-size Box so that it covers the page. It handles the system back gesture
 * itself: from the second level back to the first, from the first level away.
 *
 * @param onDismiss the sheet has been sent away; set [visible] to false.
 */
@Composable
fun LivingGlassMenuSheet(
    visible: Boolean,
    items: List<MenuItem>,
    onSelect: (MenuItem) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    surfaceMode: SurfaceMode = LocalSurfaceMode.current,
    rimAngleDeg: Float = DefaultRimAngleDeg,
    backLabel: String = "Back",
    paneLabel: String = "Menu",
) {
    val scope = rememberCoroutineScope()
    val motion = remember(scope) { SheetMotion(scope) }
    var openId by remember { mutableStateOf<String?>(null) }
    val latestDismiss = rememberUpdatedState(onDismiss)

    LaunchedEffect(visible, motion) {
        if (visible) {
            openId = null
            motion.settle(0f)
        } else {
            motion.settle(1f)
        }
    }
    val present by remember(motion) { derivedStateOf { motion.offset < 1f } }
    if (!visible && !present) return

    val colors = LocalLivingGlassColors.current
    val focus = remember { FocusRequester() }
    val parent = items.firstOrNull { it.id == openId && it.children.isNotEmpty() }
    fun goBack() {
        if (parent != null) openId = null else latestDismiss.value()
    }
    val release = remember(motion) {
        { velocity: Float ->
            if (motion.leavesAt(velocity)) {
                motion.settle(1f, velocity)
                latestDismiss.value()
            } else {
                motion.settle(0f, velocity)
            }
        }
    }
    val nested = remember(motion) { SheetNestedScroll(motion, release) }

    PlatformBack(enabled = visible, onBack = { goBack() })
    LaunchedEffect(visible) { if (visible) focus.requestFocus() }

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val isBack = visible && (event.key == Key.Back || event.key == Key.Escape)
                if (isBack && event.type == KeyEventType.KeyUp) goBack()
                isBack
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 1f - motion.offset }
                .background(colors.void.copy(alpha = 0.46f))
                .pointerInput(Unit) { detectTapGestures { latestDismiss.value() } }
                .clearAndSetSemantics { },
        )
        Column(
            Modifier
                .statusBarsPadding()
                .padding(top = LivingGlassDimens.Space24)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .onSizeChanged { motion.heightPx = max(1f, it.height.toFloat()) }
                .graphicsLayer { translationY = motion.offset * size.height }
                .menuSheetGlass(colors, surfaceMode, rimAngleDeg)
                // A tap between two rows belongs to the sheet, not to the page under it.
                .pointerInput(Unit) { detectTapGestures { } }
                .nestedScroll(nested)
                .draggable(
                    state = rememberDraggableState { delta -> motion.follow(delta) },
                    orientation = Orientation.Vertical,
                    onDragStopped = { velocity -> release(velocity) },
                )
                .focusRequester(focus)
                .focusable()
                .semantics {
                    paneTitle = title ?: paneLabel
                    dismiss {
                        latestDismiss.value()
                        true
                    }
                }
                .navigationBarsPadding()
                .padding(bottom = LivingGlassDimens.Space12),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .background(colors.ink.copy(alpha = 0.30f), RoundedCornerShape(2.dp)),
            )
            AnimatedContent(
                targetState = parent?.id,
                transitionSpec = {
                    val deeper = targetState != null
                    val arrive = slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = 340f)) { width ->
                        if (deeper) width / 3 else -width / 3
                    } + fadeIn(tween(durationMillis = 170, delayMillis = 40))
                    val leave = slideOutHorizontally(spring(dampingRatio = 1f, stiffness = 340f)) { width ->
                        if (deeper) -width / 3 else width / 3
                    } + fadeOut(tween(durationMillis = 120))
                    (arrive togetherWith leave).using(SizeTransform(clip = false))
                },
                contentAlignment = Alignment.TopStart,
                label = "menu-level",
            ) { levelId ->
                val level = items.firstOrNull { it.id == levelId }
                MenuLevel(
                    title = level?.label ?: title,
                    rows = level?.children ?: items,
                    onBack = if (level != null) ({ openId = null }) else null,
                    backLabel = backLabel,
                    onRow = { item ->
                        if (item.children.isNotEmpty() && level == null) {
                            openId = item.id
                        } else {
                            onSelect(item)
                            if (!item.keepsOpen) latestDismiss.value()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun MenuLevel(
    title: String?,
    rows: List<MenuItem>,
    onBack: (() -> Unit)?,
    backLabel: String,
    onRow: (MenuItem) -> Unit,
) {
    val colors = LocalLivingGlassColors.current
    val type = LocalLivingGlassTypography.current
    Column(Modifier.fillMaxWidth()) {
        if (title != null || onBack != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LivingGlassDimens.MenuRowHeight)
                    .padding(horizontal = LivingGlassDimens.Space12),
            ) {
                if (onBack != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(LivingGlassDimens.MinTouchTarget)
                            .rowClickable(colors, LivingGlassDimens.MinTouchTarget / 2, true, onBack),
                    ) {
                        GlassIcon(GlassIcons.Back, colors.ink, contentDescription = backLabel)
                    }
                }
                BasicText(
                    text = title.orEmpty(),
                    style = type.title3.copy(color = colors.ink),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = LivingGlassDimens.Space12)
                        .semantics { heading() },
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = LivingGlassDimens.Space12),
        ) {
            rows.forEachIndexed { index, item ->
                if (item.danger && index > 0 && !rows[index - 1].danger) Hairline(colors)
                MenuRow(item, colors) { onRow(item) }
            }
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, colors: LivingGlassColors, onClick: () -> Unit) {
    val type = LocalLivingGlassTypography.current
    val tint = if (item.danger) colors.danger else colors.ink
    Row(
        horizontalArrangement = Arrangement.spacedBy(LivingGlassDimens.Space16),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = LivingGlassDimens.MenuRowHeight)
            .graphicsLayer { alpha = if (item.enabled) 1f else 0.42f }
            .rowClickable(colors, LivingGlassDimens.RadiusBlock, item.enabled, onClick)
            .semantics { if (item.selected) selected = true }
            .padding(horizontal = LivingGlassDimens.Space12),
    ) {
        if (item.icon != null) GlassIcon(item.icon, if (item.danger) colors.danger else colors.ink2)
        BasicText(
            text = item.label,
            style = type.body.copy(color = tint),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (item.detail != null) {
            BasicText(
                text = item.detail,
                style = type.label.copy(color = colors.ink3),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            item.children.isNotEmpty() -> GlassIcon(GlassIcons.ChevronRight, colors.ink3, Modifier.size(18.dp))
            item.selected -> GlassIcon(GlassIcons.Check, colors.accent, Modifier.size(20.dp))
        }
    }
}

@Composable
private fun Hairline(colors: LivingGlassColors) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = LivingGlassDimens.Space12, vertical = LivingGlassDimens.Space4)
            .height(1.dp)
            .background(colors.ink.copy(alpha = 0.11f)),
    )
}

@Composable
private fun Modifier.rowClickable(
    colors: LivingGlassColors,
    cornerRadius: Dp,
    enabled: Boolean,
    onClick: () -> Unit,
): Modifier = clip(RoundedCornerShape(cornerRadius)).clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = remember(colors.accent, cornerRadius) { GlassIndication(colors.accent, cornerRadius) },
    enabled = enabled,
    role = Role.Button,
    onClick = onClick,
)

/** The sheet's glass: round above, and its rim runs off the foot of the screen instead of closing. */
private fun Modifier.menuSheetGlass(
    colors: LivingGlassColors,
    surfaceMode: SurfaceMode,
    rimAngleDeg: Float,
): Modifier = clip(SheetShape)
    .glassFill(
        colors,
        surfaceFill(colors, surfaceMode, isFloating = true, clearAlpha = 0.62f),
        surfaceMode,
        rimAngleDeg,
    )
    .drawWithCache {
        val width = 1.dp.toPx()
        val radius = LivingGlassDimens.RadiusSheet.toPx()
        val brush = rimBrush(colors, rimAngleDeg, size)
        val stroke = Stroke(width)
        val inset = Offset(width / 2f, width / 2f)
        val beyond = Size((size.width - width).coerceAtLeast(0f), size.height + radius * 2f)
        val corner = CornerRadius(radius - width / 2f)
        onDrawWithContent {
            drawContent()
            drawRoundRect(brush = brush, topLeft = inset, size = beyond, cornerRadius = corner, style = stroke)
        }
    }

// ---- Motion ------------------------------------------------------------------------------------------

/** Where the sheet is: 0 is open, 1 is out of sight. A finger moves it directly; let go, it springs. */
@Stable
private class SheetMotion(private val scope: CoroutineScope) {
    var offset by mutableFloatStateOf(1f)
        private set
    var heightPx: Float = 1f

    private var job: Job? = null
    private var target = 1f

    /** Follows a finger by [deltaPx] and returns how much of it was used. */
    fun follow(deltaPx: Float): Float {
        job?.cancel()
        job = null
        val before = offset
        offset = (before + deltaPx / heightPx).coerceIn(0f, 1f)
        return (offset - before) * heightPx
    }

    /** Whether a sheet let go here at [velocityPx] per second goes away. */
    fun leavesAt(velocityPx: Float): Boolean {
        val heights = velocityPx / heightPx
        val flickedUp = heights < -DismissHeightsPerSecond
        return heights > DismissHeightsPerSecond || (offset > DismissFraction && !flickedUp)
    }

    /** Springs to [to], keeping the speed the finger had. */
    fun settle(to: Float, velocityPx: Float = 0f) {
        // Already on its way there, with a speed worth keeping.
        if (job?.isActive == true && target == to && velocityPx == 0f) return
        job?.cancel()
        target = to
        if (offset == to) return
        job = scope.launch {
            animate(
                initialValue = offset,
                targetValue = to,
                initialVelocity = velocityPx / heightPx,
                animationSpec = if (to == 1f) LeaveSpring else LivingGlassDimens.SheetSpring,
            ) { value, _ ->
                offset = value.coerceIn(0f, 1f)
            }
            offset = to
        }
    }

    private companion object {
        /** No bounce: past the edge of the screen it would show a sliver of the sheet again. */
        val LeaveSpring: SpringSpec<Float> =
            spring(dampingRatio = 1f, stiffness = 420f, visibilityThreshold = 0.001f)
    }
}

/** Lets a drag that starts on the list move the sheet once the list itself has nowhere left to go. */
private class SheetNestedScroll(
    private val motion: SheetMotion,
    private val release: (Float) -> Unit,
) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && available.y < 0f && motion.offset > 0f) {
            Offset(0f, motion.follow(available.y))
        } else {
            Offset.Zero
        }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && available.y > 0f) {
            Offset(0f, motion.follow(available.y))
        } else {
            Offset.Zero
        }

    override suspend fun onPreFling(available: Velocity): Velocity =
        if (motion.offset > 0f) {
            release(available.y)
            available
        } else {
            Velocity.Zero
        }
}

// ---- Back --------------------------------------------------------------------------------------------

/**
 * The back gesture without a dependency on activity-compose. From API 33 the window hands it to a
 * callback; before that, and in apps that have not opted in, it arrives as a key on the focused sheet.
 */
@Composable
private fun PlatformBack(enabled: Boolean, onBack: () -> Unit) {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val view = LocalView.current
    val latest = rememberUpdatedState(onBack)
    DisposableEffect(view) {
        val release = Back33.listen(view) { latest.value() }
        onDispose { release() }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object Back33 {
    /** Returns what to call to stop listening. */
    fun listen(view: View, onBack: () -> Unit): () -> Unit {
        val dispatcher = view.findOnBackInvokedDispatcher() ?: return {}
        val callback = OnBackInvokedCallback { onBack() }
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
        return { dispatcher.unregisterOnBackInvokedCallback(callback) }
    }
}
