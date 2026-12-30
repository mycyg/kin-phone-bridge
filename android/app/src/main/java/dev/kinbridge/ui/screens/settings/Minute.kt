package dev.kinbridge.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay

/** The clock, to the minute, for every 过了多久 on these pages. */
internal val LocalMinute = compositionLocalOf { System.currentTimeMillis() }

@Composable
internal fun rememberMinute(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(60_000 - System.currentTimeMillis() % 60_000)
        value = System.currentTimeMillis()
    }
}
