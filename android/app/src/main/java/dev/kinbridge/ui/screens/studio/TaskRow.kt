package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.TaskTone
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.TraceLine
import dev.kinbridge.ui.art.WaitingDot
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.glass.rubber
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val RowCorner = 18.dp

/** One task: its name, how long, a point and one sentence. On the place itself, without a box. */
@Composable
internal fun TaskRow(
    task: WorkTask, now: Long, menu: () -> List<MenuItem>, onOpen: () -> Unit, modifier: Modifier = Modifier,
    renaming: Boolean = false, onRenamed: (String?) -> Unit = {},
) {
    val colors = glassColors
    val time = remember(task, now) { Words.taskTime(task, now) }
    val line = remember(task) { saysOf(task) }
    Column(
        modifier
            .fillMaxWidth()
            .holdsMenu(task.title, menu)
            .glassClickable(RowCorner, isEnabled = !renaming, onClick = onOpen)
            .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 14.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val name = type.body.copy(fontSize = 16.sp, lineHeight = 23.sp).onLight()
            if (renaming) NameField(task.title, name, onRenamed, Modifier.weight(1f))
            else Words(task.title, Modifier.weight(1f), name, lines = 2)
            if (time != null && !renaming) Words(time, Modifier.padding(top = 3.dp), type.label.withNumerals().onLight(), colors.ink2, 1)
        }
        SaysLine(task.tone, line, type.label.onLight())
        task.measure?.takeIf { it < 1f }?.let { TraceLine(it, Modifier.padding(start = 14.dp, top = 4.dp)) }
    }
}

/** A point in the colour of how it stands, and the sentence that says the same. */
@Composable
internal fun SaysLine(tone: TaskTone, says: String, style: TextStyle, modifier: Modifier = Modifier, lines: Int = 2) {
    val colors = glassColors
    val line = with(LocalDensity.current) { style.lineHeight.toDp() }
    Row(modifier, Arrangement.spacedBy(7.dp)) {
        Box(Modifier.height(line), Alignment.Center) { ToneDot(tone) }
        Words(says, style = style, color = if (tone == TaskTone.WARM) colors.ink else colors.ink2, lines = lines)
    }
}

@Composable
internal fun ToneDot(tone: TaskTone, modifier: Modifier = Modifier) {
    if (tone == TaskTone.WARM) return WaitingDot(modifier)
    val colors = glassColors
    val glow = remember(colors) { Glow(colors.lum) }
    Spacer(
        modifier.size(7.dp).drawBehind {
            inDp { width, height ->
                val middle = Offset(width / 2f, height / 2f)
                when (tone) {
                    TaskTone.LIVE -> {
                        drawGlow(glow, middle.x, middle.y, 8f, 0.5f)
                        drawCircle(colors.lum, 3.5f, middle)
                    }
                    TaskTone.DONE -> drawCircle(colors.ink3, 3.5f, middle)
                    TaskTone.BAD -> drawCircle(colors.danger, 3.5f, middle)
                    else -> drawCircle(colors.ink3, 3f, middle, style = Stroke(1.25f))
                }
            }
        },
    )
}

/** Drawn this far aside, in dp, a row is let go of for good. */
private const val Caught = 92f

/** A row that the thumb moves aside: what that does stands below it, and lights up once it is far enough. */
@Composable
internal fun MovesAside(word: String, icon: ImageVector, onAside: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = glassColors
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val haptics = rememberLivingGlassHaptics()
    val x = remember { Animatable(0f) }
    var wide by remember { mutableFloatStateOf(1f) }
    val isMoved by remember { derivedStateOf { x.value < -0.5f } }
    val isCaught by remember { derivedStateOf { x.value < -Caught * density } }
    var pulled by remember { mutableFloatStateOf(0f) }
    val shape = RoundedCornerShape(RowCorner)
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (isMoved) Modifier.glassWell(colors, RowCorner) else Modifier)
            .semantics { customActions = listOf(CustomAccessibilityAction(word) { onAside(); true }) },
    ) {
        if (isMoved) Row(
            Modifier.align(Alignment.CenterEnd).padding(end = 18.dp).graphicsLayer {
                // It comes out from under the row and is never read through it.
                alpha = ((-x.value / density - 30f) / (Caught - 30f)).coerceIn(0f, 1f)
                val grown = if (isCaught) 1.06f else 1f
                scaleX = grown
                scaleY = grown
            },
            Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
        ) {
            GlassIcon(icon, if (isCaught) colors.ink else colors.ink3, 18.dp)
            Words(word, style = type.label, color = if (isCaught) colors.ink else colors.ink3, lines = 1)
        }
        Box(
            Modifier
                .graphicsLayer {
                    wide = size.width
                    translationX = x.value
                }
                .draggable(
                    rememberDraggableState { delta ->
                        val before = isCaught
                        pulled = (pulled + delta).coerceAtMost(0f)
                        val limit = -130f * density
                        val to = if (pulled < limit) limit + rubber(pulled - limit, 120f * density) else pulled
                        scope.launch { x.snapTo(to) }
                        if (before != (to < -Caught * density)) haptics.tick()
                    },
                    Orientation.Horizontal,
                    onDragStopped = { velocity ->
                        val goes = x.value < -Caught * density || velocity < -900f * density
                        pulled = 0f
                        if (goes) {
                            scope.launch { x.animateTo(-wide, LivingMotion.springOf(210f, 30f, 1f), velocity) }
                            delay(180)
                            onAside()
                            // It is out of the list by then; one that is still here comes back.
                            delay(1_200)
                            x.animateTo(0f, LivingMotion.springOf(260f, 28f, 0.5f))
                        } else x.animateTo(0f, LivingMotion.springOf(260f, 28f, 0.5f), velocity)
                    },
                )
                .then(if (isMoved) Modifier.glassKey(colors, RowCorner) else Modifier),
        ) { content() }
    }
}
