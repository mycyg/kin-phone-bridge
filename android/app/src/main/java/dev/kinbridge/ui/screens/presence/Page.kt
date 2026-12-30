package dev.kinbridge.ui.screens.presence

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DaysState
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.Health
import dev.kinbridge.ui.MoodGroup
import dev.kinbridge.ui.NowState
import dev.kinbridge.ui.Wish
import dev.kinbridge.ui.WorkState
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.Unfold
import java.time.ZoneId

/** Told beside her moods, each 0..100. */
@Immutable
internal data class Drives(val intimacy: Int?, val energy: Int?, val boredom: Int?)

/** What there is to say at this minute. The cards and their panes read the same. */
@Immutable
internal class Page(val her: NowState, val days: DaysState, work: WorkState, val health: Health?, drives: Drives, val now: Long, val zone: ZoneId) {
    val today = dayOf(now, zone)
    val ahead = days.ahead(now, zone)
    val tasks: List<WorkTask> = work.underWay()
    val moods: List<MoodGroup> by lazy {
        // Her energy is told with the story of the day.
        val energy = drives.energy ?: days.stories[today]?.moods?.lastOrNull { it.at <= now }?.energy
        her.moodGroups.withDrives(drives.intimacy, energy, drives.boredom)
    }
    val strongest by lazy { her.strongest() }

    /** Something of her has been read already. */
    val isRead = her.feeling != null || her.moods.isNotEmpty() || her.thought != null
    val areDaysRead = isRead || days.items.isNotEmpty() || today in days.stories

    /** 18 分钟前, or what she is busy with this minute. */
    val since: String? = Words.nowSays(her, health) ?: her.thought?.at?.let { Words.sayAgo(it, now) }

    /** What one says to hear more of what she is thinking about. */
    fun asksForMore(): String? = her.thought?.text?.let { "你在想「${firstClauses(it, 40).replace(justNow, "").trimEnd('。')}」，说给我听听。" }
}

private val justNow = Regex("^刚[才刚]")

/** As many whole clauses as fit, so that nothing has to be broken off. */
internal fun firstClauses(text: String, room: Int): String {
    if (text.length <= room) return text
    val out = StringBuilder()
    for (clause in clause.findAll(text)) {
        if (out.isNotEmpty() && out.length + clause.value.length > room) break
        out.append(clause.value)
    }
    return if (out.isNotEmpty() && out.last() in "，；") out.dropLast(1).toString() + "。" else out.toString()
}
private val clause = Regex("[^，。；！？]+[，。；！？]?")

internal enum class Pane { NEXT, MIND, MOOD, YOU, SKY }

/** One open pane. [from] is what it has grown out of and goes back into. */
@Immutable
internal class Opened(val pane: Pane, val from: Unfold, val isCorrecting: Boolean)

/** Which pane is open. Every one of them has a place on the page it grows out of. */
@Stable
internal class Panes {
    private val places = Pane.entries.associateWith { Unfold() }

    /** What she says under the bead leads to her mood as well. */
    val herWords = Unfold()
    var opened by mutableStateOf<Opened?>(null)
        private set

    fun placeOf(pane: Pane): Unfold = places.getValue(pane)
    fun open(pane: Pane, from: Unfold = placeOf(pane), isCorrecting: Boolean = false) {
        opened = Opened(pane, from, isCorrecting)
    }
    fun close() {
        opened = null
    }
}

/** What can be done from here. */
@Stable
internal class PageDeeds(
    val talk: (String?) -> Unit, val openTask: (WorkTask?) -> Unit, val openDays: (AlmanacTab, DayItem?) -> Unit, val openHouse: (HousePage?) -> Unit,
    val finish: (DayItem) -> Unit, val letGo: (Wish) -> Unit, val release: (HeldThing) -> Unit, val notToday: (Boolean) -> Unit, val readHealth: () -> Unit,
) {
    val ahead = AheadDeeds(talk, finish, letGo, openDay = { openDays(AlmanacTab.DAYS, it) }, openTask = openTask)
}
