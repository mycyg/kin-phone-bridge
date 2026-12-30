package dev.kinbridge.ui.glass

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.MovableLight
import dev.kinbridge.ui.art.keepsTime
import dev.kinbridge.ui.art.rememberArtTime
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.endsAClause
import dev.kinbridge.ui.theme.keepClauses
import dev.kinbridge.ui.theme.keepWords
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.coroutines.delay

/** Before this nothing says that one has to wait. */
private const val PatienceMs = 300L

/**
 * Something is on its way: a few soft bars where the lines will be, with a light that passes slowly
 * over them. What comes within a third of a second comes without them.
 */
@Composable
fun Waiting(modifier: Modifier = Modifier, lines: Int = 3) {
    var isPatient by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(PatienceMs)
        isPatient = false
    }
    val share = animateFloatAsState(if (isPatient) 0f else 1f, tween(260), label = "waiting")
    val colors = LivingGlassTheme.colors
    val time = rememberArtTime(20)
    val light = remember(colors) {
        MovableLight.straight(0f to colors.spec.copy(alpha = 0f), 0.5f to colors.spec.copy(alpha = 0.10f), 1f to colors.spec.copy(alpha = 0f))
    }
    Spacer(
        modifier
            .fillMaxWidth()
            .height((lines * 25 - 11).dp)
            .keepsTime(time)
            .semantics { contentDescription = "稍等" }
            .drawBehind {
                val row = 25.dp.toPx()
                val bar = CornerRadius(7.dp.toPx())
                val at = (time.seconds * 0.42f % 1.7f - 0.35f) * size.width
                light.along(at - size.width * 0.3f, 0f, at + size.width * 0.3f, 0f)
                for (i in 0 until lines) {
                    val wide = size.width * if (i == lines - 1) 0.58f else 1f - 0.06f * (i % 2)
                    val place = Offset(0f, i * row)
                    val shape = Size(wide, 14.dp.toPx())
                    drawRoundRect(colors.spec, place, shape, bar, alpha = 0.07f * share.value)
                    drawRoundRect(light, place, shape, bar, alpha = share.value)
                }
            },
    )
}

/** It did not come. The whole line can be pressed, and asks for it once more. */
@Composable
fun Again(onAgain: () -> Unit, modifier: Modifier = Modifier, words: String = "没读到，再试一次") {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    Row(
        modifier.glassClickable(LivingGlassDimens.RadiusBlock, onClick = onAgain).heightIn(min = 48.dp).padding(horizontal = 12.dp),
        Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
    ) {
        GlassIcon(GlassIcons.Refresh, colors.ink2, 16.dp)
        BasicText(words, style = type.body.copy(color = colors.ink2))
    }
}

/** The name of a thing or a sentence or two: a line ends after a comma where the clauses fit, and otherwise between two words. A listener hears it as it was written. */
@Composable
fun Title(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LivingGlassTheme.colors.ink, lines: Int = Int.MAX_VALUE) {
    val clauses = remember(text) { keepClauses(text) }
    var fits by remember(text) { mutableStateOf(clauses != null) }
    BasicText(
        if (fits && clauses != null) clauses else remember(text) { keepWords(text) }, modifier.semantics { this.text = AnnotatedString(text) }, style.copy(color = color),
        onTextLayout = { laid -> if (fits && (laid.hasVisualOverflow || (0 until laid.lineCount - 1).any { !endsAClause(laid.layoutInput.text, laid.getLineEnd(it)) })) fits = false },
        overflow = TextOverflow.Ellipsis, maxLines = lines,
    )
}

/** There is nothing here, said in one sentence, with at most one thing to do about it. */
@Composable
fun Empty(words: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    Column(modifier.fillMaxWidth().padding(vertical = 22.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        BasicText(keepWords(words), Modifier.semantics { text = AnnotatedString(words) }, type.voiceM.copy(color = colors.ink2, textAlign = TextAlign.Center))
        if (action != null) LivingGlassButton(action, onAction)
    }
}

/**
 * A group that lies folded behind its name until somebody wants it. [value] is what it amounts to, at
 * the end of the line.
 */
@Composable
fun Fold(
    title: String, modifier: Modifier = Modifier, value: String? = null, isOpen: Boolean? = null, onOpen: (Boolean) -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    var own by remember { mutableStateOf(false) }
    val open = isOpen ?: own
    val turn = animateFloatAsState(if (open) 90f else 0f, movesBy(LivingMotion.Lens), label = "fold")
    val isReduced = LocalReducedMotion.current
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .glassClickable(LivingGlassDimens.RadiusBlock) {
                    own = !open
                    onOpen(!open)
                }
                .semantics { stateDescription = if (open) "展开着" else "收着" }
                .heightIn(min = 48.dp)
                .padding(end = 8.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            GlassIcon(GlassIcons.ChevronRight, colors.ink3, Modifier.size(16.dp).graphicsLayer { rotationZ = turn.value })
            BasicText(title, Modifier.weight(1f), type.body.copy(color = colors.ink2))
            if (value != null) BasicText(value, style = type.small.withNumerals().copy(color = colors.ink3), maxLines = 1)
        }
        AnimatedVisibility(
            open,
            enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 60)),
            exit = if (isReduced) fadeOut(LivingMotion.hush()) else shrinkVertically(tween(210)) + fadeOut(tween(LivingMotion.LeaveMs)),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 24.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

/** The "···" of a line or a page: everything that can be done with it, in one menu. Say [about] what it belongs to. */
@Composable
fun More(about: String, modifier: Modifier = Modifier, items: () -> List<MenuItem>) {
    val menus = LocalMenus.current
    RoundKey(GlassIcons.More, "$about，更多", { menus.open(about, items = items) }, modifier)
}

/** A round place to press, 44 dp, with one sign in it and no glass of its own. */
@Composable
fun RoundKey(icon: ImageVector, about: String, onClick: () -> Unit, modifier: Modifier = Modifier, isEnabled: Boolean = true) {
    val colors = LivingGlassTheme.colors
    Box(
        modifier.size(44.dp).glassClickable(LivingGlassDimens.RadiusPill, isEnabled, onClick).semantics { contentDescription = about },
        Alignment.Center,
    ) { GlassIcon(icon, if (isEnabled) colors.ink2 else colors.ink3.copy(alpha = 0.5f), 20.dp) }
}

/** The round key at the end of a field: glass as long as nothing is written, light once there is something to send. */
@Composable
fun SendKey(about: String, isReady: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, isEnabled: Boolean = true) {
    val colors = LivingGlassTheme.colors
    val lit = animateFloatAsState(if (isReady) 1f else 0f, tween(200), label = "ready")
    Box(
        modifier.size(44.dp).semantics { contentDescription = about }.glassClickable(LivingGlassDimens.RadiusPill, isEnabled, onClick),
        Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = 1f - lit.value }.glassKey(colors, LivingGlassDimens.RadiusPill))
        Box(Modifier.matchParentSize().graphicsLayer { alpha = lit.value }.glassSolidAction(colors, LivingGlassDimens.RadiusPill))
        GlassIcon(GlassIcons.Send, if (isReady) colors.onSolid else colors.ink, 20.dp)
    }
}

/** A touch answers with light in the shape of the thing itself. */
@Composable
fun Modifier.glassClickable(
    cornerRadius: Dp, isEnabled: Boolean = true, onClick: () -> Unit,
): Modifier {
    val light = LivingGlassTheme.colors.lum
    return clip(RoundedCornerShape(cornerRadius))
        .clickable(null, remember(light, cornerRadius) { GlassIndication(light, cornerRadius) }, isEnabled, role = Role.Button, onClick = onClick)
}
