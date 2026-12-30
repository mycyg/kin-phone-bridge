package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.kinbridge.ui.art.keepsTime
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.art.rememberArtTime
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.BeadInRing
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LocalGlassScene
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.glass.ShellSpace
import dev.kinbridge.ui.glass.SmallBeadPainter
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.paneFoot
import dev.kinbridge.ui.glass.risingGlass
import dev.kinbridge.ui.scene.FloatSource
import dev.kinbridge.ui.scene.GlassBeadSpot
import dev.kinbridge.ui.scene.GlassSceneState
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.keepLastLine
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Below the bead there is room for so much glass with words. */
private val Panel = 196.dp

/**
 * One talks aloud: everything else has stepped back, and there is only her bead and one line of what is said. From Presence the bead itself comes
 * into the middle; over a page a picture of it grows out of the small one beside the dock. With less movement either stays where it is.
 */
@Composable
internal fun AloudLayer(ear: Ear, isAtHome: Boolean, share: () -> Float, onEnd: () -> Unit) {
    var last by remember { mutableStateOf(Aloud.ASKS) }
    ear.phase?.let { last = it }
    val shell = LocalShellSpace.current
    val scene = LocalGlassScene.current
    // Decided once: a page does not change while one talks.
    val home = remember(scene) { scene?.takeIf { isAtHome && it.isShaderRefracting }?.bead }
    val isQuiet = LocalReducedMotion.current
    val room = remember { Room() }
    val held = heldByBack(ear.phase != null, onEnd)
    if (scene != null && home != null) ComesToTheMiddle(scene, home, room, share)
    Box(
        Modifier
            .fillMaxSize()
            .layout { all, screen ->
                val size = IntSize(screen.maxWidth, screen.maxHeight)
                val middle = middleOf(size, shell.head.toPx(), (Panel + paneFoot(shell)).toPx())
                val hangs = home?.let { Rect(Offset(it.x, it.y), it.radius) }
                room.bead = hangs?.takeIf { isQuiet } ?: middle
                room.from = hangs ?: if (isAtHome || isQuiet) room.bead else besideTheDock(size, shell)
                val whole = all.measure(screen)
                layout(whole.width, whole.height) { whole.place(0, 0) }
            }
            .graphicsLayer { alpha = share().coerceIn(0f, 1f) * (1f - 0.5f * held()) }
            .pointerInput(ear) { detectTapGestures { ear.tap() } }
            .semantics { paneTitle = "和 Kin 说话" },
    ) {
        if (home == null) Spacer(Modifier.matchParentSize().hidesItsEdges().risingGlass(0.dp) { share() }) else Dusk()
        Bead(last, room, isPainted = home == null, share, ear::tap)
        Caption(ear, last, onEnd, Modifier.align(Alignment.BottomCenter).padding(bottom = paneFoot(shell)))
    }
}

/** Where the bead stands while one talks, and where it comes from, in px. */
private class Room {
    var bead = Rect.Zero
    var from = Rect.Zero
}

private fun middleOf(screen: IntSize, head: Float, foot: Float): Rect {
    val high = screen.height - head - foot
    return Rect(Offset(screen.width / 2f, head + high * 0.50f), min(screen.width * 0.40f, high * 0.40f))
}

private fun Density.besideTheDock(screen: IntSize, shell: ShellSpace): Rect {
    val ring = LivingGlassDimens.DockHeight.toPx()
    val dock = min(screen.width - 2f * shell.edge.toPx(), ShellSpace.WidestDock.toPx())
    return Rect(Offset((screen.width + dock - ring) / 2f, screen.height - shell.dockFoot.toPx() - ring / 2f), ring * BeadInRing)
}

/** Glass over the whole screen has no rim one could see. */
private fun Modifier.hidesItsEdges() = layout { glass, screen ->
    val more = 3.dp.roundToPx()
    val whole = glass.measure(Constraints.fixed(screen.maxWidth + 2 * more, screen.maxHeight + 2 * more))
    layout(screen.maxWidth, screen.maxHeight) { whole.place(-more, -more) }
}

/** The glass in the place itself goes to the middle and grows; when it is over it goes back to where it hung. */
@Composable
private fun ComesToTheMiddle(scene: GlassSceneState, home: GlassBeadSpot, room: Room, share: () -> Float) {
    DisposableEffect(scene, home) {
        val words = scene.beadWords
        scene.beadWords = FloatSource { words.get() * (1f - share().coerceIn(0f, 1f)) }
        onDispose {
            scene.beadWords = words
            scene.bead = home
        }
    }
    Spacer(
        Modifier.layout { nothing, _ ->
            val way = share()
            val to = room.bead
            if (to != Rect.Zero) scene.bead = GlassBeadSpot(lerp(home.x, to.center.x, way), lerp(home.y, to.center.y, way), lerp(home.radius, to.width / 2f, way))
            val none = nothing.measure(Constraints.fixed(0, 0))
            layout(0, 0) { none.place(0, 0) }
        },
    )
}

/** What is left of the page behind the words goes under. */
@Composable
private fun Dusk() {
    val colors = LivingGlassTheme.colors
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val ends = arrayOf(0f to colors.void.copy(alpha = 0f), 1f to colors.void.copy(alpha = 0.62f))
            val foot = Brush.verticalGradient(*ends, startY = size.height * 0.46f, endY = size.height * 0.86f)
            onDrawBehind { drawRect(foot) }
        },
    )
}

private const val Rings = 4
private const val Lives = 3.4f

/** In so many steps a ring grows from a hair to a line. */
private const val Fine = 8

/** While you speak rings run towards her; while she speaks they run out from her. */
@Composable
private fun Bead(phase: Aloud, room: Room, isPainted: Boolean, share: () -> Float, onTap: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val scene = LocalGlassScene.current
    val painter = remember(colors) { SmallBeadPainter(colors) }
    val listens = animateFloatAsState(if (phase == Aloud.LISTENS) 1f else 0f, tween(420), label = "listens")
    val speaks = animateFloatAsState(if (phase == Aloud.SPEAKS) 1f else 0f, tween(420), label = "speaks")
    val isQuiet = LocalReducedMotion.current
    val time = rememberArtTime(60, if (isQuiet) 0f else 1f)
    val light = remember(colors) { mix(colors.lum, colors.spec, 0.45f) }
    Spacer(
        Modifier
            .fillMaxSize()
            .keepsTime(time)
            .drawWithCache {
                val lines = Array(Fine + 1) { Stroke((0.8f + 1.8f * it / Fine).dp.toPx()) }
                onDrawBehind {
                    val way = share()
                    val from = room.from
                    val to = room.bead
                    val middle = Offset(lerp(from.center.x, to.center.x, way), lerp(from.center.y, to.center.y, way))
                    val radius = lerp(from.width, to.width, way) / 2f
                    val comes = listens.value
                    val goes = speaks.value
                    if (comes + goes > 0.01f) for (i in 0 until Rings) {
                        val p = (time.seconds / Lives + i.toFloat() / Rings) % 1f
                        val soft = sin(PI.toFloat() * p) * (0.35f + 0.65f * p)
                        if (comes > 0.01f) drawCircle(colors.spec, radius * (1.03f + (1f - p) * 0.42f), middle, 0.50f * soft * comes, lines[(soft * Fine).toInt()])
                        val loud = (1f - p).pow(1.6f) * min(1f, p * 9f)
                        val far = 1f - (1f - p).pow(1.5f)
                        if (goes > 0.01f) drawCircle(light, radius * (1.03f + far * 0.42f), middle, 0.56f * loud * goes, lines[(loud * Fine).toInt()])
                    }
                    if (isPainted) drawContext.canvas.run {
                        save()
                        scale(density, density)
                        painter.bead(this@onDrawBehind, middle.x / density, middle.y / density, radius / density, scene?.portrait)
                        restore()
                    }
                }
            },
    )
    Spacer(
        Modifier
            .layout { key, _ ->
                val to = room.bead
                val all = key.measure(Constraints.fixed(to.width.roundToInt().coerceAtLeast(1), to.height.roundToInt().coerceAtLeast(1)))
                layout(all.width, all.height) { all.place(to.left.roundToInt(), to.top.roundToInt()) }
            }
            .semantics {
                contentDescription = "Kin"
                role = Role.Button
                onClick(if (phase == Aloud.LISTENS) "我说完了" else "让她停下") { onTap(); true }
            },
    )
}

@Composable
private fun Caption(ear: Ear, phase: Aloud, onEnd: () -> Unit, modifier: Modifier) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val isYourTurn = phase == Aloud.LISTENS || phase == Aloud.ASKS
    Column(
        modifier.padding(horizontal = 14.dp).widthIn(max = ShellSpace.WidestDock).fillMaxWidth().risingGlass(28.dp).pointerInput(Unit) { detectTapGestures { } }
            .padding(start = 12.dp, top = 16.dp, end = 12.dp, bottom = 12.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 104.dp).padding(horizontal = 14.dp),
            Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            if (ear.yours.isNotEmpty() && !isYourTurn) {
                // Large until she answers; then hers are the words to look at.
                val isLast = ear.hers.isEmpty()
                val hand = if (isLast) type.body.copy(fontSize = 17.sp, lineHeight = 25.sp, color = colors.ink) else type.label.copy(color = colors.ink2)
                BasicText(ear.yours, style = hand.copy(textAlign = TextAlign.Center), maxLines = if (isLast) 4 else 1, overflow = TextOverflow.Ellipsis)
            }
            if (isYourTurn || ear.hers.isNotEmpty()) Spoken(if (isYourTurn) "我在听，说完了点一下珠子。" else ear.hers, isHint = isYourTurn)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            val isMine = isYourTurn || phase == Aloud.CATCHES
            val isOn = phase == Aloud.LISTENS || phase == Aloud.SPEAKS || phase == Aloud.THINKS
            Box(
                Modifier.size(48.dp).graphicsLayer { alpha = if (isOn) 1f else 0.4f }.glassKey(colors, 24.dp).glassClickable(24.dp, isOn, ear::tap)
                    .semantics { contentDescription = if (isMine) "我说完了" else "让她停下" },
                Alignment.Center,
            ) { GlassIcon(if (isMine) GlassIcons.Check else GlassIcons.Stop, colors.ink, 20.dp) }
            BasicText(
                phase.says, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                type.label.copy(color = colors.ink2, textAlign = TextAlign.Center),
            )
            LivingGlassButton("结束", onEnd, style = GlassButtonStyle.SOLID)
        }
    }
}

/** One line of what is said; the last of it stays in sight. */
@Composable
private fun Spoken(words: String, isHint: Boolean) {
    val colors = LivingGlassTheme.colors
    val style = LivingGlassTheme.typography.voiceM.copy(textAlign = TextAlign.Center)
    val isReduced = LocalReducedMotion.current
    // So many letters stay below the bead, whatever their size.
    val most = (84f / LocalDensity.current.fontScale.pow(2)).roundToInt()
    AnimatedContent(
        isHint, label = "said",
        transitionSpec = { (fadeIn(tween(240, 80)) + slideInVertically(tween(280, 60)) { if (isReduced) 0 else it / 6 }) togetherWith fadeOut(tween(150)) },
    ) { hint ->
        BasicText(
            keepLastLine(if (hint == isHint) lastOf(words, most) else ""), Modifier.fillMaxWidth(),
            if (hint) style.copy(fontSize = 18.sp, lineHeight = 27.sp, color = colors.ink2) else style.copy(fontSize = 20.sp, lineHeight = 30.sp, color = colors.ink),
        )
    }
}
