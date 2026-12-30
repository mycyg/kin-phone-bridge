package dev.kinbridge.ui.screens.almanac.days

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.kinbridge.ui.Cycle
import dev.kinbridge.ui.CycleNote
import dev.kinbridge.ui.DaysState
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.actions.begunOn
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.collections.immutable.toImmutableList

/** Beginnings that were none. The host can write a day down but not forget it, so what was corrected here is kept on this phone. */
@Stable
internal class Struck(context: Context) {
    private val kept = context.getSharedPreferences("kin_cycle_struck", Context.MODE_PRIVATE)
    var days: Set<String> by mutableStateOf(kept.getStringSet(PLACE, null).orEmpty().toSet())
        private set

    /** Says that nothing began on [day], or with [on] false that it did after all. */
    fun strike(cycle: Ref, day: LocalDate, on: Boolean = true) {
        days = if (on) days + nameOf(cycle, day) else days - nameOf(cycle, day)
        kept.edit().putStringSet(PLACE, days).apply()
    }

    companion object {
        private const val PLACE = "days"
        fun nameOf(cycle: Ref, day: LocalDate) = "${cycle.raw}|$day"
    }
}

@Composable
internal fun rememberStruck(): Struck {
    val context = LocalContext.current.applicationContext
    return remember(context) { Struck(context) }
}

/** As it was meant: without the days that were struck out, and two beginnings close together are one that began with the first. */
internal fun Cycle.asMeant(struck: Set<String>): Cycle {
    val least = (usual.takeIf { it > 0 } ?: length) / 2
    val days = ArrayList<LocalDate>()
    for (day in history) if (Struck.nameOf(ref, day) !in struck && days.lastOrNull()?.let { ChronoUnit.DAYS.between(it, day) < least } != true) days += day
    return if (days.size == history.size) this else begunOn(days)
}

/** The calendar with its cycles as they were meant; what it wrote for one of them moves along. */
internal fun DaysState.asMeant(struck: Set<String>): DaysState {
    val meant = cycles.map { it.asMeant(struck) }
    if (meant == cycles) return this
    val pairs = cycles.zip(meant).filter { (told, now) -> told != now }.associateBy { (told, _) -> told.ref }
    return copy(
        cycles = meant.toImmutableList(),
        items = items.mapNotNull { item ->
            val (told, now) = item.handles.cycle?.let(pairs::get) ?: return@mapNotNull item
            val (before, after) = (told.next ?: return@mapNotNull item) to (now.next ?: return@mapNotNull null)
            val by = ChronoUnit.DAYS.between(before, after) * DayMs
            item.copy(start = item.start?.plus(by), end = item.end?.plus(by), cycle = CycleNote(now.name, now.isPeriod, after))
        }.sortedBy { it.start ?: Long.MAX_VALUE }.toImmutableList(),
    )
}

private const val DayMs = 86_400_000L
