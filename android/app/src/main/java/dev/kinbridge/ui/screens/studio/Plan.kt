package dev.kinbridge.ui.screens.studio

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kinbridge.ui.Crew
import dev.kinbridge.ui.CrewMember
import dev.kinbridge.ui.Place
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Tier
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.NewTask

/** What has been chosen for a new task so far. Whatever was not touched has a good default. */
@Stable
internal class Plan(said: String = "") {
    var text by mutableStateOf(said)

    /** Who was lit. Nobody: then Kin picks. */
    var lit: Set<Ref> by mutableStateOf(emptySet())
    /** 先各写各的. */
    var isApart by mutableStateOf(false)
    /** Null: a place made for it, that nothing outside is touched from. */
    var place: Place? by mutableStateOf(null)
    var hasCopies by mutableStateOf(false)
    /** Null: each by its own rule. */
    var tier: Tier? by mutableStateOf(null)
    /** Null while nobody wants to give it a name. */
    var name: String? by mutableStateOf(null)

    fun forget() {
        text = ""
        lit = emptySet()
        isApart = false
        place = null
        hasCopies = false
        tier = null
        name = null
    }
}

/** Whoever can be asked. */
internal fun Crew?.present(): List<CrewMember> = this?.takeIf { it.together }?.helpers.orEmpty().filter { it.ready }

/** The lit ones, in the order in which they stand. */
internal fun Plan.chosenOf(crew: Crew?): List<CrewMember> = crew.present().filter { it.helper.ref in lit }

/** How it goes to the host: round and worktree isolation are independent. */
internal fun Plan.taskOf(said: String, crew: Crew?): NewTask {
    val chosen = chosenOf(crew)
    val text = said.trim()
    val called = name?.trim()?.ifEmpty { null } ?: text.lineSequence().first().trim().let { if (it.length > 26) it.take(25) + "…" else it }
    return NewTask(
        text, called, place?.ref,
        chosen.map { it.helper.ref }.ifEmpty { null }, hasCopies && place != null && crew?.apart == true,
        independent = isApart && chosen.size != 1, tier = tier, configVersion = crew?.version,
    )
}
