package dev.kinbridge.ui.actions

import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.Words
import kotlinx.coroutines.Job
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** All that the actions of a page know of the view model. */
interface Desk {
    val state: KinUiState
    val now: Long get() = System.currentTimeMillis()
    val zone: ZoneId get() = ZoneId.systemDefault()

    /** Does it now. */
    fun act(deed: Deed): Job
    /** Does it in six seconds, with [say] and 撤销 until then: in a message of the shell, or [onTheSpot], where the thing itself shows it. */
    fun later(deed: Deed, say: String, onTheSpot: Boolean = false): Long
    /** Reads something and puts it into the state. */
    fun read(ask: Ask): Job
    /** An answer as it came, for whoever has to send it back. */
    suspend fun ask(ask: Ask): JsonObject
    /** Something only the phone knows. */
    fun change(change: (KinUiState) -> KinUiState)
    /** Words that must not get lost: without a network they wait in the outbox. [done] runs once they have arrived. */
    fun write(kind: String, ask: Ask, done: suspend () -> Unit): Job
    /** One sentence for why something was not even tried. */
    fun refuse(text: String)
}

internal val Desk.today: LocalDate get() = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
/** The thing is not there any more, or not in the shape it was shown in. */
internal fun Desk.outdated() = refuse(Words.changed)

/** What takes long enough that a page may want to show it: look for it in [KinUiState.busy]. */
object Slow {
    const val TIDY_TRAITS = "traits"
    const val TIDY_MEMORY = "memory/sleep"
    const val SYNC_WECHAT = "wechat"
    const val CHECK_HEALTH = "health"
    const val LAUNCH = "launch"
    /** Those that may take longer than an answer is waited for. */
    internal val all = setOf(TIDY_TRAITS, TIDY_MEMORY, SYNC_WECHAT, CHECK_HEALTH)
}
