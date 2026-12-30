package dev.kinbridge.ui.art

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.roundToInt

/**
 * The work that is going on, as one bar of light 56 dp high with its name on it. It has no glass of
 * its own: give it the pane it lies in through [modifier].
 *
 * @param value 0..1 only when the progress is really measured; then so many per cent stand at its end.
 *   Otherwise [time] says how long it has been going on.
 */
@Composable
fun WaveBar(
    title: String, modifier: Modifier = Modifier, note: String? = null, value: Float? = null,
    mood: WaveMood = WaveMood.BUSY, time: String? = null,
) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val words = remember { WordsOnLight() }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(CircleShape)
            .semantics(mergeDescendants = true) { if (value != null) progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f) },
        Alignment.CenterStart,
    ) {
        WaveFill(value, Modifier.matchParentSize(), mood, words = words)
        val room = if (value == null && time == null) 22.dp else 104.dp
        Column(Modifier.padding(start = 22.dp, end = room, top = 6.dp, bottom = 6.dp).then(words.stand(0))) {
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (mood == WaveMood.WAITING) WaitingDot()
                Text(title, color = colors.ink, style = type.label.onLight(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!note.isNullOrBlank()) {
                Text(note, color = colors.ink2, style = type.small.onLight(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val end = Modifier.align(Alignment.CenterEnd).padding(end = 22.dp).then(words.stand(1))
        if (value != null) Text(perCent(value), end, colors.ink, style = type.title2.withNumerals().copy(fontSize = 26.sp, lineHeight = 30.sp).onLight(), maxLines = 1)
        else if (time != null) Text(time, end, colors.ink, style = type.label.withNumerals().onLight(), maxLines = 1)
    }
}

/** The sign stands small and high beside its number. */
private fun perCent(value: Float) = buildAnnotatedString {
    append((value * 100).roundToInt().toString())
    withStyle(SpanStyle(fontSize = 0.5.em, baselineShift = BaselineShift(0.7f))) { append("%") }
}

/** Something waits for a word: a small warm stone, always beside words that say so. */
@Composable
fun WaitingDot(modifier: Modifier = Modifier) {
    val warm = LivingGlassTheme.colors.warn
    Spacer(modifier.size(7.dp).rotate(45f).background(warm, RoundedCornerShape(2.dp)))
}

/**
 * One of the readings of how you are: a small tube of light with its name in it, never a control.
 * [value] is 0..100; without one the tube is empty.
 *
 * @param usual a thin line where it mostly is.
 */
@Composable
fun WaveMeter(
    name: String, value: Int?, modifier: Modifier = Modifier, usual: Int? = null, phase: Int = 0, height: Dp = 34.dp,
) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val words = remember { WordsOnLight() }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(CircleShape)
            .background(colors.spec.copy(alpha = 0.05f))
            .border(1.dp, colors.spec.copy(alpha = 0.24f), CircleShape)
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(name, value?.toString(), usual?.let { "平时 $it" }).joinToString("，")
            },
        Alignment.CenterStart,
    ) {
        val mood = if (value == null) WaveMood.QUIET else WaveMood.BUSY
        WaveFill(value?.let { it / 100f }, Modifier.matchParentSize(), mood, WaveKind.METER, phase, words)
        if (usual != null && value != null) Spacer(
            Modifier.matchParentSize().drawBehind {
                inDp { width, tall ->
                    drawRoundRect(
                        colors.spec.copy(alpha = 0.74f), Offset(width * usual / 100f - 0.75f, 8f), Size(1.5f, tall - 16f), CornerRadius(1f),
                    )
                }
            },
        )
        Text(
            name, Modifier.padding(horizontal = 16.dp).then(words.stand(0)), if (value == null) colors.ink2 else colors.ink,
            style = type.label.onLight(), maxLines = 1,
        )
        if (value != null) Text(
            value.toString(), Modifier.align(Alignment.CenterEnd).padding(end = 16.dp).then(words.stand(1)), colors.ink,
            style = type.title3.withNumerals().copy(fontSize = 19.sp, lineHeight = 22.sp).onLight(), maxLines = 1,
        )
    }
}
