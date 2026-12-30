package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.kinbridge.ui.art.smoothBetween
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.placeGlass
import dev.kinbridge.ui.glass.standsOverAPage
import dev.kinbridge.ui.glass.unfolds
import dev.kinbridge.ui.scene.FloatSource
import dev.kinbridge.ui.theme.LivingGlassDimens

/** The four instruments, from left to right. */
internal enum class Card(val title: String) { NEXT("接下来"), MIND("她在想"), MOOD("她的心情"), YOU("你的状态") }

/** How much of a card is still in its place while its pane opens: its glass goes when its words do. */
internal val Unfold.stays: Float get() = 1f - smoothBetween(0f, 0.12f, share)

/**
 * One of the four instruments: a piece of glass that shows one thing and grows into its pane wherever it is pressed.
 *
 * @param seen how much of it can be seen, 0..1.
 */
@Composable
internal fun Instrument(
    card: Card, seen: () -> Float, unfold: Unfold, onOpen: () -> Unit, menu: () -> List<MenuItem>, content: @Composable BoxScope.() -> Unit,
) {
    val howMuch by rememberUpdatedState(seen)
    // The place can cut only a few panes at once: a card that merely looks in has a body of its own.
    val cut = remember { { smoothBetween(0.09f, 0.15f, howMuch()) } }
    val glass = remember(unfold) { FloatSource { cut() * unfold.stays } }
    val radius = LivingGlassDimens.RadiusCard
    Box(
        Modifier
            .fillMaxSize()
            .unfolds(unfold)
            .placeGlass(radius, strength = glass)
            .standsOverAPage(radius, density = 0.44f) { 1f - cut() }
            .holdsMenu(card.title, menu)
            .glassClickable(radius, onClick = onOpen)
            .semantics { contentDescription = card.title },
        content = content,
    )
}
