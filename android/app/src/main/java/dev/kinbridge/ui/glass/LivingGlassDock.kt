package dev.kinbridge.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.MovableLight
import dev.kinbridge.ui.art.Touch
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.art.touchOf
import dev.kinbridge.ui.scene.GlassBody
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** One place the dock leads to. [waiting]: how many things there wait for a word; nothing else is counted here. */
@Immutable
data class DockItem(val label: String, val icon: ImageVector, val waiting: Int = 0)

/** From the edge of the dock to the lens. */
private const val DockInset = 6f

/**
 * The capsule at the foot of the screen, with one lens over the place one is in. A touch goes there, a
 * long press opens the small menu of that place, and the lens can be pushed along with a finger.
 *
 * Give it its width through [modifier]; it follows a change of it.
 *
 * @param overPage 1 where a page lies behind it, 0 where the place itself does.
 */
@Composable
fun LivingGlassDock(
    items: List<DockItem>, selectedIndex: Int, onSelect: (Int) -> Unit, onHold: (Int) -> Unit,
    modifier: Modifier = Modifier, overPage: () -> Float = { 0f },
) {
    val colors = LivingGlassTheme.colors
    val haptics = rememberLivingGlassHaptics()
    val scope = rememberCoroutineScope()
    val isReduced = LocalReducedMotion.current
    val lens = remember { DockLens(selectedIndex, items.size, scope) }
    lens.isReduced = isReduced
    LaunchedEffect(selectedIndex) { lens.goTo(selectedIndex) }
    val painter = remember(colors) { DockPainter(colors) }
    val lift = animateFloatAsState(if (lens.isPushed) 1f else 0f, movesBy(LivingMotion.Lens), label = "lens")
    var pressed by remember { mutableIntStateOf(-1) }
    val choose by rememberUpdatedState(onSelect)
    val hold by rememberUpdatedState(onHold)

    Box(
        modifier
            .height(LivingGlassDimens.DockHeight)
            .placeGlass(LivingGlassDimens.RadiusPill, GlassBody.Shell)
            .standsOverAPage(LivingGlassDimens.RadiusPill, share = overPage)
            .drawBehind { inDp { width, height -> painter.paint(this, width, height, lens.left, lens.right, items.size, lift.value) } }
            .pointerInput(items.size) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val inset = DockInset * density
                    val slot = (size.width - 2f * inset) / items.size
                    fun over(x: Float) = ((x - inset) / slot).toInt().coerceIn(items.indices)
                    val first = over(down.position.x)
                    pressed = first
                    val touch = touchOf(down)
                    pressed = -1
                    when (touch) {
                        Touch.TAP -> {
                            if (first != lens.over) haptics.tick()
                            choose(first)
                        }
                        Touch.HOLD -> {
                            haptics.heavyClick()
                            hold(first)
                            do {
                                val changes = awaitPointerEvent().changes
                                changes.forEach { it.consume() }
                            } while (changes.any { it.pressed })
                        }
                        Touch.DRAG -> {
                            val speed = VelocityTracker()
                            // Where the finger took hold of the lens it keeps it.
                            val grip = down.position.x / slot - lens.middle
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                speed.addPointerInputChange(change)
                                val before = lens.over
                                lens.push(change.position.x / slot - grip)
                                if (lens.over != before) haptics.tick()
                            }
                            val landed = lens.land(speed.calculateVelocity().x / slot)
                            if (landed != selectedIndex) choose(landed)
                        }
                        Touch.GONE -> Unit
                    }
                }
            },
    ) {
        Row(Modifier.fillMaxSize().padding(DockInset.dp).selectableGroup()) {
            items.forEachIndexed { index, item ->
                DockSign(
                    item, isHere = if (lens.isPushed) lens.over == index else index == selectedIndex, isPressed = pressed == index,
                    Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics {
                        contentDescription = if (item.waiting > 0) "${item.label}，${item.waiting} 件等你点头" else item.label
                        role = Role.Tab
                        selected = index == selectedIndex
                        onClick { choose(index); true }
                        onLongClick("打开菜单") { hold(index); true }
                    },
                )
            }
        }
    }
}

@Composable
private fun DockSign(item: DockItem, isHere: Boolean, isPressed: Boolean, modifier: Modifier) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val light = animateFloatAsState(if (isHere) 1f else 0f, movesBy(spring(stiffness = 700f)), label = "sign")
    val press = animateFloatAsState(if (isPressed) 0.94f else 1f, movesBy(LivingMotion.Lens), label = "press")
    val tint = lerp(colors.ink2, colors.ink, light.value.coerceIn(0f, 1f))
    Box(modifier, Alignment.Center) {
        Column(
            Modifier.graphicsLayer {
                scaleX = press.value
                scaleY = press.value
            },
            Arrangement.spacedBy(1.dp), Alignment.CenterHorizontally,
        ) {
            GlassIcon(item.icon, tint, 22.dp)
            BasicText(item.label, style = type.small.copy(color = tint, fontSize = 10.5.sp, lineHeight = 14.sp, letterSpacing = 0.02.em), maxLines = 1)
        }
        if (item.waiting > 0) Waits(item.waiting, Modifier.align(Alignment.TopCenter).offset(x = 14.dp, y = (-1).dp))
    }
}

@Composable
private fun Waits(count: Int, modifier: Modifier) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val size = remember { Animatable(0.4f) }
    val spec = movesBy(LivingMotion.Lens)
    LaunchedEffect(Unit) { size.animateTo(1f, spec) }
    Box(
        modifier
            .graphicsLayer {
                scaleX = size.value
                scaleY = size.value
            }
            .defaultMinSize(16.dp, 16.dp)
            .drawBehind { drawRoundRect(colors.lum, cornerRadius = CornerRadius(this.size.height / 2f)) }
            .padding(horizontal = 4.dp),
        Alignment.Center,
    ) {
        BasicText(
            if (count > 9) "9+" else count.toString(),
            style = type.small.withNumerals().copy(
                color = colors.void, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, letterSpacing = 0.em,
            ),
            maxLines = 1,
        )
    }
}

/**
 * The lens as two edges, counted in places: the one that faces where it goes hurries ahead, the other
 * follows, so that it stretches on its way.
 */
@Stable
internal class DockLens(start: Int, private val count: Int, private val scope: CoroutineScope) {
    private val leftEdge = Animatable(start.toFloat())
    private val rightEdge = Animatable(start + 1f)
    var isPushed by mutableStateOf(false)
        private set
    var isReduced = false

    val left: Float get() = leftEdge.value
    val right: Float get() = rightEdge.value
    val middle: Float get() = (left + right) / 2f

    /** The place under the middle of the lens. */
    val over: Int get() = middle.toInt().coerceIn(0, count - 1)

    fun goTo(index: Int) {
        val aim = index.toFloat()
        if (isReduced) return moveTo(aim, LivingMotion.hush(), LivingMotion.hush())
        val goesRight = aim > leftEdge.value
        moveTo(aim, if (goesRight) LivingMotion.LensTrail else LivingMotion.LensLead, if (goesRight) LivingMotion.LensLead else LivingMotion.LensTrail)
    }

    private fun moveTo(aim: Float, left: AnimationSpec<Float>, right: AnimationSpec<Float>) {
        scope.launch { leftEdge.animateTo(aim, left) }
        scope.launch { rightEdge.animateTo(aim + 1f, right) }
    }

    /** The finger wants its middle at [at]. Past the last place it gives way like rubber. */
    fun push(at: Float) {
        isPushed = true
        val free = at.coerceIn(0.5f, count - 0.5f)
        val middle = free + rubber(at - free, 0.8f)
        scope.launch { leftEdge.snapTo(middle - 0.5f) }
        scope.launch { rightEdge.snapTo(middle + 0.5f) }
    }

    /** Let go with [speed] places a second: it lands on the nearest place it was heading for. */
    fun land(speed: Float): Int {
        val landed = landing(middle, speed, count)
        isPushed = false
        goTo(landed)
        return landed
    }
}

internal fun landing(middle: Float, speed: Float, count: Int): Int = (middle - 0.5f + speed * 0.07f).roundToInt().coerceIn(0, count - 1)

/** Paints the light in the dock. Works in dp. */
internal class DockPainter(private val colors: LivingGlassColors) {
    private val floor = MovableLight.straight(0f to colors.lum.copy(alpha = 0.12f), 1f to colors.lum.copy(alpha = 0f))
    private val caustic = MovableLight.round(0f to lerp(colors.lum, colors.spec, 0.4f).copy(alpha = 0.36f), 1f to colors.lum.copy(alpha = 0f))
    private val body = MovableLight.straight(
        0f to colors.spec.copy(alpha = 0.27f), 0.40f to colors.lum.copy(alpha = 0.21f), 0.86f to colors.depth.copy(alpha = 0.36f), 1f to colors.depth.copy(alpha = 0.36f),
    )
    private val edge = MovableLight.straight(0f to colors.spec.copy(alpha = 0.66f), 0.16f to colors.spec.copy(alpha = 0.22f), 1f to colors.spec.copy(alpha = 0.18f))
    private val glow = Glow(colors.lum)
    private val hair = Stroke(1f)

    /** [left] and [right] are the edges of the lens, counted in places. [lift] is 1 while a finger holds it. */
    fun paint(scope: DrawScope, width: Float, height: Float, left: Float, right: Float, count: Int, lift: Float) = with(scope) {
        val slot = (width - 2f * DockInset) / count
        val x = DockInset + left * slot
        val wide = ((right - left) * slot).coerceAtLeast(24f)
        val middle = x + wide / 2f
        val dock = CornerRadius(height / 2f)
        drawRoundRect(floor.along(0f, height, 0f, height * 0.62f), cornerRadius = dock, size = Size(width, height))
        drawRoundRect(caustic.around(middle, height * 1.08f, width * 0.24f, height * 0.58f), cornerRadius = dock, size = Size(width, height))

        val grow = 1.4f * lift
        val top = DockInset - grow
        val tall = height - 2f * top
        val round = CornerRadius(tall / 2f)
        drawGlow(glow, middle, height / 2f, wide * 0.5f + 15f, 0.20f + 0.10f * lift)
        val lens = Size(wide, tall)
        drawRoundRect(body.along(middle - tall * 0.07f, top, middle + tall * 0.07f, top + tall), Offset(x, top), lens, round, alpha = 1f)
        if (lift > 0f) drawRoundRect(colors.spec, Offset(x, top), lens, round, alpha = 0.08f * lift)
        drawRoundRect(edge.along(0f, top, 0f, top + tall), Offset(x + 0.5f, top + 0.5f), Size(wide - 1f, tall - 1f), CornerRadius(tall / 2f - 0.5f), style = hair)
    }
}
