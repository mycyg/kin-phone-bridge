package dev.kinbridge.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Sizes and springs every page shares. */
object LivingGlassDimens {
    // Space.
    val Space4: Dp = 4.dp
    val Space8: Dp = 8.dp
    val Space12: Dp = 12.dp
    val Space16: Dp = 16.dp
    val Space24: Dp = 24.dp
    val Space32: Dp = 32.dp
    val Space48: Dp = 48.dp
    val Space72: Dp = 72.dp

    // Concentric corners: each step in equals the gap between the two edges.
    // sheet 32 -(8)-> plane 24 -(8)-> block 16 -(6)-> control 10 -(4)-> mark 6
    val RadiusSheet: Dp = 32.dp
    val RadiusCard: Dp = 26.dp
    val RadiusPlane: Dp = 24.dp
    val RadiusMenu: Dp = 20.dp
    val RadiusBlock: Dp = 16.dp
    val RadiusControl: Dp = 10.dp
    val RadiusMark: Dp = 6.dp
    val RadiusPill: Dp = 999.dp

    // Touch.
    val MinTouchTarget: Dp = 44.dp
    val MenuRowHeight: Dp = 52.dp
    val DockHeight: Dp = 60.dp
    val SwitchWidth: Dp = 52.dp
    val SwitchHeight: Dp = 31.dp
    val SwitchThumb: Dp = 23.dp

    // These springs mostly drive fractions of a width or a height. The stock threshold of 0.01 would
    // end such a move with a visible jump of one hundredth of the way.
    private const val Rest = 0.001f

    /** Heavy glass. */
    val SheetSpring: SpringSpec<Float> =
        spring(stiffness = 273f, dampingRatio = 0.86f, visibilityThreshold = Rest)

    /** Words arriving in a conversation. */
    val DialogueSpring: SpringSpec<Float> =
        spring(stiffness = 187f, dampingRatio = 0.86f, visibilityThreshold = Rest)

    /** A drop that slides. */
    val LensSpring: SpringSpec<Float> =
        spring(stiffness = 260f, dampingRatio = 0.74f, visibilityThreshold = Rest)

    /** Small and light. */
    val MenuSpring: SpringSpec<Float> =
        spring(stiffness = 340f, dampingRatio = 0.78f, visibilityThreshold = Rest)
}
