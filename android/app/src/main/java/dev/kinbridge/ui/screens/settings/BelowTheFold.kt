package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.kinbridge.ui.glass.LocalReducedMotion
import kotlinx.coroutines.delay

/** About as long as a page takes to slide in. */
private const val ArrivalMs = 420L

/** What one does not see at first is built when the page has arrived. It sets out sooner for it. */
@Composable
internal fun ColumnScope.BelowTheFold(content: @Composable ColumnScope.() -> Unit) {
    var isDue by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(ArrivalMs)
        isDue = true
    }
    // On a tall screen the first of it may be in sight already.
    AnimatedVisibility(isDue, enter = if (LocalReducedMotion.current) EnterTransition.None else fadeIn(tween(220)), exit = ExitTransition.None) { Column(content = content) }
}
