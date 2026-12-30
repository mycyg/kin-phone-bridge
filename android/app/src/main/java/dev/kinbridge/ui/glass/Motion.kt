package dev.kinbridge.ui.glass

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

/** True when the person asked for less movement: pictures stand still, changes are short fades. */
val LocalReducedMotion: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

/** The springs of the design book, written with the stiffness and damping they have there (for a mass of one). */
object LivingMotion {
    /** Heavy glass: sheets, menus from below, cards that unfold. */
    val Sheet: SpringSpec<Float> = springOf(273f, 28f)

    /** A drop that slides to what was chosen. */
    val Lens: SpringSpec<Float> = springOf(260f, 24f)

    /** The edge of the drop in the dock that faces where it is going, and the one that follows. */
    val LensLead: SpringSpec<Float> = springOf(289f, 22.4f)
    val LensTrail: SpringSpec<Float> = springOf(169f, 18.2f)

    /** The field and the small bead flying to and fro. */
    val Flight: SpringSpec<Float> = springOf(150f, 23.5f)

    /** What the hand let go of returns to its place. */
    val Release: SpringSpec<Float> = springOf(260f, 28f)

    /** The line of the hour gliding along the day. */
    val Glide: SpringSpec<Float> = springOf(430f, 37f)

    /** Words arriving. */
    val Words: SpringSpec<Float> = springOf(187f, 23.5f)

    /** Leaving is always quicker than coming. */
    const val LeaveMs = 170

    /** The fade that stands in for every movement when less of it is wanted. */
    const val HushMs = 160

    /** How far apart the lines of a list set out, and how many of them do. */
    const val StaggerMs = 26
    const val StaggerMost = 8

    fun springOf(stiffness: Float, damping: Float, threshold: Float = 0.001f): SpringSpec<Float> =
        spring(damping / (2f * sqrt(stiffness)), stiffness, threshold)

    /** The same for the size of something. */
    fun sizes(stiffness: Float, damping: Float): FiniteAnimationSpec<IntSize> =
        spring(damping / (2f * sqrt(stiffness)), stiffness, IntSize.VisibilityThreshold)

    fun <T> hush(): FiniteAnimationSpec<T> = tween(HushMs)
}

/** [spec], or a short fade when less movement is wanted. */
@Composable
@ReadOnlyComposable
internal fun <T> movesBy(spec: AnimationSpec<T>): AnimationSpec<T> =
    if (LocalReducedMotion.current) LivingMotion.hush() else spec

/** What is pulled over its end gives way less and less: [over] in the unit of [size], the length it is measured against. */
fun rubber(over: Float, size: Float): Float =
    if (over == 0f || size <= 0f) 0f else sign(over) * abs(over) * size * 0.55f / (size + 0.55f * abs(over))
