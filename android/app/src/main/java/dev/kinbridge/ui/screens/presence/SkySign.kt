package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.SkyWarning
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.unfolds
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel

/** The small sign in the corner: there is a warning, or something is held fast. It opens the sky. */
@Composable
internal fun SkySign(warning: SkyWarning?, held: String?, unfold: Unfold, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val says = warning?.text ?: held ?: return
    val colors = glassColors
    Box(modifier.size(48.dp).glassClickable(17.dp, onClick = onOpen).semantics { contentDescription = says }, Alignment.Center) {
        Box(Modifier.size(38.dp).unfolds(unfold).panel(13.dp), Alignment.Center) {
            if (warning != null) GlassIcon(GlassIcons.Warning, warning.light(colors), 18.dp) else GlassIcon(GlassIcons.Pin, colors.ink, 18.dp)
        }
    }
}
