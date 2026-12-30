package dev.kinbridge.ui.actions

import dev.kinbridge.network.OutboxProcessor

/** Lets the outbox look after what is done on the screen and has not left yet. */
internal class OutboxKeep(private val outbox: OutboxProcessor) : Keep {
    override suspend fun put(id: String, ask: Ask, until: Long) {
        outbox.keep(id, ask.route, ask.body.toString(), until)
    }
    override suspend fun deliver(id: String, anew: (suspend () -> Ask)?) =
        outbox.deliver(id, anew?.let { make -> suspend { make().body.toString() } })
    override suspend fun take(id: String) = outbox.take(id)
}
