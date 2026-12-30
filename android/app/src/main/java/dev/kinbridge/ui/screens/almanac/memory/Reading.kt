package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.screens.almanac.pages.dayOf
import dev.kinbridge.ui.screens.almanac.pages.excuse
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Something on its way here. It is over when its job is, and [isLost] when the view model had to say that it did not come. */
@Stable
internal class Reading(val again: () -> Unit) {
    var isBusy by mutableStateOf(true)
        internal set
    var isLost by mutableStateOf(false)
        internal set
}

/**
 * Reads something once for each [about], once more when asked, and again when she can be asked again.
 *
 * @param isThere the state holds already what the page begins with, so that this need not be asked for.
 */
@Composable
internal fun rememberReading(about: Any?, vm: KinViewModel, isThere: Boolean, read: () -> Job): Reading {
    var turn by remember { mutableIntStateOf(0) }
    val reading = remember(about, turn) { Reading { turn++ } }
    val latest by rememberUpdatedState(read)
    // Only at first: later the state may still hold the answer to something else.
    val begins = remember { booleanArrayOf(isThere) }
    LaunchedEffect(reading) {
        val isKnown = begins[0]
        begins[0] = false
        if (!isKnown) reading.isLost = vm.fails { latest().join() }
        reading.isBusy = false
    }
    LaunchedEffect(reading) { vm.whenSheIsBack { if (reading.isLost) reading.again() } }
    return reading
}

/** Runs [then] whenever she can be asked again. */
internal suspend fun KinViewModel.whenSheIsBack(then: () -> Unit) =
    state.map { it.connectivity.linkState == LinkState.ONLINE }.distinctUntilChanged().collect { if (it) then() }

/** Nothing is there: because it is on its way, nobody can be asked, it went wrong, or there [is nothing][nothing]. */
@Composable
internal fun Missing(reading: Reading, link: LinkState, lines: Int, nothing: @Composable () -> Unit) {
    val excuse = link.excuse()
    when {
        reading.isBusy -> Waiting(Modifier.padding(6.dp, 10.dp), lines)
        excuse != null -> Empty(excuse)
        reading.isLost -> Again({ reading.again() })
        else -> nothing()
    }
}

/**
 * Whether the view model had to say that something did not work while [doing] it: the actions tell nobody
 * else. The shell takes the message away as soon as it has shown it, so one has to listen meanwhile.
 */
internal suspend fun KinViewModel.fails(doing: suspend () -> Unit): Boolean = coroutineScope {
    var isTold = false
    val ear = launch(Dispatchers.Main.immediate, CoroutineStart.UNDISPATCHED) {
        state.map { it.error }.distinctUntilChanged().drop(1).filterNotNull().collect { isTold = true }
    }
    doing()
    ear.cancel()
    isTold
}

/** 今天, 昨天, 12月24日: the day of a moment. */
internal fun Words.sayDayOf(ms: Long, now: Long): String = sayDay(dayOf(ms), dayOf(now))
