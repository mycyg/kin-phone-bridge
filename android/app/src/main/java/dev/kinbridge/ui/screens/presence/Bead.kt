package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.HourMark
import dev.kinbridge.ui.glass.GlassIndication
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.scene.BeadOrbit
import dev.kinbridge.ui.scene.FloatSource
import dev.kinbridge.ui.scene.GlassBeadCanvas
import dev.kinbridge.ui.scene.GlassSceneState
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.Season

/** In these seasons light stands in the lower half of the glass; in autumn and winter it stays dark there. */
private val Sunlit = setOf(Season.SPRING, Season.SUMMER)

/** What is written in the bead. [line] is the place and its weather, or how far the hand has turned the day. */
internal data class BeadWords(val date: String, val hour: Float, val line: String?)

/** She is the middle of the page: a bead of clear glass with the time in it, and the day as a ring around her. */
@Composable
internal fun Bead(
    side: Dp, words: BeadWords, orbit: BeadOrbit, marks: List<HourMark>, glass: GlassSceneState, ringStrength: () -> Float,
    onTurn: (Float) -> Unit, onHome: () -> Unit, onMark: (HourMark?) -> Unit, onTalk: () -> Unit, onSpeak: () -> Unit, onSky: (() -> Unit)?,
) {
    val opening = if (LocalPlaceNow.current.season in Sunlit) 0.8f else 0f
    GlassBeadCanvas(
        Modifier.requiredSize(side), beadOpen = remember(opening) { FloatSource { opening } }, orbit = orbit, glass = glass, marks = marks,
        onScrub = onTurn, onScrubEnd = onHome, onMark = onMark, ringStrength = ringStrength,
    ) { Face(words, side, onTalk, onSpeak, onSky) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Face(words: BeadWords, side: Dp, onTalk: () -> Unit, onSpeak: () -> Unit, onSky: (() -> Unit)?) {
    val colors = glassColors
    val haptics = rememberLivingGlassHaptics()
    val time = Words.sayHour(words.hour)
    val light = remember(colors.lum) { GlassIndication(colors.lum, LivingGlassDimens.RadiusPill) }
    // The time is as large as the bead allows, and no word in it is ever larger than the glass, whatever size the others are read in.
    val density = LocalDensity.current
    fun fitting(size: TextUnit, share: Float): TextUnit = with(density) { minOf(size.toPx(), (side * share).toPx()).toSp() }
    val figures = with(density) { (side * 0.158f).toSp() }
    val speak = {
        haptics.heavyClick()
        onSpeak()
    }
    val small = fitting(12.5.sp, 0.044f)
    Box(contentAlignment = Alignment.Center) {
        Spacer(
            Modifier
                .size(side * 0.52f)
                .clip(CircleShape)
                .combinedClickable(
                    interactionSource = null, indication = light, onClick = onTalk, onLongClick = speak,
                )
                .clearAndSetSemantics {
                    contentDescription = "Kin"
                    stateDescription = listOfNotNull(words.date, time, words.line).joinToString("，")
                    onClick("和她说话") { onTalk(); true }
                    onLongClick("用语音") { onSpeak(); true }
                    if (onSky != null) customActions = listOf(CustomAccessibilityAction("查看天气") { onSky(); true })
                },
        )
        Column(Modifier.clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(words.date, color = colors.ink, style = type.micro.copy(fontSize = fitting(type.micro.fontSize, 0.042f)).onLight(), maxLines = 1)
            Text(time, color = colors.spec, style = type.numeralL.copy(fontSize = figures, lineHeight = figures * 1.16f).onLight(), maxLines = 1)
            Text(
                words.line.orEmpty(),
                (if (onSky == null) Modifier else Modifier.clip(CircleShape).combinedClickable(interactionSource = null, indication = light, onClick = onSky, onLongClick = speak))
                    .heightIn(min = 18.dp).widthIn(max = side * 0.5f).padding(horizontal = 14.dp, vertical = 7.dp),
                colors.ink,
                style = type.voiceM.copy(fontSize = small, lineHeight = small * 1.44f).onLight(), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
