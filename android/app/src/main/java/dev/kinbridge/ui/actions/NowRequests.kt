package dev.kinbridge.ui.actions

import dev.kinbridge.ui.OwnerAxisName
import dev.kinbridge.ui.OwnerBand
import kotlinx.serialization.json.put

internal object NowRequests {
    val reading = reads("owner-state")
    private val axes = mapOf(OwnerAxisName.ENERGY to "energy", OwnerAxisName.COMPANY to "company", OwnerAxisName.LOAD to "load")
    private val bands = mapOf(OwnerBand.LOW to "low", OwnerBand.STEADY to "steady", OwnerBand.HIGH to "high")

    fun correct(axis: OwnerAxisName, band: OwnerBand, note: String?) = sends("owner-state") {
        put("action", "correct")
        put("axis", axes.getValue(axis))
        put("band", bands.getValue(band))
        known("note", note)
    }
    /** Without an axis, everything one has said. */
    fun takeBack(axis: OwnerAxisName?) = sends("owner-state") {
        put("action", "clear-correction")
        known("axis", axis?.let(axes::getValue))
    }
    fun notToday(resting: Boolean) = sends("owner-state") {
        put("action", "opt-out-today")
        put("enabled", resting)
    }
}
