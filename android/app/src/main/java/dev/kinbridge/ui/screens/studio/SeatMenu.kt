package dev.kinbridge.ui.screens.studio

import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Seat
import dev.kinbridge.ui.Tier
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.everyone
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.note
import dev.kinbridge.ui.word

/**
 * What can be done with a helper in this task: talk to it, let it go further or less far, stop it, ask it to leave.
 */
internal fun seatMenu(
    task: WorkTask, seat: Seat, now: Long, onTalk: () -> Unit, onTier: (Tier) -> Unit, onHalt: () -> Unit, onLeave: () -> Unit,
): List<MenuItem> = buildList {
    val name = seat.helper.name
    val isMine = task.running && !task.confidential
    if (!task.confidential && (seat.leads || task.together)) add(MenuItem(if (seat.leads) "联系 Kin" else Words.beside("给", name, "发消息"), GlassIcons.Chat) { onTalk() })
    if (!seat.leads) {
        Tier.entries.forEachIndexed { index, tier ->
            if (isMine) add(MenuItem(tier.word, detail = tier.note, isChosen = seat.tier == tier, opensGroup = index == 0) { onTier(tier) })
        }
        if (name.contains("Claude", ignoreCase = true) || seat.helper.ref.raw.startsWith("claude", true))
            add(MenuItem("隐私保护 · 始终开启", isEnabled = false, opensGroup = true))
        seat.quota?.let { Words.leftLines(it, now) }?.forEachIndexed { index, line -> add(MenuItem(line, isEnabled = false, opensGroup = index == 0)) }
        if (seat.busy?.run != null) add(MenuItem("停止执行", GlassIcons.Pause, opensGroup = true) { onHalt() })
        if (isMine && task.together) add(MenuItem(Words.beside("移除", name), GlassIcons.Close, isDanger = true, opensGroup = seat.busy?.run == null) { onLeave() })
    }
}

/** Several sit around the table besides Kin, so that one can speak to all of them. */
internal val WorkTask.isACircle: Boolean get() = together && seats.count { !it.leads } > 1

/** Whom the next words are for: Kin, one helper of those around the table, or all of them. */
internal fun peopleMenu(task: WorkTask, to: Ref?, onChoose: (Ref?) -> Unit): List<MenuItem> = buildList {
    task.seats.filter { it.leads || task.together }.forEach { seat ->
        val ref = seat.helper.ref.takeUnless { seat.leads }
        add(MenuItem(seat.helper.name, detail = if (seat.leads) "由 Kin 分配" else seat.tier?.word, isChosen = ref == to) { onChoose(ref) })
    }
    if (task.isACircle) add(MenuItem(everyone.name, isChosen = to == everyone.ref, opensGroup = true) { onChoose(everyone.ref) })
}
