package dev.kinbridge.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LocalLivingGlassColors
import dev.kinbridge.ui.theme.LocalLivingGlassTypography
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val DisabledAlpha = 0.42f
private const val PressedScale = 0.97f

// ---- Switch ------------------------------------------------------------------------------------------

/** On or off. The drop of light sits at one end of its hollow and slides to the other. */
@Composable
fun LivingGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
) {
    val colors = LocalLivingGlassColors.current
    val towardsEnd = towardsEnd()
    val interactions = remember { MutableInteractionSource() }
    val progress = animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = LivingGlassDimens.LensSpring,
        label = "switch",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .toggleable(
                value = checked,
                interactionSource = interactions,
                indication = remember(colors.accent) {
                    GlassIndication(colors.accent, LivingGlassDimens.RadiusPill)
                },
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .labelled(contentDescription)
            .defaultMinSize(LivingGlassDimens.SwitchWidth, LivingGlassDimens.MinTouchTarget)
            .graphicsLayer { alpha = if (enabled) 1f else DisabledAlpha },
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .size(LivingGlassDimens.SwitchWidth, LivingGlassDimens.SwitchHeight)
                .glassWell(colors, LivingGlassDimens.RadiusPill),
        ) {
            Spacer(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = .46f * progress.value.coerceIn(0f, 1f) }
                    .drawBehind { drawRect(colors.lum) },
            )
            Box(
                Modifier
                    .padding(horizontal = SwitchInset)
                    .size(LivingGlassDimens.SwitchThumb)
                    .graphicsLayer { translationX = towardsEnd * progress.value * SwitchTravel.toPx() }
                    .glassDroplet(colors),
            )
        }
    }
}

private val SwitchInset: Dp = (LivingGlassDimens.SwitchHeight - LivingGlassDimens.SwitchThumb) / 2
private val SwitchTravel: Dp =
    LivingGlassDimens.SwitchWidth - LivingGlassDimens.SwitchThumb - SwitchInset * 2

// ---- Segmented and tabs ------------------------------------------------------------------------------

/** A few choices side by side in one hollow, with a single lens over the chosen one. */
@Composable
fun LivingGlassSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (options.isEmpty()) return
    val colors = LocalLivingGlassColors.current
    val towardsEnd = towardsEnd()
    val position = animateFloatAsState(
        targetValue = selectedIndex.coerceIn(options.indices).toFloat(),
        animationSpec = LivingGlassDimens.LensSpring,
        label = "segmented",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(LivingGlassDimens.MinTouchTarget)
            .graphicsLayer { alpha = if (enabled) 1f else DisabledAlpha }
            .glassWell(colors, LivingGlassDimens.RadiusPill),
    ) {
        Box(
            Modifier
                .fillMaxWidth(1f / options.size)
                .fillMaxHeight()
                .graphicsLayer { translationX = towardsEnd * position.value * size.width }
                .padding(LivingGlassDimens.Space4)
                .glassLens(colors, LivingGlassDimens.RadiusPill),
        )
        ChoiceRow(options, selectedIndex, onSelect, enabled, Role.RadioButton, LivingGlassDimens.RadiusPill)
    }
}

/** Pages of one place. The light is a line under the word, and it slides. */
@Composable
fun LivingGlassTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val colors = LocalLivingGlassColors.current
    val towardsEnd = towardsEnd()
    val position = animateFloatAsState(
        targetValue = selectedIndex.coerceIn(tabs.indices).toFloat(),
        animationSpec = LivingGlassDimens.LensSpring,
        label = "tabs",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(LivingGlassDimens.MinTouchTarget)
            .drawBehind {
                val y = size.height - 0.5.dp.toPx()
                drawLine(colors.ink, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), alpha = 0.11f)
            },
    ) {
        Box(
            Modifier
                .fillMaxWidth(1f / tabs.size)
                .fillMaxHeight()
                .graphicsLayer { translationX = towardsEnd * position.value * size.width }
                .drawBehind {
                    val y = size.height - 1.5.dp.toPx()
                    val half = size.width * 0.22f
                    val from = Offset(center.x - half, y)
                    val to = Offset(center.x + half, y)
                    drawLine(colors.lum, from, to, 8.dp.toPx(), StrokeCap.Round, alpha = 0.14f)
                    drawLine(colors.lum, from, to, 2.dp.toPx(), StrokeCap.Round)
                },
        )
        ChoiceRow(tabs, selectedIndex, onSelect, true, Role.Tab, LivingGlassDimens.RadiusControl)
    }
}

@Composable
private fun ChoiceRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    enabled: Boolean,
    role: Role,
    cornerRadius: Dp,
) {
    val colors = LocalLivingGlassColors.current
    val type = LocalLivingGlassTypography.current
    val indication = remember(colors.accent, cornerRadius) { GlassIndication(colors.accent, cornerRadius) }
    Row(Modifier.fillMaxWidth().fillMaxHeight().selectableGroup()) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .selectable(
                        selected = selected,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = indication,
                        enabled = enabled,
                        role = role,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = if (role == Role.Tab) 2.dp else LivingGlassDimens.Space8),
            ) {
                BasicText(
                    text = label,
                    style = type.label.copy(
                        fontFamily = if (role == Role.Tab) type.displayFamily else type.chromeFamily,
                        color = if (selected) colors.ink else colors.ink2,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ---- Stepper -----------------------------------------------------------------------------------------

/** One whole number, one step at a time. */
@Composable
fun LivingGlassStepper(
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    range: IntRange = 0..Int.MAX_VALUE,
    step: Int = 1,
    enabled: Boolean = true,
    label: (Int) -> String = { it.toString() },
    decreaseLabel: String = "Decrease",
    increaseLabel: String = "Increase",
) {
    require(step > 0) { "step must be positive" }
    val colors = LocalLivingGlassColors.current
    val type = LocalLivingGlassTypography.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .graphicsLayer { alpha = if (enabled) 1f else DisabledAlpha }
            .glassWell(colors, LivingGlassDimens.RadiusPill),
    ) {
        StepKey(false, decreaseLabel, enabled, atEnd = value <= range.first) {
            // Compared as a distance, so a range that ends at Int.MIN_VALUE cannot wrap round.
            val room = value.toLong() - range.first
            onValueChange(if (room > step) value - step else range.first)
        }
        BasicText(
            text = label(value),
            style = type.body.withNumerals().copy(color = colors.ink, textAlign = TextAlign.Center),
            maxLines = 1,
            modifier = Modifier.defaultMinSize(minWidth = LivingGlassDimens.MinTouchTarget),
        )
        StepKey(true, increaseLabel, enabled, atEnd = value >= range.last) {
            val room = range.last.toLong() - value
            onValueChange(if (room > step) value + step else range.last)
        }
    }
}

/** [atEnd]: there is nothing further this way. Dimmed here only then; the stepper dims itself. */
@Composable
private fun StepKey(
    isPlus: Boolean,
    description: String,
    enabled: Boolean,
    atEnd: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalLivingGlassColors.current
    Box(
        Modifier
            .size(LivingGlassDimens.MinTouchTarget)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = remember(colors.accent) {
                    GlassIndication(colors.accent, LivingGlassDimens.RadiusPill)
                },
                enabled = enabled && !atEnd,
                role = Role.Button,
                onClick = onClick,
            )
            .labelled(description)
            .graphicsLayer { alpha = if (enabled && atEnd) DisabledAlpha else 1f }
            .drawBehind {
                val half = 5.5.dp.toPx()
                val width = 1.5.dp.toPx()
                drawLine(
                    colors.ink,
                    Offset(center.x - half, center.y),
                    Offset(center.x + half, center.y),
                    width,
                    StrokeCap.Round,
                )
                if (isPlus) {
                    drawLine(
                        colors.ink,
                        Offset(center.x, center.y - half),
                        Offset(center.x, center.y + half),
                        width,
                        StrokeCap.Round,
                    )
                }
            },
    )
}

// ---- Slider ------------------------------------------------------------------------------------------

private val SliderThumb: Dp = 26.dp
private val SliderTrack: Dp = 10.dp

/**
 * A value along a line. The drop follows the finger exactly; with [steps] the value settles on the
 * nearest of [steps] + 2 stops, both ends included.
 */
@Composable
fun LivingGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    contentDescription: String? = null,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    require(valueRange.endInclusive > valueRange.start) { "valueRange must not be empty" }
    require(steps >= 0) { "steps must not be negative" }
    val colors = LocalLivingGlassColors.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val towardsEnd = towardsEnd()
    val thumbPx = with(LocalDensity.current) { SliderThumb.toPx() }
    val widthPx = remember { mutableIntStateOf(0) }
    val fingerPx = remember { mutableFloatStateOf(0f) }

    val span = valueRange.endInclusive - valueRange.start
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val latestFraction = rememberUpdatedState(fraction)
    val latestChange = rememberUpdatedState(onValueChange)
    val latestFinished = rememberUpdatedState(onValueChangeFinished)

    fun travel(): Float = (widthPx.intValue - thumbPx).coerceAtLeast(1f)

    fun valueAt(px: Float): Float {
        val raw = (px / travel()).coerceIn(0f, 1f)
        val settled = if (steps == 0) raw else (raw * (steps + 1)).roundToInt() / (steps + 1f)
        return valueRange.start + span * settled
    }

    val dragState = rememberDraggableState { delta ->
        fingerPx.floatValue += delta * towardsEnd
        latestChange.value(valueAt(fingerPx.floatValue))
    }

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .fillMaxWidth()
            .height(LivingGlassDimens.MinTouchTarget)
            .onSizeChanged { widthPx.intValue = it.width }
            .semantics {
                if (contentDescription != null) this.contentDescription = contentDescription
                progressBarRangeInfo =
                    ProgressBarRangeInfo(value.coerceIn(valueRange), valueRange, steps)
                if (enabled) {
                    setProgress { target ->
                        val wanted = (target.coerceIn(valueRange) - valueRange.start) / span
                        latestChange.value(valueAt(wanted * travel()))
                        latestFinished.value?.invoke()
                        true
                    }
                } else {
                    disabled()
                }
            }
            .pointerInput(enabled, valueRange, steps, isRtl, thumbPx) {
                if (!enabled) return@pointerInput
                detectTapGestures { at ->
                    val fromStart = if (isRtl) size.width - at.x else at.x
                    latestChange.value(valueAt(fromStart - thumbPx / 2f))
                    latestFinished.value?.invoke()
                }
            }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                enabled = enabled,
                onDragStarted = { fingerPx.floatValue = latestFraction.value * travel() },
                onDragStopped = { latestFinished.value?.invoke() },
            )
            .graphicsLayer { alpha = if (enabled) 1f else DisabledAlpha },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(SliderTrack)
                .glassWell(colors, LivingGlassDimens.RadiusPill)
                .drawWithCache {
                    val light = lerp(colors.lum, colors.spec, 0.30f)
                    onDrawBehind {
                        val reach = thumbPx / 2f + fraction * (size.width - thumbPx)
                        val left = if (isRtl) size.width - reach else 0f
                        drawRoundRect(
                            color = light,
                            topLeft = Offset(left, 0f),
                            size = Size(reach, size.height),
                            cornerRadius = CornerRadius(size.height / 2f),
                            alpha = 0.82f,
                        )
                    }
                },
        )
        Box(
            Modifier
                .size(SliderThumb)
                .graphicsLayer {
                    translationX = towardsEnd * fraction * (widthPx.intValue - size.width).coerceAtLeast(0f)
                }
                .glassDroplet(colors),
        )
    }
}

// ---- Button ------------------------------------------------------------------------------------------

/** KEY stands on the glass, SOLID is the one main action of a screen, BARE is only its words. */
enum class GlassButtonStyle { KEY, SOLID, BARE }

@Composable
fun LivingGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: GlassButtonStyle = GlassButtonStyle.KEY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val colors = LocalLivingGlassColors.current
    val type = LocalLivingGlassTypography.current
    val tint = when {
        style == GlassButtonStyle.SOLID -> colors.onSolid
        danger -> colors.danger
        style == GlassButtonStyle.BARE -> colors.accent
        else -> colors.ink
    }
    LivingGlassButton(onClick, modifier, style, enabled) {
        if (icon != null) {
            GlassIcon(icon, tint, Modifier.size(20.dp))
            Spacer(Modifier.width(LivingGlassDimens.Space8))
        }
        BasicText(
            text = text,
            style = type.label.copy(color = tint, textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The same button around any content. */
@Composable
fun LivingGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: GlassButtonStyle = GlassButtonStyle.KEY,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalLivingGlassColors.current
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) PressedScale else 1f,
        animationSpec = LivingGlassDimens.LensSpring,
        label = "press",
    )
    val surface = when (style) {
        GlassButtonStyle.KEY -> Modifier.glassKey(colors, LivingGlassDimens.RadiusPill)
        GlassButtonStyle.SOLID -> Modifier.glassSolidAction(colors, LivingGlassDimens.RadiusPill)
        GlassButtonStyle.BARE -> Modifier
    }
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
        modifier = modifier
            .defaultMinSize(LivingGlassDimens.MinTouchTarget, LivingGlassDimens.MinTouchTarget)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = if (enabled) 1f else DisabledAlpha
            }
            .then(surface)
            .clickable(
                interactionSource = interactions,
                indication = remember(colors.accent) {
                    GlassIndication(colors.accent, LivingGlassDimens.RadiusPill)
                },
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = if (style == GlassButtonStyle.BARE) 12.dp else 20.dp),
    )
}

// ---- Shared ------------------------------------------------------------------------------------------

/** 1 where the text runs left to right, -1 where it runs the other way. */
@Composable
internal fun towardsEnd(): Float = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f

private fun Modifier.labelled(description: String?): Modifier =
    if (description == null) this else semantics { contentDescription = description }

/** A round drop of lit glass: bright under the light, a caustic at the foot. */
internal fun Modifier.glassDroplet(colors: LivingGlassColors): Modifier = drawWithCache {
    val radius = (size.minDimension / 2f).coerceAtLeast(0.5f)
    val middle = Offset(size.width / 2f, size.height / 2f)
    val body = Brush.radialGradient(
        0.00f to colors.spec,
        0.52f to lerp(colors.lum, colors.spec, 0.62f),
        1.00f to lerp(colors.lum, colors.depth, 0.16f),
        center = Offset(middle.x, middle.y - radius * 0.34f),
        radius = radius * 1.36f,
    )
    val foot = Brush.radialGradient(
        0f to colors.spec.copy(alpha = 0.72f),
        1f to colors.spec.copy(alpha = 0f),
        center = Offset(middle.x, middle.y + radius * 0.62f),
        radius = radius * 0.62f,
    )
    val lineWidth = 0.75.dp.toPx()
    val line = Stroke(lineWidth)
    val lineRadius = (radius - lineWidth / 2f).coerceAtLeast(0f)
    onDrawBehind {
        drawCircle(body, radius, middle)
        drawCircle(foot, radius, middle)
        drawCircle(colors.spec, lineRadius, middle, alpha = 0.70f, style = line)
    }
}

/**
 * How glass answers: a wash of light under a finger or a pointer, and a ring for whoever moves by
 * keyboard or switch. Drawn without recomposition.
 */
internal class GlassIndication(
    private val light: Color,
    private val cornerRadius: Dp,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        GlassIndicationNode(interactionSource, light, cornerRadius)

    override fun equals(other: Any?): Boolean =
        other is GlassIndication && other.light == light && other.cornerRadius == cornerRadius

    override fun hashCode(): Int = 31 * light.hashCode() + cornerRadius.hashCode()
}

private class GlassIndicationNode(
    private val interactions: InteractionSource,
    private val light: Color,
    private val cornerRadius: Dp,
) : Modifier.Node(), DrawModifierNode {
    private var presses = 0
    private var hovers = 0
    private var focuses = 0
    private lateinit var focusStroke: Stroke

    override fun onAttach() {
        focusStroke = Stroke(with(requireDensity()) { 2.dp.toPx() })
        coroutineScope.launch {
            interactions.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses--
                    is HoverInteraction.Enter -> hovers++
                    is HoverInteraction.Exit -> hovers--
                    is FocusInteraction.Focus -> focuses++
                    is FocusInteraction.Unfocus -> focuses--
                    else -> return@collect
                }
                invalidateDraw()
            }
        }
    }

    override fun onDetach() {
        presses = 0
        hovers = 0
        focuses = 0
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val wash = if (presses > 0) 0.12f else if (hovers > 0) 0.06f else 0f
        if (wash > 0f) {
            val r = insetRadius(cornerRadius.toPx(), size, 0f)
            drawRoundRect(light, cornerRadius = CornerRadius(r), alpha = wash)
        }
        if (focuses > 0) {
            val width = focusStroke.width
            val inset = width / 2f
            drawRoundRect(
                color = light,
                topLeft = Offset(inset, inset),
                size = Size(abs(size.width - width), abs(size.height - width)),
                cornerRadius = CornerRadius(insetRadius(cornerRadius.toPx(), size, inset)),
                style = focusStroke,
            )
        }
    }
}
