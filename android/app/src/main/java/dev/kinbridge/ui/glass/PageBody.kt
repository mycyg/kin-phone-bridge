package dev.kinbridge.ui.glass

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * What stands below the head of a page and scrolls: it fades before it reaches the head and keeps its
 * last line clear of the dock. A page that holds a list of its own gives that list [fadesAtItsEnds] with
 * `below = false`, and [ShellSpace.foot] as its lower padding.
 */
@Composable
fun PageBody(
    modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), gap: Dp = 14.dp, content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxSize().fadesAtItsEnds(scroll, below = false).verticalScroll(scroll).padding(bottom = LocalShellSpace.current.foot),
        Arrangement.spacedBy(gap), content = content,
    )
}
