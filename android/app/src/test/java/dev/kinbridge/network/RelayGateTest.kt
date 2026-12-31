package dev.kinbridge.network

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test

class RelayGateTest {
    private val gate = RelayGate()
    private fun request(route: String, id: Boolean = false) = Request.Builder()
        .url("https://relay.invalid/kin/$route").apply {
            if (route != "read") post((if (id) """{"requestId":"synthetic"}""" else "{}").toRequestBody())
            if (id) header("X-Client-Request-Id", "synthetic")
        }.build()

    @Test fun boundsParallelRequests() = runTest {
        var peak = 0
        var active = 0
        List(14) { async { gate.run(request("read")) {
            peak = maxOf(peak, ++active)
            delay(40)
            active--
        } } }.awaitAll()
        assertEquals(4, peak)
    }

    @Test fun cancellationStopsBackoff() = runTest {
        var calls = 0
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run(request("read")) {
                calls++
                throw RelayException.HttpError(503, """{"error":"relay_busy"}""")
            }
        }
        job.cancelAndJoin()
        assertEquals(1, calls)
        assertTrue(job.isCancelled)
    }

    @Test fun retriesBusyReadsAndIdentifiedWritesOnly() = runTest {
        suspend fun attempts(req: Request, body: String = "relay_busy", operation: Boolean = false): Int {
            var calls = 0
            try {
                gate.run(req, operation) {
                    calls++
                    throw RelayException.HttpError(503, body)
                }
            } catch (_: RelayException.HttpError) { }
            return calls
        }
        assertEquals(3, attempts(request("read")))
        assertEquals(3, attempts(request("recall")))
        assertEquals(1, attempts(request("write", true)))
        assertEquals(1, attempts(request("memory/sleep/run", true)))
        assertEquals(3, attempts(request("memory/sleep/run", true), """{"error":"relay_busy"}""", operation = true))
        assertEquals(1, attempts(request("read"), """{"error":"other","message":"relay_busy"}"""))
        assertEquals(1, attempts(request("write")))
        assertEquals(1, attempts(request("read"), "mac_offline"))
    }
}
