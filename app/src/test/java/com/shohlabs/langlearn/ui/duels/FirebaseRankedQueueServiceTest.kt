package com.shohlabs.langlearn.ui.duels

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FirebaseRankedQueueServiceTest {
    private val local = "11111111-1111-4111-8111-111111111111"
    private val server = "22222222-2222-4222-8222-222222222222"
    private val other = "33333333-3333-4333-8333-333333333333"
    private val reservation = "44444444-4444-4444-8444-444444444444"
    private val key = RankedQueueKey(local, "en", "chess_30s", "classic", "", false)
    private fun ticket(status: String, generation: String = server) =
        """{"result":{"status":"$status","ticketGeneration":"$generation","expiresAtMs":60000}}"""
    private fun offer(your: Boolean = false, their: Boolean = false, id: String = reservation) =
        """{"result":{"status":"${if(your && their) "both_ready" else "reservation"}","ticketGeneration":"$server","expiresAtMs":45000,"reservationId":"$id","yourReady":$your,"opponentReady":$their,"opponentAlias":"Learner","startAuthorized":${your && their}}}"""

    private class Fake : RankedQueueTransport {
        override var principal = RankedQueuePrincipal("uid", "epoch", "installation")
        var live = true
        var before: () -> Unit = {}
        var after: () -> Unit = {}
        var next: String? = null
        val sent = mutableListOf<Map<String, Any>>()
        override fun current() = live
        override suspend fun exchange(fields: Map<String, Any>, admits: suspend () -> Boolean): String? {
            before()
            if (!admits()) return null
            sent += fields
            after()
            return next
        }
    }

    @Test fun exactRequestAndServerGenerationNeverConfusedWithLocalOperationId() = runBlocking {
        val f = Fake()
        val adapter = FirebaseRankedQueueService(f)
        f.next = ticket("queued")
        assertEquals(RankedQueueReply.Waiting(key), adapter.enqueue(key) { true })
        assertEquals(mapOf("action" to "enqueue", "installId" to "installation", "opId" to local,
            "language" to "en", "timerPolicy" to "chess_30s", "matchFormat" to "classic", "championship" to false), f.sent.single())
        f.next = ticket("queued")
        assertEquals(RankedQueueReply.Waiting(key), adapter.observe(key) { true })
        assertEquals(mapOf("action" to "status", "installId" to "installation", "ticketGeneration" to server), f.sent.last())
        f.next = ticket("cancelled")
        assertEquals(RankedQueueReply.Cleared(key), adapter.cancel(key) { true })
        assertEquals(mapOf("action" to "cancel", "installId" to "installation", "ticketGeneration" to server), f.sent.last())
    }

    @Test fun unknownEnqueueCannotBeRecoveredByNewEnqueueOrGuessedGeneration() = runBlocking {
        val f = Fake()
        val adapter = FirebaseRankedQueueService(f)
        assertEquals(RankedQueueReply.Unconfirmed, adapter.enqueue(key) { true })
        assertEquals(RankedQueueReply.Unconfirmed, adapter.cancel(key) { true })
        assertEquals(RankedQueueReply.Unconfirmed, adapter.recover(key) { true })
        assertEquals(RankedQueueReply.Unconfirmed, adapter.enqueue(key.copy(generation = other)) { true })
        assertEquals(1, f.sent.size)
    }

    @Test fun exactKnownRecoveryIsCancelOnlyAndErrorsNeverBecomeCleared() = runBlocking {
        val f = Fake()
        val adapter = FirebaseRankedQueueService(f)
        f.next = ticket("queued")
        adapter.enqueue(key) { true }
        f.next = """{"result":{"status":"error","error":"SEARCH_UNAVAILABLE"}}"""
        assertEquals(RankedQueueReply.Unconfirmed, adapter.recover(key) { true })
        f.next = ticket("cancelled", other)
        assertEquals(RankedQueueReply.Unconfirmed, adapter.recover(key) { true })
        f.next = ticket("cancelled")
        assertEquals(RankedQueueReply.Cleared(key), adapter.recover(key) { true })
        assertEquals(listOf("enqueue", "cancel", "cancel", "cancel"), f.sent.map { it["action"] })
    }

    @Test fun reservationIsNotMatchedAndExplicitReadyRequiresExactFreshPreview() = runBlocking {
        val f = Fake()
        val adapter = FirebaseRankedQueueService(f)
        f.next = offer()
        assertEquals(RankedQueueReply.Unconfirmed, adapter.enqueue(key) { true })
        assertEquals(listOf("enqueue"), f.sent.map { it["action"] })
        val preview = requireNotNull(adapter.previewReservation(key) { true })
        assertEquals("preview", f.sent.last()["action"])
        assertNull(adapter.readyExplicitly(key, preview.copy()) { true })
        assertNull(adapter.readyExplicitly(key, preview) { false }) // stale callback cannot consume the live preview
        assertEquals(2, f.sent.size)
        f.next = offer(true, true)
        val ready = requireNotNull(adapter.readyExplicitly(key, preview) { true })
        assertTrue(ready.yourReady && ready.opponentReady && ready.startAuthorized)
        assertEquals(mapOf("action" to "ready", "installId" to "installation", "ticketGeneration" to server,
            "reservationId" to reservation), f.sent.last())
        assertNull(adapter.readyExplicitly(key, preview) { true })
        assertEquals(3, f.sent.size)
        assertEquals(RankedQueueReply.Unconfirmed, adapter.observe(key) { true }) // agreement, never active match
    }

    @Test fun invalidOrRetiredAuthorityCannotDispatchOrRevealLateResponse() = runBlocking {
        val f = Fake()
        val adapter = FirebaseRankedQueueService(f)
        var admits = true
        f.next = ticket("queued")
        f.before = { admits = false }
        assertEquals(RankedQueueReply.Unconfirmed, adapter.enqueue(key) { admits })
        assertTrue(f.sent.isEmpty())
        val g = Fake()
        val second = FirebaseRankedQueueService(g)
        g.next = ticket("queued")
        g.after = { g.principal = g.principal.copy() }
        assertEquals(RankedQueueReply.Unconfirmed, second.enqueue(key) { true })
        assertEquals(RankedQueueReply.Unconfirmed, second.recover(key) { true })
        assertEquals(1, g.sent.size)
    }

    @Test fun malformedCancelCannotAdoptNewReservationAndDeclineRequiresExactTerminalState() = runBlocking {
        val f = Fake()
        val adapter = FirebaseRankedQueueService(f)
        f.next = ticket("queued")
        adapter.enqueue(key) { true }
        f.next = offer()
        assertEquals(RankedQueueReply.Unconfirmed, adapter.cancel(key) { true })
        val before = f.sent.size
        assertNull(adapter.previewReservation(key) { true }) // cancel reply cannot mint reservation
        assertEquals(before, f.sent.size)
        assertEquals(RankedQueueReply.Unconfirmed, adapter.observe(key) { true }) // genuine status can expose reservation
        f.next = ticket("cancelled")
        assertEquals(RankedQueueReply.Unconfirmed, adapter.cancel(key) { true }) // reservation cannot become a cancelled queue pointer
        assertEquals(RankedQueueReply.Unconfirmed, adapter.observe(key) { true })
        assertEquals(RankedQueueReply.Unconfirmed, adapter.declineExplicitly(key) { true })
        f.next = ticket("declined", other)
        assertEquals(RankedQueueReply.Unconfirmed, adapter.declineExplicitly(key) { true })
        f.next = ticket("declined")
        assertEquals(RankedQueueReply.Cleared(key), adapter.declineExplicitly(key) { true })
        assertEquals(mapOf("action" to "decline", "installId" to "installation", "ticketGeneration" to server,
            "reservationId" to reservation), f.sent.last())
    }

    @Test fun knownTicketAndReservationCannotChangeExpiryAliasOrMoveReadinessBackward() = runBlocking {
        val f = Fake()
        val adapter = FirebaseRankedQueueService(f)
        f.next = ticket("queued")
        adapter.enqueue(key) { true }
        f.next = ticket("cancelled").replace("60000", "60001")
        assertEquals(RankedQueueReply.Unconfirmed, adapter.cancel(key) { true })
        f.next = offer(their = true)
        assertEquals(RankedQueueReply.Unconfirmed, adapter.observe(key) { true })
        val accepted = requireNotNull(adapter.previewReservation(key) { true })
        assertTrue(accepted.opponentReady)
        f.next = offer(their = true).replace("45000", "45001")
        assertNull(adapter.previewReservation(key) { true })
        f.next = offer(their = true).replace("Learner", "Another")
        assertNull(adapter.previewReservation(key) { true })
        f.next = offer(their = false)
        assertNull(adapter.previewReservation(key) { true })
        f.next = offer(their = true)
        assertNotNull(adapter.previewReservation(key) { true })
    }

    @Test fun actualFirebaseTransportRemainsUnboundAndCannotDispatch() = runBlocking {
        var checked = false
        val transport = FirebaseRankedQueueTransport(Fake().principal) { checked = true; true }
        assertFalse(transport.current())
        assertNull(transport.exchange(requireNotNull(RankedQueueWire.enqueue(transport.principal, key))) {
            throw AssertionError("unbound transport reached admission")
        })
        assertFalse(checked)
    }

    @Test fun strictWireRejectsMalformedAndUnsupportedResults() {
        for (raw in listOf(
            """{"result":{"status":"queued"}}""",
            ticket("queued").replace("60000", "60000.0"),
            ticket("queued").replace("60000", "9007199254740992"),
            ticket("queued").replace("\"status\":\"queued\"", "\"status\":\"error\",\"status\":\"queued\""),
            ticket("queued").replace("\"expiresAtMs\":60000", "\"expiresAtMs\":{}"),
            ticket("queued") + "{}",
            ticket("matched"),
            offer().replace("false,\"opponentReady\"", "true,\"opponentReady\"").replace("\"startAuthorized\":false", "\"startAuthorized\":true"),
            offer().replace("Learner", "Bad<script>"),
        )) assertNull(raw, RankedQueueWire.decode(raw))
        assertNotNull(RankedQueueWire.decode(ticket("queued")))
        assertNotNull(RankedQueueWire.decode(offer()))
        assertNull(RankedQueueWire.enqueue(Fake().principal, key.copy(language = "ru")))
        assertNull(RankedQueueWire.enqueue(Fake().principal, key.copy(topicFilter = "x")))
        assertNull(RankedQueueWire.enqueue(Fake().principal, key.copy(championship = true)))
        assertNull(RankedQueueWire.enqueue(Fake().principal, key.copy(timerPolicy = "chess_45s")))
        assertNull(RankedQueueWire.enqueue(Fake().principal, key.copy(timerPolicy = "per_turn_30s")))
        assertNull(RankedQueueWire.enqueue(Fake().principal, key.copy(timerPolicy = "per_turn_45s")))
        assertNull(RankedQueueWire.enqueue(Fake().principal, key.copy(timerPolicy = "per_turn_60s")))
        assertNull(RankedQueueWire.decode(offer(id = server)))
    }
}
