package dev.kinbridge.ui.screens.presence

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.Title
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.glass.placeGlass
import dev.kinbridge.ui.glass.unfolds
import dev.kinbridge.ui.scene.FloatSource
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type

/** What stands on the pane under the bead: her own words, or the story of the hour the ring was turned to. */
@Immutable
private data class Saying(val title: String, val more: String?, val leadsOn: Boolean, val isStory: Boolean)

/** A title longer than this is set smaller, so that it stays on its line. */
private const val LongTitle = 13

/**
 * What she says of herself, once on this page. Turned to an hour with a story, the ring lends the place to that story.
 *
 * @param isElsewhere the ring stands at an hour nothing is told about: her words stay, but step back.
 * @param isLate nothing could be read so far. It is said here, once for the whole page.
 * @param nothing why nothing at all is known yet.
 * @param onWay leads to where one says how she is found, while nobody has.
 */
@Composable
internal fun HerWordsPane(
    words: HerWords?, story: DayMark?, isElsewhere: Boolean, isLate: Boolean, unfold: Unfold, menu: () -> List<MenuItem>,
    onWhy: () -> Unit, onStory: (DayMark) -> Unit, onAgain: () -> Unit, modifier: Modifier = Modifier, nothing: String? = null, onWay: (() -> Unit)? = null,
) {
    val saying = story?.let { Saying(it.title, it.more, leadsOn = it.door != null, isStory = true) }
        ?: words?.let { Saying(it.feeling, it.more, leadsOn = false, isStory = false) }
    // The place is kept, or the bead would move when the words arrive.
    Box(modifier.fillMaxWidth().padding(horizontal = 14.dp).heightIn(min = 76.dp), Alignment.Center) {
        if (saying == null) {
            if (onWay != null) WayToHer(onWay) else if (nothing != null) Again(onAgain, Modifier.placeGlass(PaneRadius), nothing) else if (isLate) Again(onAgain, Modifier.placeGlass(PaneRadius))
            return@Box
        }
        val glass = Modifier
            .unfolds(unfold)
            .placeGlass(PaneRadius, strength = remember(unfold) { FloatSource { unfold.stays } })
        val press = if (story != null) Modifier else Modifier.holdsMenu("她的心情", menu)
        Box(
            glass
                .then(press)
                .glassClickable(PaneRadius, isEnabled = story == null || story.door != null) { if (story != null) onStory(story) else onWhy() }
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) { Said(saying, isElsewhere && story == null) }
    }
}

private val PaneRadius = 22.dp

/** The very first page: the place outside, and the one thing to do. */
@Composable
private fun WayToHer(onWay: () -> Unit) {
    Row(
        Modifier.placeGlass(PaneRadius).glassClickable(PaneRadius, onClick = onWay).heightIn(min = 60.dp).padding(start = 22.dp, end = 16.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Text("告诉我怎么连上她", color = glassColors.ink, style = type.title3.copy(fontSize = 19.sp, lineHeight = 26.sp).onLight())
        GlassIcon(GlassIcons.ChevronRight, glassColors.ink2, 16.dp)
    }
}

@Composable
private fun Said(saying: Saying, isBack: Boolean) {
    val dim = animateFloatAsState(if (isBack) 0.6f else 1f, movesBy(tween(200)), label = "back")
    AnimatedContent(
        saying, Modifier.graphicsLayer { alpha = dim.value }, contentAlignment = Alignment.Center, label = "words",
        transitionSpec = {
            fadeIn(tween(180, 70)) togetherWith fadeOut(tween(90)) using SizeTransform(clip = false) { _, _ -> LivingMotion.sizes(273f, 30f) }
        },
    ) { said ->
        val isLong = said.title.length > LongTitle
        val title = if (isLong) type.title3.copy(fontSize = 19.sp, lineHeight = 26.sp) else type.title2.copy(fontSize = 25.sp, lineHeight = 33.sp)
        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
            Title(said.title, title.onLight().copy(textAlign = TextAlign.Center), lines = if (said.isStory && said.more != null) 1 else 2)
            if (said.more != null || said.leadsOn) SmallLine(said)
        }
    }
}

@Composable
private fun SmallLine(said: Saying) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (said.more != null) Words(
            said.more, Modifier.weight(1f, fill = false), type.voiceM.copy(fontSize = 14.5.sp, lineHeight = 20.sp, lineBreak = LineBreak.Heading, textAlign = TextAlign.Center).onLight(),
            glassColors.ink2, if (said.isStory) 1 else 2,
        )
        if (said.leadsOn) GlassIcon(GlassIcons.ChevronRight, glassColors.ink2, 14.dp)
    }
}
