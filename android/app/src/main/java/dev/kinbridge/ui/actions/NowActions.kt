package dev.kinbridge.ui.actions

import dev.kinbridge.ui.*
import kotlinx.collections.immutable.toImmutableList

/** 此刻: what she makes of you, and where she is wrong. */
class NowActions internal constructor(private val desk: Desk) {
    /** You know better how you are: it holds for six hours. */
    fun correct(axis: OwnerAxisName, band: OwnerBand, note: String? = null) =
        act(NowRequests.correct(axis, band, note?.ifBlank { null })) { you ->
            you.copy(axes = you.axes.map { if (it.axis == axis) it.copy(band = band, yourWord = true) else it }.toImmutableList())
        }
    /** Lets her read for herself again; without an axis, all of it. */
    fun takeBack(axis: OwnerAxisName? = null) = act(NowRequests.takeBack(axis)) { you ->
        you.copy(axes = you.axes.map { if (axis == null || it.axis == axis) it.copy(yourWord = false) else it }.toImmutableList())
    }
    /** 今天别读我, or do again. */
    fun notToday(resting: Boolean) = act(NowRequests.notToday(resting)) { it.copy(resting = resting) }
    /** What is wrong with her, if anything is: asked for when somebody looks at what is on her mind. */
    fun readHealth() = desk.read(HouseRequests.health)

    private fun act(ask: Ask, change: (OwnerReading) -> OwnerReading) = desk.act(Deed("owner-state", ask, doing = Words.Doing.SAVE,
        learn = { state, answer -> state.withSection("owner-state", answer, desk.now, zone = desk.zone) },
    ) { state -> state.copy(now = state.now.copy(you = state.now.you?.let(change))) })
}
