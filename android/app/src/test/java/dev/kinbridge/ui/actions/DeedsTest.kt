package dev.kinbridge.ui.actions

import dev.kinbridge.network.RelayException
import dev.kinbridge.ui.*
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class DeedsTest {
    /** A host that writes down what reaches it, and an outbox in memory. */
    private class House(scope: TestScope) : Host, Keep {
        val sent = mutableListOf<String>()
        val read = mutableListOf<String>()
        var savedUntil: Long? = null
        val kept = mutableMapOf<String, Ask>()
        var said = listOf<String>()
        var trouble: Throwable? = null
        var gate: CompletableDeferred<Unit>? = null
        var known = { state: KinUiState -> state }
        val state = LayeredState(KinUiState(days = DaysState(wishes = listOf("a", "b").map(::wish).toImmutableList())))
        val deeds = Deeds(scope.backgroundScope, state, this, this, EmptyCoroutineContext, { scope.testScheduler.currentTime }) { said = said + it }
        override suspend fun send(ask: Ask): JsonObject {
            sent += ask.body!!.str("id")!!
            gate?.await()
            trouble?.let { throw it }
            return payload("""{"ok":true}""")
        }
        override suspend fun read(ask: Ask): (KinUiState) -> KinUiState { read += ask.route; return known }
        override suspend fun put(id: String, ask: Ask, until: Long) { kept[id] = ask; savedUntil = until }
        override suspend fun deliver(id: String, anew: (suspend () -> Ask)?): JsonObject? {
            val ask = kept[id] ?: return null
            return send(anew?.invoke() ?: ask).also { kept.remove(id) }
        }
        override suspend fun take(id: String) = kept.remove(id) != null
        val wishes get() = state.value.days.wishes.map { it.ref.raw }
        fun remove(id: String, about: String = id) = deeds.later(deed(id, about), "收起来了")
        fun deed(id: String, about: String = id, anew: (suspend () -> Ask)? = null) = Deed(about, sends("desires/archive") { known("id", id) }, listOf(reads("home")), anew = anew) { it.without(id) }
    }
    private companion object {
        fun wish(id: String) = Wish(Ref(id), id, null, null, null)
        fun KinUiState.without(id: String) = copy(days = days.copy(wishes = days.wishes.filterNot { it.ref.raw == id }.toImmutableList()))
    }
    private fun house(test: suspend TestScope.(House) -> Unit) = runTest(UnconfinedTestDispatcher()) { test(House(this)) }

    @Test fun shownAtOnceAndSentOnceAfterSixSeconds() = house { house ->
        house.remove("a")
        assertEquals(listOf("b"), house.wishes)
        assertEquals("收起来了" to 6_000L, house.state.value.offers.single().let { it.text to it.until })
        assertEquals("in safety from the first moment", listOf("a"), house.kept.values.map { it.body!!.str("id") })
        assertEquals(6_000L, house.savedUntil)
        advanceTimeBy(5_999)
        runCurrent()
        assertEquals(emptyList<String>(), house.sent)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("a"), house.sent)
        advanceTimeBy(60_000)
        assertEquals(listOf("a"), house.sent)
        assertEquals(listOf("home"), house.read)
        assertEquals(listOf("b"), house.wishes)
        assertTrue(house.state.value.offers.isEmpty() && house.state.value.busy.isEmpty())
        assertTrue("and out again once it has arrived", house.kept.isEmpty())
    }

    @Test fun takenBackItNeverLeaves() = house { house ->
        val offer = house.remove("a")
        advanceTimeBy(5_999)
        assertTrue(house.deeds.takeBack(offer))
        assertTrue("nor from where it lay", house.kept.isEmpty())
        assertEquals(listOf("a", "b"), house.wishes)
        advanceTimeBy(60_000)
        assertEquals(emptyList<String>(), house.sent)
        assertFalse("only once", house.deeds.takeBack(offer))
        val late = house.remove("b")
        advanceTimeBy(6_000)
        assertFalse("too late", house.deeds.takeBack(late))
        runCurrent()
        assertEquals(listOf("a"), house.wishes)
    }

    @Test fun whatIsReadMeanwhileDoesNotBringItBack() = house { house ->
        val offer = house.remove("a")
        house.state.update { it.copy(days = it.days.copy(wishes = listOf("a", "b", "c").map(::wish).toImmutableList())) }
        assertEquals(listOf("b", "c"), house.wishes)
        house.deeds.takeBack(offer)
        assertEquals("and taken back, it is as fresh as the rest", listOf("a", "b", "c"), house.wishes)
    }

    @Test fun leavingThePageKeepsTheDeadline() = house { house ->
        house.remove("a")
        house.remove("b")
        house.deeds.pageLeft()
        advanceTimeBy(5999)
        assertTrue(house.sent.isEmpty())
        advanceTimeBy(2)
        assertEquals(listOf("a", "b"), house.sent)
        advanceTimeBy(60_000)
        assertEquals("and not again", 2, house.sent.size)
    }

    @Test fun anotherOneOnTheSameThingSendsTheFirstAndKeepsTheOrder() = house { house ->
        house.gate = CompletableDeferred()
        house.remove("a", about = "cycle")
        house.deeds.act(house.deed("b", about = "cycle"))
        assertTrue(house.sent.isEmpty())
        advanceTimeBy(6001)
        assertEquals("the second waits for the first to arrive", listOf("a"), house.sent)
        assertEquals(setOf("cycle"), house.state.value.busy.toSet())
        house.gate!!.complete(Unit)
        assertEquals(listOf("a", "b"), house.sent)
        assertTrue(house.state.value.busy.isEmpty())
        house.remove("a", about = "one")
        house.remove("b", about = "another")
        assertEquals("things of their own do not hurry each other", 2, house.sent.size)
    }

    @Test fun aFailurePutsItBackAndSaysWhy() = house { house ->
        house.trouble = RelayException.HttpError(500, "{}")
        house.remove("a")
        advanceTimeBy(6_001)
        assertEquals(listOf("a", "b"), house.wishes)
        assertEquals("没成，再试一次", house.state.value.error)
        assertEquals(1, house.kept.size)
        assertEquals("a host in trouble is not asked again", emptyList<String>(), house.read)
        house.trouble = IOException("timeout")
        house.deeds.act(house.deed("a"))
        assertEquals("没连上，过一会儿再试", house.state.value.error)
        house.trouble = RelayException.Conflict("{}")
        house.known = { it.without("b") }
        house.deeds.act(house.deed("a"))
        assertEquals("刚刚有变动，看一眼再试", house.state.value.error)
        assertEquals("what it has become is read", listOf("a"), house.wishes)
    }

    @Test fun whenTheAppLeavesItIsPutIntoSafetyAndSent() = house { house ->
        house.gate = CompletableDeferred()
        house.remove("a")
        house.deeds.appLeft()
        assertTrue(house.sent.isEmpty())
        advanceTimeBy(6001)
        assertEquals(listOf("a"), house.kept.values.map { it.body!!.str("id") })
        assertEquals(listOf("a"), house.sent)
        house.gate!!.complete(Unit)
        assertTrue("and out again once it has arrived", house.kept.isEmpty())
        house.deeds.appBack()
        advanceTimeBy(60_000)
        assertEquals(listOf("a"), house.sent)
        assertEquals(listOf("b"), house.wishes)
    }

    @Test fun withoutANetworkInTheBackgroundItStaysSafeUntilTheAppIsBack() = house { house ->
        house.trouble = IOException("no network")
        house.remove("a")
        house.deeds.appLeft()
        assertEquals(1, house.kept.size)
        assertNull("nobody is there to read it", house.state.value.error)
        assertEquals("it is still done", listOf("b"), house.wishes)
        house.trouble = null
        house.deeds.appBack()
        assertTrue(house.sent.isEmpty())
        advanceTimeBy(6001)
        assertEquals(listOf("a"), house.sent)
        assertTrue(house.kept.isEmpty())
        assertEquals(listOf("b"), house.wishes)
    }

    @Test fun whatTheOutboxHasSentMeanwhileIsNotSentTwice() = house { house ->
        house.remove("a")
        house.deeds.appLeft()
        // The worker claimed and finished the row as its deadline passed.
        advanceTimeBy(6000)
        house.deliver(house.kept.keys.single(), null)
        house.deeds.appBack()
        runCurrent()
        assertEquals(listOf("a"), house.sent)
        assertEquals(listOf("home"), house.read)
        assertEquals(listOf("b"), house.wishes)
    }

    @Test fun aRefusalInTheBackgroundIsRetained() = house { house ->
        house.trouble = RelayException.HttpError(404, "{}")
        house.remove("a")
        house.deeds.appLeft()
        advanceTimeBy(6001)
        assertEquals(1, house.kept.size)
        assertEquals("它已经不在了", house.state.value.error)
        assertEquals(listOf("a", "b"), house.wishes)
    }

    @Test fun whatTakesLongerThanTheRelayWaitsIsNoFailure() = house { house ->
        house.trouble = RelayException.HttpError(504, """{"error":"relay_timeout"}""")
        house.deeds.act(house.deed("a", about = Slow.TIDY_MEMORY))
        assertEquals(listOf("还没忙完，过一会儿再来看"), house.said)
        assertNull(house.state.value.error)
        house.deeds.act(house.deed("a"))
        assertEquals("家里的电脑没应声，过一会儿再试", house.state.value.error)
    }

    @Test fun aReadingThatCannotBeUnderstoodLeavesWhatWasDone() = house { house ->
        house.known = { error("odd answer") }
        house.deeds.act(house.deed("a"))
        assertEquals(listOf("b"), house.wishes)
        assertTrue(house.state.value.busy.isEmpty())
    }

    @Test fun aWholeIsMadeAnewJustBeforeItLeaves() = house { house ->
        house.deeds.later(house.deed("a", anew = { sends("desires/archive") { known("id", "fresh") } }), "删掉了")
        advanceTimeBy(6_001)
        assertEquals(listOf("fresh"), house.sent)
        house.deeds.later(house.deed("a", anew = { error("no time for that") }), "删掉了")
        house.deeds.appLeft()
        assertEquals(listOf("fresh"), house.sent)
        advanceTimeBy(6001)
        assertEquals(listOf("fresh"), house.sent)
    }

    @Test fun theAnswerIsPutUnderTheLayerInOneStep() = house { house ->
        val seen = mutableListOf<List<String>>()
        house.known = { it.copy(days = it.days.copy(wishes = listOf("b", "c").map(::wish).toImmutableList())) }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { house.state.state.collect { seen += it.days.wishes.map { wish -> wish.ref.raw } } }
        house.deeds.act(house.deed("a"))
        assertEquals(listOf(listOf("a", "b"), listOf("b"), listOf("b", "c")), seen.zip(seen.drop(1) + listOf(emptyList<String>())).filter { (one, next) -> one != next }.map { it.first })
    }
}
