package dev.kinbridge.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What takes a moment to find out, away from the frame. When [about] changes the last one stands until the next is there. */
@Composable
internal fun <T> rememberWorkedOut(first: T, vararg about: Any?, on: CoroutineDispatcher = Dispatchers.Default, work: () -> T): T {
    val latest by rememberUpdatedState(work)
    var found by remember { mutableStateOf(first) }
    LaunchedEffect(*about, on) {
        val now = latest
        found = withContext(on) { now() }
    }
    return found
}
