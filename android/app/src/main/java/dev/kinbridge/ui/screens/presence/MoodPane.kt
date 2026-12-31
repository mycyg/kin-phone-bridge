package dev.kinbridge.ui.screens.presence

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.DayStory
import dev.kinbridge.ui.MoodGroup
import dev.kinbridge.ui.MoodLine
import dev.kinbridge.ui.NowState
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.SoftLine
import dev.kinbridge.ui.art.SoftPoint
import dev.kinbridge.ui.art.TraceRow
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.screens.Hint
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.collections.immutable.toImmutableList

/** Her ups and downs so far, as points for the soft line. */
internal fun DayStory.upsAndDowns(hour: Float): List<SoftPoint> =
    moods.filter { it.hour <= hour && it.lift != null }.map { SoftPoint(it.hour, ((it.lift ?: 0f) + 1f) / 2f, it.feeling.orEmpty()) }

/** Longer than this a sentence is no title. */
private const val LongestTitle = 22

/** What the pane is about: her own words when it grew out of them, else what is different today. */
private fun NowState.about(isHerWords: Boolean): String? = if (isHerWords) feeling else moodSentence

internal fun NowState.moodTitle(isHerWords: Boolean): String = about(isHerWords)?.takeIf { it.length <= LongestTitle } ?: Card.MOOD.title

/** Her drives come beside her moods and have no usual, but each of them belongs to a family of moods. */
internal fun List<MoodGroup>.withDrives(intimacy: Int?, energy: Int?, boredom: Int?): List<MoodGroup> {
    val known = flatMap { it.lines }.map { it.key.raw }.toSet()
    fun line(key: String, value: Int?) = value?.takeUnless { key in known }?.let { MoodLine(Ref(key), Words.feelingWord(key, null).orEmpty(), it, null, null) }
    val near = listOfNotNull(line("intimacy", intimacy))
    val stirs = listOfNotNull(line("energy", energy), line("boredom", boredom))
    val home = indexOfFirst { group -> group.lines.any { it.key.raw == "closeness" } }.coerceAtLeast(0)
    val groups = mapIndexed { i, group ->
        val more = (if (i == home) near else emptyList()) + (if (i == lastIndex) stirs else emptyList())
        if (more.isEmpty()) group else group.copy(lines = (group.lines + more).toImmutableList())
    }
    return if (isEmpty() && near.size + stirs.size > 0) listOf(MoodGroup(Card.MOOD.title, (near + stirs).toImmutableList())) else groups
}

internal fun NowState.moodDetailsAt(story: DayStory?, hour: Float): List<String> {
    val latest = story?.moods?.lastOrNull { it.hour <= hour } ?: return moodDetails
    return buildList {
        latest.lift?.let { add("愉悦度 ${it.toString().removeSuffix(".0")}") }
        latest.stir?.let { add("唤醒度 ${it.toString().removeSuffix(".0")}") }
        addAll(moodDetails.filterNot { line ->
            latest.lift != null && line.startsWith("愉悦度 ") || latest.stir != null && line.startsWith("唤醒度 ")
        })
    }
}

/** Why she feels like this. What is too long for the title begins it. */
@Composable
internal fun MoodPane(state: NowState, groups: List<MoodGroup>, story: DayStory?, hour: Float, isHerWords: Boolean) {
    state.about(isHerWords)?.takeIf { it.length > LongestTitle }?.let { Words(it, style = type.voiceL) }
    MoodDetails(state.moodDetailsAt(story, hour))
    state.undertone?.let { Words(it, style = type.voiceM) }
    if (isHerWords) state.moodSentence?.let { Hint(it) }
    val points = remember(story, hour) { story?.upsAndDowns(hour).orEmpty() }
    if (points.size > 1) Column(Modifier.padding(top = 6.dp)) {
        Words("今天的起伏", Modifier.semantics { heading() }, type.label, glassColors.ink2)
        SoftLine(points, "今天的起伏")
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, Arrangement.SpaceBetween) {
            listOf(points.first(), points.last()).forEach { Words(Words.sayHour(it.hour), style = type.label, color = glassColors.ink3) }
        }
    }
    var open by remember { mutableStateOf<Ref?>(null) }
    Column(Modifier.fillMaxWidth()) {
        groups.forEachIndexed { i, group ->
            if (i > 0) Hair(Modifier.padding(vertical = 8.dp))
            group.lines.forEach { line -> key(line.key) { Reading(line, open == line.key) { open = if (open == line.key) null else line.key } } }
        }
    }
    Words.heartSays(state)?.let { says ->
        Hair()
        Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            state.pulse?.let { Heart(it) }
            Words(says, style = type.label.withNumerals(), color = glassColors.ink2)
        }
    }
}

/** A point of light that beats as her heart does: twice, and then it rests. */
@Composable
private fun Heart(pulse: Int) {
    val colors = glassColors
    val size = if (LocalReducedMotion.current) null else rememberInfiniteTransition(label = "heart").animateFloat(1f, 1f, infiniteRepeatable(keyframes {
        durationMillis = 60_000 / pulse.coerceIn(20, 200)
        1.5f atFraction 0.09f
        1.12f atFraction 0.18f
        1.34f atFraction 0.25f
        1f atFraction 0.34f
    }), label = "beat")
    Spacer(Modifier.padding(start = 3.dp).size(8.dp).drawBehind {
        val beat = size?.value ?: 1f
        val radius = this.size.minDimension / 2f * beat
        drawCircle(Brush.radialGradient(listOf(colors.lum.copy(alpha = 0.42f * beat.coerceAtMost(1.5f)), Color.Transparent), radius = radius * 2.6f), radius * 2.6f)
        drawCircle(colors.lum, radius * 0.86f, alpha = (0.5f + 0.34f * beat).coerceAtMost(1f))
    })
}

/** One reading; where she knows why, the line opens. */
@Composable
private fun Reading(line: MoodLine, isOpen: Boolean, onTurn: () -> Unit) {
    val because = line.because
    val isReduced = LocalReducedMotion.current
    val press = if (because == null) Modifier else Modifier
        .glassClickable(LivingGlassDimens.RadiusBlock, onClick = onTurn)
        .semantics { stateDescription = if (isOpen) "已展开" else "已收起" }
    Column {
        Box(press.fillMaxWidth().height(48.dp), Alignment.CenterStart) { TraceRow(line.name, line.value, usual = line.usual) }
        AnimatedVisibility(
            isOpen && because != null,
            enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 60)),
            exit = if (isReduced) fadeOut(LivingMotion.hush()) else shrinkVertically(tween(210)) + fadeOut(tween(LivingMotion.LeaveMs)),
        ) { Words(because.orEmpty(), Modifier.padding(bottom = 12.dp), type.voiceM.copy(fontSize = 15.sp, lineHeight = 23.sp), glassColors.ink2) }
    }
}
