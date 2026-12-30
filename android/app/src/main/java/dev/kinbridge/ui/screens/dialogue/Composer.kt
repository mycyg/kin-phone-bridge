package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.LineBatch
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.art.keepsTime
import dev.kinbridge.ui.art.rememberArtTime
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.abs
import kotlin.math.sin

/** What one writes, and what goes along with it. What is whispered is kept apart and never saved. */
@Stable
internal class Letter(private val open: androidx.compose.runtime.MutableState<TextFieldValue>) {
    private var secret by mutableStateOf(TextFieldValue())
    var isWhisper by mutableStateOf(false)
    var along by mutableStateOf<Along?>(null)

    /** Sent while she was still answering: it goes as soon as she has stopped. */
    var isWaiting by mutableStateOf(false)
    val focus = FocusRequester()

    /** The first letter in the field, in px of the root: your words set out from there. */
    var start = Offset.Zero

    var text: TextFieldValue
        get() = if (isWhisper) secret else open.value
        set(value) {
            if (isWhisper) secret = value else open.value = value
        }
    val words: String get() = text.text.trim()
    val carries: Along? get() = along.takeUnless { isWhisper }
    val isEmpty: Boolean get() = words.isEmpty() && carries == null

    /** Words that come from somewhere else join what is there already. */
    fun add(more: String) {
        val before = text.text
        val joined = if (before.isEmpty() || before.last().isWhitespace() || before.last().code > 0x2E80) before + more else "$before $more"
        text = TextFieldValue(joined, TextRange(joined.length))
    }

    fun clear() {
        text = TextFieldValue()
        if (!isWhisper) along = null
    }

    fun forgetWhisper() {
        secret = TextFieldValue()
    }
}

@Composable
internal fun rememberLetter(): Letter {
    val kept = rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    return remember { Letter(kept) }
}

/** What the one round key does now: whatever one would do next. */
internal enum class Next(val about: String, val icon: ImageVector) {
    SPEAK("说出来", GlassIcons.Speak), SEND("发出去", GlassIcons.Send), STOP("让她停下", GlassIcons.Stop)
}

/** A recording that has not been written down yet. */
internal data class LeftOver(val words: String, val onAgain: () -> Unit, val onLeave: () -> Unit)

@Composable
internal fun Composer(
    letter: Letter, next: Next, hearing: Hearing?, leftOver: LeftOver?, canBring: Boolean, open: () -> Float, isLeaving: () -> Boolean, modifier: Modifier = Modifier,
    onFocus: () -> Unit, onPlus: () -> Unit, onListen: () -> Unit, onNext: () -> Unit,
) {
    val colors = LivingGlassTheme.colors
    var isFocused by remember { mutableStateOf(false) }
    val lit = animateFloatAsState(if (isFocused) 1f else 0f, tween(280), label = "focus")
    val isWhisper = letter.isWhisper
    val isHeard = hearing != null
    val hint = if (isWhisper) "说句悄悄话" else if (letter.carries != null) "想说点什么" else "和 Kin 说点什么"
    Column(modifier.fieldGlass(colors, LocalIsPale.current, open) { lit.value }) {
        Rises(letter.carries) { AlongPlate(it) { letter.along = null } }
        Rises(leftOver.takeUnless { isWhisper || hearing != null }) { LeftPlate(it) }
        // Large letters make the line higher than the keys: these stand in the middle of the last one.
        val lift = with(LocalDensity.current) { ((fieldHand.lineHeight.toDp() + 22.dp - 44.dp) / 2).coerceAtLeast(0.dp) }
        val standing = Modifier.padding(bottom = lift)
        Row(Modifier.fillMaxWidth().padding(2.dp), verticalAlignment = Alignment.Bottom) {
            if (isWhisper || !canBring && !isHeard) Spacer(Modifier.size(14.dp, 44.dp))
            else FieldKey(GlassIcons.Plus, if (isHeard) "不要了" else "带上点什么", standing, turned = if (isHeard) 45f else 0f, onClick = onPlus)
            Box(Modifier.weight(1f)) {
                Words(letter, hint, isThere = !isHeard, isLeaving, onSend = onNext) {
                    isFocused = it
                    if (it) onFocus()
                }
                if (hearing != null) Heard(hearing, Modifier.matchParentSize())
            }
            if (!isWhisper) FieldKey(
                if (isHeard) GlassIcons.Check else GlassIcons.Voice, if (isHeard) "写下来" else "听写", standing, isOn = isHeard, onClick = onListen,
            )
            NextKey(next, isWaiting = letter.isWaiting, isEnabled = !isWhisper || next == Next.STOP || !letter.isEmpty, standing, onNext)
        }
    }
}

/** Whether the field listens, or puts down what it has heard. */
internal enum class Hearing { LISTENS, WRITES }

/** Something that joins the field from below: the glass makes room, and the field stays where the thumb is. */
@Composable
private fun <T : Any> Rises(what: T?, content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(what) }
    if (what != null) last = what
    AnimatedVisibility(
        what != null, enter = expandVertically(LivingMotion.sizes(273f, 28f), Alignment.Top) + fadeIn(tween(220, 60)),
        exit = fadeOut(tween(LivingMotion.LeaveMs)) + shrinkVertically(tween(210), Alignment.Top),
    ) { last?.let { content(it) } }
}

@Composable
private fun Words(letter: Letter, hint: String, isThere: Boolean, isLeaving: () -> Boolean, onSend: () -> Unit, onFocus: (Boolean) -> Unit) {
    val colors = LivingGlassTheme.colors
    val style = fieldHand.copy(color = colors.ink)
    val share = animateFloatAsState(if (isThere) 1f else 0f, tween(110), label = "field")
    val isEmpty = letter.text.text.isEmpty()
    // What was written leaves first.
    val isFree = isEmpty && !isLeaving()
    val invites = animateFloatAsState(if (isFree) 1f else 0f, if (isFree) tween(240, 200) else snap(), label = "hint")
    BasicTextField(
        letter.text, { letter.text = it },
        Modifier
            .fillMaxWidth()
            .animateContentSize(tween(190))
            .heightIn(min = 44.dp)
            .graphicsLayer { alpha = share.value }
            .focusRequester(letter.focus)
            .onFocusChanged { onFocus(it.isFocused) }
            .semantics { contentDescription = if (letter.isWhisper) "给 Kin 的悄悄话" else "写给 Kin" },
        readOnly = !isThere, textStyle = style, maxLines = 5, cursorBrush = SolidColor(if (LocalIsPale.current) colors.ink else colors.lum),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { onSend() }),
        decorationBox = { words ->
            Box(Modifier.padding(horizontal = 5.dp, vertical = 11.dp).onGloballyPositioned { letter.start = it.positionInRoot() }) {
                if (isEmpty) BasicText(
                    hint, Modifier.graphicsLayer { alpha = invites.value }, style.copy(color = colors.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                words()
            }
        },
    )
}

internal val fieldHand: TextStyle
    @Composable get() = LivingGlassTheme.typography.body.copy(fontSize = 16.sp, lineHeight = 22.sp)

/** The hollow one writes in. On the page the pane itself is the field; this comes with the pane. */
private fun Modifier.fieldGlass(colors: LivingGlassColors, isPale: Boolean, open: () -> Float, focus: () -> Float): Modifier = drawWithCache {
    val round = CornerRadius(25.dp.toPx())
    val line = 1.dp.toPx()
    val ink = if (isPale) colors.ink else colors.void
    val lip = Brush.verticalGradient(listOf(ink.copy(alpha = 0.22f), ink.copy(alpha = 0f)), endY = 4.dp.toPx())
    val edge = if (isPale) colors.ink.copy(alpha = 0.14f) else colors.spec.copy(alpha = 0.11f)
    val light = if (isPale) colors.ink.copy(alpha = 0.34f) else colors.lum.copy(alpha = 0.62f)
    val inside = Size(size.width - line, size.height - line)
    val from = Offset(line / 2f, line / 2f)
    val hair = Stroke(line)
    val lines = Stroke(line * 1.4f)
    onDrawBehind {
        val there = open()
        val lit = focus() * there
        if (there > 0.01f) {
            drawRoundRect(ink, cornerRadius = round, alpha = (if (isPale) 0.09f else 0.28f) * there)
            drawRoundRect(lip, cornerRadius = round, alpha = there)
            drawRoundRect(edge, from, inside, round, hair, alpha = there * (1f - lit))
        }
        if (lit > 0.01f) drawRoundRect(light, from, inside, round, lines, alpha = lit)
    }
}

@Composable
private fun FieldKey(icon: ImageVector, about: String, modifier: Modifier = Modifier, turned: Float = 0f, isOn: Boolean = false, onClick: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val turn = animateFloatAsState(turned, LivingMotion.Lens, label = "turn")
    val light = animateFloatAsState(if (isOn) 1f else 0f, tween(220), label = "on")
    Box(
        modifier
            .size(44.dp)
            .drawBehind { if (light.value > 0.01f) drawCircle(colors.lum, 19.dp.toPx(), alpha = 0.24f * light.value) }
            .glassClickable(22.dp, onClick = onClick)
            .semantics { contentDescription = about },
        Alignment.Center,
    ) { GlassIcon(icon, if (isOn) colors.ink else colors.ink2, Modifier.size(20.dp).graphicsLayer { rotationZ = turn.value }) }
}

/** Talk aloud while there is nothing in the field, send once there are words, stop her while she answers. */
@Composable
private fun NextKey(next: Next, isWaiting: Boolean, isEnabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val isPale = LocalIsPale.current
    // Without anything to send it is a key like the others.
    val sends = animateFloatAsState(if (next == Next.SEND && isEnabled) 1f else 0f, tween(200), label = "sends")
    val stops = animateFloatAsState(if (next == Next.STOP) 1f else 0f, tween(200), label = "stops")
    val time = rememberArtTime(30, if (isWaiting || next == Next.STOP) 1f else 0f)
    Box(
        modifier
            .size(44.dp)
            .keepsTime(time)
            .drawWithCache {
                val line = 1.dp.toPx()
                val glow = Glow(colors.lum)
                val key = Brush.verticalGradient(listOf(colors.spec.copy(alpha = if (isPale) 0.52f else 0.15f), colors.spec.copy(alpha = if (isPale) 0.28f else 0.07f)))
                val solid = Brush.verticalGradient(listOf(lerp(colors.spec, colors.lum, 0.62f), if (isPale) colors.spec else lerp(colors.depth, colors.lum, 0.90f)))
                val lens = Brush.verticalGradient(listOf(colors.lum.copy(alpha = 0.34f), colors.lum.copy(alpha = 0.18f)))
                val edge = Brush.verticalGradient(0f to colors.spec.copy(alpha = 0.36f), 0.3f to colors.spec.copy(alpha = 0.16f), 1f to colors.spec.copy(alpha = 0.16f))
                val ring = Brush.verticalGradient(listOf(colors.lum.copy(alpha = 0.9f), colors.lum.copy(alpha = 0.4f)))
                val hair = Stroke(line)
                val band = Stroke(line * 1.5f)
                onDrawBehind {
                    val radius = size.minDimension / 2f - line
                    val breath = 0.5f + 0.5f * sin(time.seconds * 2.3f)
                    if (sends.value > 0.01f && !isPale) drawGlow(glow, center.x, center.y + 2.dp.toPx(), radius * 1.36f, 0.42f * sends.value)
                    drawCircle(key, radius, alpha = 1f - sends.value)
                    drawCircle(lens, radius, alpha = stops.value)
                    drawCircle(solid, radius, alpha = sends.value)
                    drawCircle(edge, radius - line / 2f, alpha = 1f - 0.6f * sends.value, style = hair)
                    val waits = if (isWaiting) 1f else stops.value
                    if (waits > 0.01f) drawCircle(ring, radius - line / 2f, alpha = waits * (0.35f + 0.5f * breath), style = band)
                }
            }
            .glassClickable(22.dp, isEnabled, onClick)
            .semantics { contentDescription = next.about },
        Alignment.Center,
    ) { Next.entries.forEach { SignOf(it, isShown = it == next, isEnabled) } }
}

@Composable
private fun BoxScope.SignOf(what: Next, isShown: Boolean, isEnabled: Boolean) {
    val colors = LivingGlassTheme.colors
    val there = animateFloatAsState(if (isShown) 1f else 0f, if (isShown) LivingMotion.Lens else tween(110), label = "sign")
    val icon = Modifier.align(Alignment.Center).size(20.dp).graphicsLayer {
        alpha = there.value.coerceIn(0f, 1f)
        scaleX = 0.4f + 0.6f * there.value
        scaleY = scaleX
        rotationZ = (there.value - 1f) * 50f
    }
    GlassIcon(what.icon, if (!isEnabled) colors.ink2 else if (what == Next.SEND) colors.onSolid else colors.ink, icon)
}

/** What goes along with the next words. */
@Composable
private fun AlongPlate(along: Along, onLeaveOut: () -> Unit) = PlateRow(along.origin.icon, along.origin.says, along.label, "不带这个了", onLeaveOut)

@Composable
private fun LeftPlate(left: LeftOver) = PlateRow(GlassIcons.Voice, "手机上还留着", left.words, "删掉这段录音", left.onLeave, left.onAgain)

@Composable
private fun PlateRow(icon: ImageVector, kind: String, label: String, leave: String, onLeave: () -> Unit, onPress: (() -> Unit)? = null) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val isPale = LocalIsPale.current
    Row(
        Modifier
            .padding(start = 5.dp, top = 5.dp, end = 5.dp)
            .fillMaxWidth()
            .drawWithCache {
                val round = CornerRadius(20.dp.toPx())
                val body = Brush.verticalGradient(listOf(colors.spec.copy(alpha = if (isPale) 0.34f else 0.15f), colors.spec.copy(alpha = if (isPale) 0.26f else 0.08f)))
                val edge = Brush.verticalGradient(0f to colors.spec.copy(alpha = 0.29f), 0.2f to colors.spec.copy(alpha = 0.13f), 1f to colors.spec.copy(alpha = 0.13f))
                val line = 1.dp.toPx()
                val hair = Stroke(line)
                onDrawBehind {
                    drawRoundRect(body, cornerRadius = round)
                    drawRoundRect(edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), round, style = hair)
                }
            }
            .then(if (onPress != null) Modifier.glassClickable(20.dp, onClick = onPress) else Modifier)
            .padding(start = 8.dp),
        Arrangement.spacedBy(11.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).drawBehind { drawRoundRect(colors.lum, cornerRadius = CornerRadius(12.dp.toPx()), alpha = 0.22f) }, Alignment.Center) {
            GlassIcon(icon, colors.ink, 17.dp)
        }
        Column(Modifier.weight(1f).padding(vertical = 7.dp)) {
            BasicText(kind, style = type.small.copy(color = colors.ink2), maxLines = 1)
            BasicText(label, style = type.label.copy(color = colors.ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(44.dp).glassClickable(22.dp, onClick = onLeave).semantics { contentDescription = leave }, Alignment.Center) {
            GlassIcon(GlassIcons.Close, colors.ink2, 16.dp)
        }
    }
}

/** The field listens: a line of light that lives while the microphone is open, and lies down while what was heard is written down. */
@Composable
private fun Heard(hearing: Hearing, modifier: Modifier) {
    val colors = LivingGlassTheme.colors
    val time = rememberArtTime(40)
    val swing = animateFloatAsState(if (hearing == Hearing.LISTENS) 1f else 0.16f, tween(420), label = "swing")
    val lines = remember { LineBatch(80) }
    Spacer(
        modifier.keepsTime(time).semantics { contentDescription = if (hearing == Hearing.LISTENS) "在听" else "正在写下来" }.drawBehind {
            inDp { width, height ->
                lines.clear()
                val t = time.seconds
                var x = 8f
                while (x < width - 6f) {
                    val far = (width - x) * 0.031f
                    val high = 1.4f + 8.6f * swing.value * abs(sin(t * 2.3f - far) * sin(t * 1.1f - far * 2.7f + 1f))
                    lines.add(x, height / 2f - high, x, height / 2f + high)
                    x += 5.5f
                }
                lines.draw(this, colors.lum.copy(alpha = 0.85f), 2f)
            }
        },
    )
}
