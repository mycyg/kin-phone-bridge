package dev.kinbridge.ui.actions

import dev.kinbridge.network.RelayException
import dev.kinbridge.network.networkResult
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.Offer
import dev.kinbridge.ui.Words
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import java.net.SocketTimeoutException
import java.util.UUID
import kotlin.coroutines.CoroutineContext

/** Something done to one thing. */
class Deed(
    /** What it is done to. What is done to the same thing keeps its order. */
    val about: String,
    val ask: Ask,
    /** What it touches and has to be read again. */
    val then: List<Ask> = emptyList(),
    val doing: Words.Doing = Words.Doing.ACT,
    /** A word to say once it is done, where nothing on the screen shows it. */
    val said: String? = null,
    /** The same, where the answer has something to tell. */
    val says: (JsonObject) -> String? = { said },
    /** Makes the request just before it leaves, where the whole of something is sent and others may have changed it. */
    val anew: (suspend () -> Ask)? = null,
    /** What the answer itself tells. */
    val learn: (KinUiState, JsonObject) -> KinUiState = { state, _ -> state },
    /** Runs once the host has done it, for instance to empty the field. */
    val done: (JsonObject) -> Unit = {},
    /** What the screen shows from now on. Applied more than once, so it must come to the same. */
    val show: (KinUiState) -> KinUiState = { it },
)

/** Where a request lies in safety from the moment it is done on the screen: the app may be gone before it has left. */
interface Keep {
    suspend fun put(id: String, ask: Ask, until: Long)
    suspend fun deliver(id: String, anew: (suspend () -> Ask)?): JsonObject?
    /** Takes it out again. False when it has left from there in the meantime. */
    suspend fun take(id: String): Boolean
}
/** The way to the host. */
interface Host {
    /** Throws when the host says no. */
    suspend fun send(ask: Ask): JsonObject
    /** What the answer does to the state. */
    suspend fun read(ask: Ask): (KinUiState) -> KinUiState
}

internal const val TAKE_BACK_MS = 6_000L

/**
 * Does things for the pages. The screen shows the result at once; what cannot be undone at the host leaves only after six seconds, and can be
 * taken back until then.
 * Call it from the main thread.
 */
class Deeds(
    private val scope: CoroutineScope, private val state: LayeredState<KinUiState>, private val host: Host, private val keep: Keep,
    private val reading: CoroutineContext = Dispatchers.Default, private val clock: () -> Long = System::currentTimeMillis,
    private val say: (String) -> Unit = {},
) {
    /** The number under which it lies in safety, once [put] is through. */
    private class Safe(val id: String, val put: Deferred<Result<Unit>>, val until: Long)
    private class Held(val deed: Deed, val layer: Long, val timer: Job, val safe: Safe)

    private val held = linkedMapOf<Long, Held>()
    private val underWay = mutableMapOf<String, Job>()
    private var lastOffer = 0L

    fun act(deed: Deed): Job {
        val earlier = held.values.filter { it.deed.about == deed.about }
        val layer = state.lay(deed.show)
        if (earlier.isEmpty()) return leave(deed, layer, null)
        return scope.launch {
            earlier.forEach { it.timer.join() }
            leave(deed, layer, null).join()
        }
    }

    /** Holds it for six seconds. [say] stands beside 撤销. */
    fun later(deed: Deed, say: String, onTheSpot: Boolean = false): Long {
        val offer = Offer(++lastOffer, say, clock() + TAKE_BACK_MS, deed.about, onTheSpot)
        val id = UUID.randomUUID().toString()
        val safe = Safe(id, scope.async { networkResult { keep.put(id, deed.ask, offer.until) } }, offer.until)
        val timer = scope.launch(start = CoroutineStart.LAZY) {
            delay(TAKE_BACK_MS)
            letGo(offer.id)
        }
        held[offer.id] = Held(deed, state.lay(deed.show), timer, safe)
        state.update { it.copy(offers = (it.offers + offer).toImmutableList()) }
        timer.start()
        return offer.id
    }

    /** False when it was too late. */
    fun takeBack(offer: Long): Boolean {
        if (clock() >= (held[offer]?.safe?.until ?: return false)) return false
        val one = withdraw(offer) ?: return false
        scope.launch {
            val cancelled = networkResult {
                one.safe.put.await().getOrThrow()
                keep.take(one.safe.id)
            }
            if (cancelled.getOrDefault(false)) state.lift(one.layer)
            else if (cancelled.isFailure) putBack(one.deed, one.layer, cancelled.exceptionOrNull()!!)
            else leave(one.deed, one.layer, one)
        }
        return true
    }

    fun pageLeft() = Unit
    fun appLeft() = Unit
    fun appBack() = Unit

    private fun letGo(offer: Long) { withdraw(offer)?.let { leave(it.deed, it.layer, it) } }
    private fun withdraw(offer: Long): Held? {
        val one = held.remove(offer) ?: return null
        one.timer.cancel()
        state.update { known -> known.copy(offers = known.offers.filterNot { it.id == offer }.toImmutableList()) }
        return one
    }

    private fun leave(deed: Deed, layer: Long, held: Held?): Job {
        val before = underWay[deed.about]
        val job = scope.launch(start = CoroutineStart.LAZY) {
            before?.join()
            val answer = networkResult {
                if (held == null) host.send(deed.anew?.invoke() ?: deed.ask)
                else {
                    held.safe.put.await().getOrThrow()
                    keep.deliver(held.safe.id, deed.anew)
                }
            }
            val trouble = answer.exceptionOrNull()
            if (trouble == null) settle(deed, layer, answer.getOrNull()) else putBack(deed, layer, trouble)
        }
        underWay[deed.about] = job
        busy()
        job.invokeOnCompletion {
            if (underWay[deed.about] === job) underWay.remove(deed.about)
            busy()
        }
        job.start()
        return job
    }
    private fun busy() {
        val abouts = underWay.keys.toImmutableSet()
        state.update { if (it.busy == abouts) it else it.copy(busy = abouts) }
    }

    private suspend fun settle(deed: Deed, layer: Long, answer: JsonObject?) {
        val readings = deed.then.mapNotNull { ask -> networkResult { host.read(ask) }.getOrNull() }
        networkResult {
            withContext(reading) {
                state.settle(layer) { known ->
                    val shown = deed.show(known)
                    readings.fold(if (answer == null) shown else deed.learn(shown, answer)) { state, change -> change(state) }
                }
            }
        }.onFailure { state.settle(layer, deed.show) }
        if (answer != null) deed.done(answer)
        (if (answer == null) deed.said else deed.says(answer))?.let(say)
    }

    private suspend fun putBack(deed: Deed, layer: Long, trouble: Throwable) {
        state.lift(layer)
        if (deed.about in Slow.all && trouble.isStillAtIt()) return say(Words.stillAtIt)
        state.update { it.copy(error = Words.sayError(trouble, deed.doing)) }
        // Somebody else was faster: show what it has become.
        if (trouble is RelayException.Conflict || trouble is RelayException.HttpError && trouble.code in setOf(404, 410))
            for (ask in deed.then) networkResult { host.read(ask).let { change -> withContext(reading) { state.update(change) } } }
    }
}

/** No answer in time. The way to the host is given half a minute; the host itself may well go on. */
internal fun Throwable.isStillAtIt(): Boolean = this is SocketTimeoutException || this is RelayException.HttpError && code == 504
