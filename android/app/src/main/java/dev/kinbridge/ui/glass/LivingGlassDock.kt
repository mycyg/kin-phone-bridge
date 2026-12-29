package dev.kinbridge.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.scene.FloatSource
import dev.kinbridge.ui.scene.GlassBeadCanvas
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LocalLivingGlassColors
import dev.kinbridge.ui.theme.LocalLivingGlassTypography
import dev.kinbridge.ui.theme.LocalSurfaceMode
import dev.kinbridge.ui.theme.SurfaceMode

/** LINE: the capsule has the whole width. BEAD: it draws in to its start and the bead sits at the end. */
enum class DockPosture { LINE, BEAD }

/**
 * One place the dock leads to.
 *
 * @property needsApproval shows a dot: something there is waiting for a yes or a no.
 */
@Immutable
data class DockItem(
    val label: String,
    val icon: ImageVector,
    val needsApproval: Boolean = false,
)

private const val DockItemCount = 4
private const val DockLongPressMs = 430L
private val BeadSize: Dp = 56.dp
private val BeadGap: Dp = 10.dp

/**
 * The floating capsule at the foot of the screen, with one lens over the place one is in.
 *
 * @param beadOpen how far the small bead's light is open, 0..1. Read while drawing, so it may change
 * every frame without recomposing the dock.
 * @param onLongPress called with the index of the item after 430 ms.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LivingGlassDock(
    items: List<DockItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    posture: DockPosture = DockPosture.LINE,
    onLongPress: ((Int) -> Unit)? = null,
    onBeadClick: () -> Unit = {},
    beadOpen: FloatSource = FloatSource { 0f },
    beadLabel: String = "Talk",
    approvalLabel: String = "Needs approval",
    rimAngleDeg: Float = DefaultRimAngleDeg,
    surfaceMode: SurfaceMode = LocalSurfaceMode.current,
    haptics: LivingGlassHaptics? = null,
) {
    require(items.size == DockItemCount) { "The dock holds $DockItemCount items, not ${items.size}" }
    val colors = LocalLivingGlassColors.current
    val type = LocalLivingGlassTypography.current
    val towardsEnd = towardsEnd()

    val lens = animateFloatAsState(
        targetValue = selectedIndex.coerceIn(items.indices).toFloat(),
        animationSpec = LivingGlassDimens.LensSpring,
        label = "dock-lens",
    )
    val seat = animateFloatAsState(
        targetValue = if (posture == DockPosture.BEAD) 1f else 0f,
        animationSpec = LivingGlassDimens.SheetSpring,
        label = "dock-seat",
    )
    val widthPx = remember { mutableIntStateOf(0) }
    val beadShows by remember { derivedStateOf { seat.value > 0.01f } }

    val platformTouch = LocalViewConfiguration.current
    val dockTouch = remember(platformTouch) { DockTouch(platformTouch) }
    val indication = remember(colors.accent) { GlassIndication(colors.accent, LivingGlassDimens.RadiusPill) }

    Box(modifier.fillMaxWidth().height(LivingGlassDimens.DockHeight)) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .onSizeChanged { widthPx.intValue = it.width }
                .graphicsLayer {
                    transformOrigin = TransformOrigin(if (towardsEnd > 0) 0f else 1f, .5f)
                    scaleX = capsuleScale(widthPx.intValue, (BeadSize + BeadGap).toPx(), seat.value)
                }
                .livingGlassSurface(
                    colors = colors,
                    surfaceMode = surfaceMode,
                    rimAngleDeg = rimAngleDeg,
                    cornerRadius = LivingGlassDimens.RadiusPill,
                    isFloating = true,
                ),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(1f / DockItemCount)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = towardsEnd * lens.value * size.width }
                    .padding(5.dp)
                    .glassLens(colors, LivingGlassDimens.RadiusPill),
            )
            CompositionLocalProvider(LocalViewConfiguration provides dockTouch) {
                Row(Modifier.fillMaxWidth().fillMaxHeight().selectableGroup()) {
                    items.forEachIndexed { index, item ->
                        val isSelected = index == selectedIndex
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = indication,
                                    role = Role.Tab,
                                    onLongClick = onLongPress?.let { callback -> { callback(index) } },
                                    onClick = {
                                        if (!isSelected) haptics?.tick()
                                        onSelect(index)
                                    },
                                )
                                .semantics { selected = isSelected },
                        ) {
                            val tint = if (isSelected) colors.ink else colors.ink2
                            Column(
                                // Keep labels and icons at their natural aspect as the hit zones narrow.
                                modifier = Modifier.graphicsLayer {
                                    scaleX = 1f / capsuleScale(widthPx.intValue, (BeadSize + BeadGap).toPx(), seat.value)
                                },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Box {
                                    GlassIcon(item.icon, tint, Modifier.size(22.dp))
                                    if (item.needsApproval) {
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 4.dp, y = (-2).dp)
                                                .size(8.dp)
                                                .background(colors.warn, CircleShape)
                                                .semantics { contentDescription = approvalLabel },
                                        )
                                    }
                                }
                                BasicText(
                                    text = item.label,
                                    style = type.small.copy(color = tint),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (beadShows) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .size(BeadSize)
                    .graphicsLayer {
                        val t = seat.value
                        alpha = t.coerceIn(0f, 1f)
                        scaleX = 0.6f + 0.4f * t
                        scaleY = 0.6f + 0.4f * t
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = indication,
                        enabled = posture == DockPosture.BEAD,
                        role = Role.Button,
                        onClick = {
                            haptics?.click()
                            onBeadClick()
                        },
                    )
                    .semantics { contentDescription = beadLabel },
            ) {
                GlassBeadCanvas(
                    modifier = Modifier.size(BeadSize),
                    beadOpen = beadOpen,
                    rimAngleDeg = rimAngleDeg,
                    colors = colors,
                )
            }
        }
    }
}

/** The platform's touch settings with the dock's own, slightly quicker long press. */
private class DockTouch(platform: ViewConfiguration) : ViewConfiguration by platform {
    override val longPressTimeoutMillis: Long = DockLongPressMs
}

private fun capsuleScale(width: Int, seatPx: Float, progress: Float): Float =
    if (width <= 0) 1f else 1f - (seatPx / width).coerceAtMost(.5f) * progress.coerceIn(0f, 1f)
