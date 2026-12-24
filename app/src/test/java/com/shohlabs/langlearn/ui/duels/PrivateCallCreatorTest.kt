package com.shohlabs.langlearn.ui.duels

import com.shohlabs.langlearn.core.PrivateChallengeCapability
import com.shohlabs.langlearn.data.duels.PrivateCallOperation
import com.shohlabs.langlearn.data.duels.PrivateCallReply
import com.shohlabs.langlearn.data.duels.PrivateCallRequest
import com.shohlabs.langlearn.data.duels.PrivateCallService
import com.shohlabs.langlearn.data.duels.PrivateCallWire
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.PracticePresentation
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.shohlabs.langlearn.data.duels.PrivateCallWire.ParticipantReply

class PrivateCallCreatorTest {
    // Exact creator DTO records extracted without rewriting from the actual
    // synthetic backend fixture Git blob144a211b6520f19d9f0bc957073518d0c5839501.
    // All tokens are synthetic and no transport is used.
    private data class Record(val method: String, val operation: PrivateCallOperation, val request: PrivateCallRequest,
                              val rawRequest: String, val expected: PrivateCallReply, val rawReply: String)
    private val records = listOf(
        Record("create", PrivateCallOperation.CREATE, PrivateCallRequest.Create("create-1", "synthetic-en-v1"), """{"requestId":"create-1","lexiconVersion":"synthetic-en-v1"}""", PrivateCallReply.Created("N_7oM6FRcIGAJzQCIVNRwQ", requireNotNull(PrivateChallengeCapability.parse("EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA")), 910000L), """{"status":"waiting","callId":"N_7oM6FRcIGAJzQCIVNRwQ","token":"EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA","expiresAtMs":910000}"""),
        Record("lookupCreateReceipt", PrivateCallOperation.LOOKUP_CREATE, PrivateCallRequest.Create("create-1", "synthetic-en-v1"), """{"requestId":"create-1","lexiconVersion":"synthetic-en-v1"}""", PrivateCallReply.Created("N_7oM6FRcIGAJzQCIVNRwQ", requireNotNull(PrivateChallengeCapability.parse("EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA")), 910000L), """{"status":"waiting","callId":"N_7oM6FRcIGAJzQCIVNRwQ","token":"EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA","expiresAtMs":910000}"""),
        Record("creatorStatus", PrivateCallOperation.CREATOR_STATUS, PrivateCallRequest.Status("N_7oM6FRcIGAJzQCIVNRwQ"), """{"callId":"N_7oM6FRcIGAJzQCIVNRwQ"}""", PrivateCallReply.Waiting("N_7oM6FRcIGAJzQCIVNRwQ", 910000L), """{"status":"waiting","callId":"N_7oM6FRcIGAJzQCIVNRwQ","expiresAtMs":910000}"""),
        Record("creatorStatus", PrivateCallOperation.CREATOR_STATUS, PrivateCallRequest.Status("N_7oM6FRcIGAJzQCIVNRwQ"), """{"callId":"N_7oM6FRcIGAJzQCIVNRwQ"}""", PrivateCallReply.Reserved("qf6pLf443hErFZbgLSlelw", 1L, 25000L), """{"status":"reserved","matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"readyDeadlineMs":25000}"""),
        Record("creatorStatus", PrivateCallOperation.CREATOR_STATUS, PrivateCallRequest.Status("N_7oM6FRcIGAJzQCIVNRwQ"), """{"callId":"N_7oM6FRcIGAJzQCIVNRwQ"}""", PrivateCallReply.Unknown, """{"status":"unknown"}"""),
        Record("creatorStatus", PrivateCallOperation.CREATOR_STATUS, PrivateCallRequest.Status("N_7oM6FRcIGAJzQCIVNRwQ"), """{"callId":"N_7oM6FRcIGAJzQCIVNRwQ"}""", PrivateCallReply.Closed, """{"status":"closed"}"""),
        Record("create", PrivateCallOperation.CREATE, PrivateCallRequest.Create("create-2", "synthetic-en-v1"), """{"requestId":"create-2","lexiconVersion":"synthetic-en-v1"}""", PrivateCallReply.Created("9OecyMMpwVpgsczWRD94FA", requireNotNull(PrivateChallengeCapability.parse("ln8BQTPYbDXwrMS70H-3H-8fKX3P-MofwwY_jV4XK7U")), 910000L), """{"status":"waiting","callId":"9OecyMMpwVpgsczWRD94FA","token":"ln8BQTPYbDXwrMS70H-3H-8fKX3P-MofwwY_jV4XK7U","expiresAtMs":910000}"""),
        Record("cancel", PrivateCallOperation.CANCEL, PrivateCallRequest.Cancel("9OecyMMpwVpgsczWRD94FA", "cancel-1"), """{"callId":"9OecyMMpwVpgsczWRD94FA","requestId":"cancel-1"}""", PrivateCallReply.Cancelled, """{"status":"cancelled"}"""),
        Record("lookupCancelReceipt", PrivateCallOperation.LOOKUP_CANCEL, PrivateCallRequest.Cancel("9OecyMMpwVpgsczWRD94FA", "cancel-1"), """{"callId":"9OecyMMpwVpgsczWRD94FA","requestId":"cancel-1"}""", PrivateCallReply.Cancelled, """{"status":"cancelled"}"""),
        Record("creatorStatus", PrivateCallOperation.CREATOR_STATUS, PrivateCallRequest.Status("9OecyMMpwVpgsczWRD94FA"), """{"callId":"9OecyMMpwVpgsczWRD94FA"}""", PrivateCallReply.Closed, """{"status":"closed"}"""),
    )

    @Test fun actualBackendCreatorRecordsDecodeAndEncodeExactBytes() {
        for (record in records) {
            assertEquals(record.method, record.operation.wireName)
            assertEquals(record.rawRequest, PrivateCallWire.encode(record.operation, record.request)?.toString(Charsets.US_ASCII))
            val decoded = PrivateCallWire.decode(record.operation, record.rawReply.toByteArray(Charsets.US_ASCII))
            assertEquals(record.expected, decoded)
            if (decoded is PrivateCallReply.Created) {
                assertTrue(!decoded.toString().contains(decoded.capability.wireValue()))
            }
        }
    }

    @Test fun strictCreatorCodecRejectsWrongTypesDuplicateExtraAndNoncanonicalNumbers() {
        val real = records.first().rawReply
        for (invalid in listOf(
            real + "{}",
            real.replace("\"status\":\"waiting\"", "\"status\":\"waiting\",\"status\":\"waiting\""),
            real.replace("\"expiresAtMs\":910000", "\"expiresAtMs\":\"910000\""),
            real.replace("910000", "9.1e5"), real.replace("910000", "0910000"),
            real.replace("910000", "-0"), real.replace("910000", "9007199254740992"),
            real.replace("\"status\":\"waiting\"", "\"status\":\"waiting\",\"ref\":\"ZB-ABC123\""),
            real.replace("\"token\":", "\"token\\u0000\":"),
        )) assertNull(PrivateCallWire.decode(PrivateCallOperation.CREATE, invalid.toByteArray()))
        assertNull(PrivateCallWire.decode(PrivateCallOperation.CREATOR_STATUS, real.toByteArray()))
        assertNull(PrivateCallWire.decode(PrivateCallOperation.CREATE, """{"status":"unknown"}""".toByteArray()))
        assertNull(PrivateCallWire.decode(PrivateCallOperation.LOOKUP_CREATE, """{"status":"unavailable"}""".toByteArray()))
        assertNull(PrivateCallWire.decode(PrivateCallOperation.CREATE, byteArrayOf(0xff.toByte())))
        assertNull(PrivateCallWire.encode(PrivateCallOperation.CREATE, PrivateCallRequest.Create("bad id", "v1")))
    }

    private val service = object : PrivateCallService {
        override suspend fun exchange(operation: PrivateCallOperation, request: ByteArray,
                                      currentLocalAdmission: suspend () -> Boolean): ByteArray =
            error("No transport in controller fixtures")
    }

    private suspend fun lease(): PrivateCallLease {
        val settings = SettingsRepository(MemoryStore())
        settings.updatePurchases(StudyPlan.PRO, false)
        checkNotNull(settings.addProfile("Creator", "", "", ProfileKind.ADULT, nowMs = 42L))
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val frame = settings.practicePresentation.value
        assertNull(privateCallLease(owner, frame, frame, Any(), "synthetic-en-v1", null))
        assertNull(privateCallLease(owner, frame, PracticePresentation(), Any(), "synthetic-en-v1", service))
        assertNull(privateCallLease(owner.copy(registered = false), frame, frame, Any(), "synthetic-en-v1", service))
        return requireNotNull(privateCallLease(owner, frame, frame, Any(), "synthetic-en-v1", service))
    }

    private fun receipt(): PrivateCallReply.Created =
        requireNotNull(PrivateCallWire.decode(PrivateCallOperation.CREATE, records.first().rawReply.toByteArray())) as PrivateCallReply.Created

    @Test fun unknownCreateCanOnlyReadSameRequestAndConfirmedShareRequiresSameWaitingStatus() = runBlocking {
        val lease = lease()
        var generated = 0
        val controller = PrivateCallController { "request-${++generated}" }
        val oldRender = controller.revision
        val create = requireNotNull(controller.begin(lease, PrivateCallAction.CREATE, oldRender))
        controller.finish(create, null) { error("unknown create share") }
        assertNull(controller.begin(lease, PrivateCallAction.CREATE, controller.revision))
        assertNull(controller.begin(lease, PrivateCallAction.CHECK, controller.revision)) // unknown initial create has no call ID
        assertNull(controller.begin(lease, PrivateCallAction.LOOKUP_CREATE, oldRender))
        val lookup = requireNotNull(controller.begin(lease, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        assertEquals(create.request, lookup.request)
        assertEquals(1, generated)
        val receipt = receipt()
        controller.finish(lookup, receipt) { error("lookup never shares") }
        assertTrue(!(controller.phase as PrivateCallPhase.Waiting).confirmed)
        val share = requireNotNull(controller.begin(lease, PrivateCallAction.SHARE, controller.revision))
        var shared = 0
        controller.finish(share, PrivateCallReply.Waiting(receipt.callId, receipt.expiresAtMs)) { capability ->
            assertEquals(receipt.capability, capability)
            shared++
        }
        assertEquals(1, shared)
        assertTrue((controller.phase as PrivateCallPhase.Waiting).confirmed)
        val staleShare = requireNotNull(controller.begin(lease, PrivateCallAction.SHARE, controller.revision))
        controller.finish(staleShare, PrivateCallReply.Waiting("other", receipt.expiresAtMs)) { error("wrong call shared") }
        assertTrue(controller.phase is PrivateCallPhase.CreateUnknown)
        assertNull(controller.begin(lease, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        val wrongCheck = requireNotNull(controller.begin(lease, PrivateCallAction.CHECK, controller.revision))
        controller.finish(wrongCheck, PrivateCallReply.Waiting(receipt.callId, receipt.expiresAtMs + 1)) { error("wrong expiry") }
        assertNull(controller.begin(lease, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        val goodCheck = requireNotNull(controller.begin(lease, PrivateCallAction.CHECK, controller.revision))
        controller.finish(goodCheck, PrivateCallReply.Waiting(receipt.callId, receipt.expiresAtMs)) { error("status share") }
        val interrupted = requireNotNull(controller.begin(lease, PrivateCallAction.CHECK, controller.revision))
        controller.abandon(interrupted)
        assertNull(controller.begin(lease, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        val rechecked = requireNotNull(controller.begin(lease, PrivateCallAction.CHECK, controller.revision))
        controller.finish(rechecked, PrivateCallReply.Waiting(receipt.callId, receipt.expiresAtMs)) { error("status share") }
        val contradictoryLookup = requireNotNull(controller.begin(lease, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        controller.finish(contradictoryLookup, receipt.copy(callId = "other")) { error("contradictory receipt") }
        assertTrue(controller.phase is PrivateCallPhase.CreateUnknown)
        assertNull(controller.begin(lease, PrivateCallAction.SHARE, controller.revision))
    }

    @Test fun departureScrubsCurrentCapabilityAndSuppressesDelayedAction() = runBlocking {
        val lease = lease()
        val controller = PrivateCallController { "request-1" }
        val create = requireNotNull(controller.begin(lease, PrivateCallAction.CREATE, controller.revision))
        controller.finish(create, receipt()) { error("automatic share") }
        val pending = requireNotNull(controller.begin(lease, PrivateCallAction.SHARE, controller.revision))
        controller.retire()
        assertTrue(controller.phase is PrivateCallPhase.CreateUnknown)
        assertTrue(pending.prior is PrivateCallPhase.CreateUnknown)
        controller.finish(pending, PrivateCallReply.Waiting(receipt().callId, receipt().expiresAtMs)) { error("departed share") }
        val next = PrivateCallLease(lease.owner, lease.frame, Any(), lease.lexiconVersion, lease.service)
        assertNull(controller.begin(next, PrivateCallAction.CREATE, controller.revision))
        assertNull(controller.begin(next, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        val status = requireNotNull(controller.begin(next, PrivateCallAction.CHECK, controller.revision))
        assertEquals(PrivateCallRequest.Status(receipt().callId), status.request)
        controller.finish(status, PrivateCallReply.Waiting(receipt().callId, receipt().expiresAtMs)) { error("status share") }
        val lookup = requireNotNull(controller.begin(next, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        assertEquals(create.request, lookup.request)
        val replacement = PrivateCallLease(lease.owner.copy(createdAtMs = lease.owner.createdAtMs + 1),
            lease.frame, Any(), lease.lexiconVersion, lease.service)
        controller.synchronize(replacement)
        controller.finish(lookup, receipt()) { error("replacement owner share") }
        assertEquals(PrivateCallPhase.Unavailable, controller.phase)
        assertNull(controller.begin(replacement, PrivateCallAction.CREATE, controller.revision))
    }

    @Test fun unknownCancelUsesSameReceiptAndReservationNeverSharesOrReopens() = runBlocking {
        val lease = lease()
        var ids = 0
        val controller = PrivateCallController { "r-${++ids}" }
        val a = requireNotNull(controller.begin(lease, PrivateCallAction.CREATE, controller.revision))
        controller.finish(a, receipt()) { error("automatic share") }
        val cancel = requireNotNull(controller.begin(lease, PrivateCallAction.CANCEL, controller.revision))
        controller.finish(cancel, null) { error("cancel share") }
        assertNull(controller.begin(lease, PrivateCallAction.CREATE, controller.revision))
        assertNull(controller.begin(lease, PrivateCallAction.CANCEL, controller.revision))
        val lookup = requireNotNull(controller.begin(lease, PrivateCallAction.LOOKUP_CANCEL, controller.revision))
        assertEquals(cancel.request, lookup.request)
        assertEquals(2, ids)
        controller.finish(lookup, PrivateCallReply.Cancelled) { error("cancel share") }
        val fresh = requireNotNull(controller.begin(lease, PrivateCallAction.CREATE, controller.revision))
        assertEquals(3, ids)
        controller.finish(fresh, receipt()) { error("automatic share") }
        val check = requireNotNull(controller.begin(lease, PrivateCallAction.CHECK, controller.revision))
        controller.finish(check, PrivateCallReply.Reserved("m-1", 1L, 999L)) { error("reserved share") }
        assertTrue(controller.phase is PrivateCallPhase.Reserved)
        assertNull(controller.begin(lease, PrivateCallAction.SHARE, controller.revision))
        assertNull(controller.begin(lease, PrivateCallAction.CREATE, controller.revision))
        val badReopen = requireNotNull(controller.begin(lease, PrivateCallAction.CHECK, controller.revision))
        controller.finish(badReopen, PrivateCallReply.Waiting(receipt().callId, receipt().expiresAtMs)) { error("reopened") }
        assertEquals(PrivateCallPhase.Unavailable, controller.phase)
    }
    @Test fun sharePauseThenReturnAfterAcceptanceChecksKnownCallAndNeverRemints() = runBlocking {
        val lease = lease()
        var ids = 0
        val controller = PrivateCallController { "r-${++ids}" }
        val create = requireNotNull(controller.begin(lease, PrivateCallAction.CREATE, controller.revision))
        val receipt = receipt()
        controller.finish(create, receipt) { error("auto share") }
        val share = requireNotNull(controller.begin(lease, PrivateCallAction.SHARE, controller.revision))
        var shares = 0
        controller.finish(share, PrivateCallReply.Waiting(receipt.callId, receipt.expiresAtMs)) { shares++ }
        assertEquals(1, shares)
        controller.retire() // chooser/foreground departure
        val next = PrivateCallLease(lease.owner, lease.frame, Any(), lease.lexiconVersion, lease.service)
        assertNull(controller.begin(next, PrivateCallAction.CREATE, controller.revision))
        assertNull(controller.begin(next, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        val status = requireNotNull(controller.begin(next, PrivateCallAction.CHECK, controller.revision))
        assertEquals(PrivateCallRequest.Status(receipt.callId), status.request)
        val reserved = records.first { it.operation == PrivateCallOperation.CREATOR_STATUS &&
            it.expected is PrivateCallReply.Reserved }.expected as PrivateCallReply.Reserved
        controller.finish(status, reserved) { error("reservation share") }
        assertEquals(PrivateCallPhase.Reserved(receipt.callId, reserved), controller.phase)
        assertNull(controller.begin(next, PrivateCallAction.SHARE, controller.revision))
        assertNull(controller.begin(next, PrivateCallAction.CREATE, controller.revision))
        val replay = requireNotNull(controller.begin(next, PrivateCallAction.CHECK, controller.revision))
        controller.finish(replay, reserved) { error("replay share") }
        assertEquals(1, ids)
        assertEquals(PrivateCallPhase.Reserved(receipt.callId, reserved), controller.phase)
        val closed = requireNotNull(controller.begin(next, PrivateCallAction.CHECK, controller.revision))
        controller.finish(closed, PrivateCallReply.Closed) { error("closed share") }
        assertEquals(PrivateCallPhase.Closed, controller.phase)
    }

    @Test fun abandonedTokenLookupConsumesWaitingProofAndIgnoresLateReply() = runBlocking {
        val lease = lease()
        var ids = 0
        val controller = PrivateCallController { "r-${++ids}" }
        val create = requireNotNull(controller.begin(lease, PrivateCallAction.CREATE, controller.revision))
        controller.finish(create, receipt()) { error("automatic share") }
        controller.retire()
        val next = PrivateCallLease(lease.owner, lease.frame, Any(), lease.lexiconVersion, lease.service)
        fun begin(action: PrivateCallAction) = controller.begin(next, action, controller.revision)
        fun confirm() {
            val status = requireNotNull(begin(PrivateCallAction.CHECK))
            controller.finish(status, PrivateCallReply.Waiting(receipt().callId, receipt().expiresAtMs)) {
                error("unexpected share")
            }
        }
        confirm()
        val lost = requireNotNull(begin(PrivateCallAction.LOOKUP_CREATE))
        controller.abandon(lost)
        controller.finish(lost, receipt()) { error("late share") }
        assertNull(begin(PrivateCallAction.LOOKUP_CREATE))
        assertNull(begin(PrivateCallAction.CREATE))
        assertNull(begin(PrivateCallAction.SHARE))
        confirm()
        val retry = requireNotNull(begin(PrivateCallAction.LOOKUP_CREATE))
        assertEquals(create.request, retry.request)
        assertEquals(1, ids)
        controller.finish(retry, receipt()) { error("unexpected share") }
        assertTrue(controller.phase is PrivateCallPhase.Waiting)
    }

    @Test fun explicitAcceptanceLostAckUsesExactLookupOnlyAndRejectsLateDispatch() = runBlocking {
        val invitation = Invitation("synthetic-en-v1")
        val token = receipt().capability
        val sent = mutableListOf<Pair<PrivateCallOperation, String>>()
        val service = object : PrivateCallService {
            override suspend fun exchange(operation: PrivateCallOperation, request: ByteArray,
                                          currentLocalAdmission: suspend () -> Boolean): ByteArray {
                assertTrue(currentLocalAdmission())
                assertTrue(!currentLocalAdmission())
                sent.add(operation to request.decodeToString())
                if (sent.size == 1) error("lost acknowledgement")
                return """{"status":"reserved","matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"readyDeadlineMs":25000}""".toByteArray()
            }
        }
        val first = invitation.revision
        invitation.submit(first, service, { token }) { it() }
        assertEquals(PrivateCallReply.Unknown, invitation.result)
        invitation.submit(first, service, { error("stale") }) { it() }
        invitation.submit(invitation.revision, service, { error("reminted") }) { it() }
        assertEquals(PrivateCallReply.Reserved("qf6pLf443hErFZbgLSlelw", 1, 25000), invitation.result)
        invitation.submit(invitation.revision, service, { error("duplicate") }) { it() }
        assertEquals(listOf(PrivateCallOperation.ACCEPT, PrivateCallOperation.LOOKUP_ACCEPT), sent.map { it.first })
        assertEquals(sent.first().second, sent.last().second)
        assertTrue(sent.first().second.contains(token.wireValue()))
        val taken = """{"status":"taken"}""".toByteArray()
        assertEquals(PrivateCallReply.Taken, PrivateCallWire.decode(PrivateCallOperation.ACCEPT, taken))
        assertNull(PrivateCallWire.decode(PrivateCallOperation.LOOKUP_ACCEPT, taken))
        assertNull(PrivateCallWire.decode(PrivateCallOperation.ACCEPT, """{"status":"taken","uid":"x"}""".toByteArray()))
    }

    @Test fun actualParticipantAndAcceptanceBytesMatchAndRejectRebinding() {
        val version = "synthetic-en-v1"
        fun verify(op: PrivateCallOperation, slot: String, id: String, requestId: String?,
                   request: String, response: String, expected: ParticipantReply) {
            val reservation = PrivateCallReply.Reserved(id, 1, 25000)
            assertEquals(request, PrivateCallWire.participantBody(reservation, requestId)?.decodeToString())
            fun read(text: String, r: PrivateCallReply.Reserved = reservation, side: String = slot) =
                PrivateCallWire.participantReply(op, text.toByteArray(), r, side, version)
            assertEquals(expected, read(response))
            assertNull(read(response.dropLast(1) + ""","uid":"x"}"""))
            if ("generation" in response) assertNull(read(response, reservation.copy(generation = 2)))
            if ("participantSlot" in response) assertNull(read(response, side = if (slot == "creator") "acceptor" else "creator"))
            if ("selfReady" in response) assertNull(read(response.replace("true", "1").replace("false", "0")))
            if ("startedAtMs" in response) assertNull(read(response.replace("42000", "42001")))
        }
        verify(PrivateCallOperation.STATUS, "creator", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"reserved","matchId":"ZT37556FpnL95yIXCEGaPA","generation":1,"participantSlot":"creator","selfReady":false,"otherReady":true,"observedAtMs":10000,"readyDeadlineMs":25000}""",
            ParticipantReply.Status(false, true, 10000))
        verify(PrivateCallOperation.STATUS, "acceptor", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"reserved","matchId":"ZT37556FpnL95yIXCEGaPA","generation":1,"participantSlot":"acceptor","selfReady":true,"otherReady":false,"observedAtMs":10000,"readyDeadlineMs":25000}""",
            ParticipantReply.Status(true, false, 10000))
        verify(PrivateCallOperation.STATUS, "creator", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"unknown"}""",
            ParticipantReply.Unknown)
        verify(PrivateCallOperation.START, "creator", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"unavailable"}""",
            ParticipantReply.Unavailable)
        verify(PrivateCallOperation.CHECK_START, "acceptor", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"unknown"}""",
            ParticipantReply.Unknown)
        verify(PrivateCallOperation.STATUS, "creator", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"countdown","matchId":"ZT37556FpnL95yIXCEGaPA","generation":1,"participantSlot":"creator","selfReady":true,"otherReady":true,"observedAtMs":10000,"readyDeadlineMs":25000,"countdownDeadlineMs":12000,"reservationExpiresAtMs":14000}""",
            ParticipantReply.Status(true, true, 10000, 12000, 14000))
        verify(PrivateCallOperation.STATUS, "acceptor", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"countdown","matchId":"ZT37556FpnL95yIXCEGaPA","generation":1,"participantSlot":"acceptor","selfReady":true,"otherReady":true,"observedAtMs":10000,"readyDeadlineMs":25000,"countdownDeadlineMs":12000,"reservationExpiresAtMs":14000}""",
            ParticipantReply.Status(true, true, 10000, 12000, 14000))
        verify(PrivateCallOperation.START, "acceptor", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"unavailable"}""",
            ParticipantReply.Unavailable)
        verify(PrivateCallOperation.START, "creator", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"started","matchId":"ZT37556FpnL95yIXCEGaPA","generation":1,"participantSlot":"creator","firstSlot":"creator","firstLetter":"A","startedAtMs":12000,"deadlineMs":42000,"lexiconVersion":"synthetic-en-v1","language":"en","format":"classic","timing":"fixed-live","turnDurationMs":30000}""",
            ParticipantReply.Started("creator", 'A', 12000, 42000))
        verify(PrivateCallOperation.START, "acceptor", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"started","matchId":"ZT37556FpnL95yIXCEGaPA","generation":1,"participantSlot":"acceptor","firstSlot":"creator","firstLetter":"A","startedAtMs":12000,"deadlineMs":42000,"lexiconVersion":"synthetic-en-v1","language":"en","format":"classic","timing":"fixed-live","turnDurationMs":30000}""",
            ParticipantReply.Started("creator", 'A', 12000, 42000))
        verify(PrivateCallOperation.CHECK_START, "creator", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"started","matchId":"ZT37556FpnL95yIXCEGaPA","generation":1,"participantSlot":"creator","firstSlot":"creator","firstLetter":"A","startedAtMs":12000,"deadlineMs":42000,"lexiconVersion":"synthetic-en-v1","language":"en","format":"classic","timing":"fixed-live","turnDurationMs":30000}""",
            ParticipantReply.Started("creator", 'A', 12000, 42000))
        verify(PrivateCallOperation.CHECK_START, "acceptor", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"started","matchId":"ZT37556FpnL95yIXCEGaPA","generation":1,"participantSlot":"acceptor","firstSlot":"creator","firstLetter":"A","startedAtMs":12000,"deadlineMs":42000,"lexiconVersion":"synthetic-en-v1","language":"en","format":"classic","timing":"fixed-live","turnDurationMs":30000}""",
            ParticipantReply.Started("creator", 'A', 12000, 42000))
        verify(PrivateCallOperation.START, "creator", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"unavailable"}""",
            ParticipantReply.Unavailable)
        verify(PrivateCallOperation.CHECK_START, "creator", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"unknown"}""",
            ParticipantReply.Unknown)
        verify(PrivateCallOperation.STATUS, "creator", "ZT37556FpnL95yIXCEGaPA", null,
            """{"matchId":"ZT37556FpnL95yIXCEGaPA","generation":1}""", """{"status":"unknown"}""",
            ParticipantReply.Unknown)
        verify(PrivateCallOperation.STATUS, "creator", "MvxxQkNo_3Z1nxMUBGjZkQ", null,
            """{"matchId":"MvxxQkNo_3Z1nxMUBGjZkQ","generation":1}""", """{"status":"closed"}""",
            ParticipantReply.Closed)
        verify(PrivateCallOperation.STATUS, "acceptor", "MvxxQkNo_3Z1nxMUBGjZkQ", null,
            """{"matchId":"MvxxQkNo_3Z1nxMUBGjZkQ","generation":1}""", """{"status":"closed"}""",
            ParticipantReply.Closed)
        verify(PrivateCallOperation.STATUS, "creator", "MvxxQkNo_3Z1nxMUBGjZkQ", null,
            """{"matchId":"MvxxQkNo_3Z1nxMUBGjZkQ","generation":1}""", """{"status":"unknown"}""",
            ParticipantReply.Unknown)
        verify(PrivateCallOperation.JOIN, "creator", "qf6pLf443hErFZbgLSlelw", "ready-1",
            """{"matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"requestId":"ready-1"}""", """{"status":"ready","matchId":"qf6pLf443hErFZbgLSlelw","generation":1}""",
            ParticipantReply.Ready)
        verify(PrivateCallOperation.CHECK_JOIN, "creator", "qf6pLf443hErFZbgLSlelw", "ready-1",
            """{"matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"requestId":"ready-1"}""", """{"status":"ready","matchId":"qf6pLf443hErFZbgLSlelw","generation":1}""",
            ParticipantReply.Ready)
        verify(PrivateCallOperation.DECLINE, "creator", "qf6pLf443hErFZbgLSlelw", "decline-1",
            """{"matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"requestId":"decline-1"}""", """{"status":"declined"}""",
            ParticipantReply.Closed)
        verify(PrivateCallOperation.CHECK_DECLINE, "creator", "qf6pLf443hErFZbgLSlelw", "decline-1",
            """{"matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"requestId":"decline-1"}""", """{"status":"declined"}""",
            ParticipantReply.Closed)
        fun accept(op: PrivateCallOperation, token: String, id: String, body: String, reply: String, expected: PrivateCallReply) {
            assertEquals(body, PrivateCallWire.acceptance(requireNotNull(PrivateChallengeCapability.parse(token)), id, version)?.decodeToString())
            assertEquals(expected, PrivateCallWire.decode(op, reply.toByteArray()))
        }
        accept(PrivateCallOperation.ACCEPT, "EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA", "accept-1",
            """{"token":"EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA","requestId":"accept-1","lexiconVersion":"synthetic-en-v1"}""", """{"status":"reserved","matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"readyDeadlineMs":25000}""", PrivateCallReply.Reserved("qf6pLf443hErFZbgLSlelw", 1, 25000))
        accept(PrivateCallOperation.ACCEPT, "EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA", "accept-1",
            """{"token":"EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA","requestId":"accept-1","lexiconVersion":"synthetic-en-v1"}""", """{"status":"reserved","matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"readyDeadlineMs":25000}""", PrivateCallReply.Reserved("qf6pLf443hErFZbgLSlelw", 1, 25000))
        accept(PrivateCallOperation.LOOKUP_ACCEPT, "EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA", "accept-1",
            """{"token":"EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA","requestId":"accept-1","lexiconVersion":"synthetic-en-v1"}""", """{"status":"reserved","matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"readyDeadlineMs":25000}""", PrivateCallReply.Reserved("qf6pLf443hErFZbgLSlelw", 1, 25000))
        accept(PrivateCallOperation.ACCEPT, "EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA", "accept-other",
            """{"token":"EpZNqnYcTSgbfx8gV12YL5U_ypl_nULo4uKIuOmmucA","requestId":"accept-other","lexiconVersion":"synthetic-en-v1"}""", """{"status":"taken"}""", PrivateCallReply.Taken)
    }

    @Test fun participantLostJoinAckOnlyAllowsSameLookupAndRetirementStopsFurtherDispatch() = runBlocking {
        val state = ParticipantSession()
        val calls = mutableListOf<Pair<PrivateCallOperation, String>>()
        val r = PrivateCallReply.Reserved("m", 1, 25000)
        val service = object : PrivateCallService {
            override suspend fun exchange(operation: PrivateCallOperation, request: ByteArray,
                                          currentLocalAdmission: suspend () -> Boolean): ByteArray {
                assertTrue(currentLocalAdmission())
                assertTrue(!currentLocalAdmission())
                calls.add(operation to request.decodeToString())
                return when (operation) {
                    PrivateCallOperation.STATUS -> """{"status":"reserved","matchId":"m","generation":1,"participantSlot":"creator","selfReady":false,"otherReady":true,"observedAtMs":10000,"readyDeadlineMs":25000}""".toByteArray()
                    PrivateCallOperation.CHECK_JOIN -> """{"status":"ready","matchId":"m","generation":1}""".toByteArray()
                    else -> error("lost")
                }
            }
        }
        suspend fun tap(op: PrivateCallOperation, revision: Any = state.revision) =
            state.send(revision, op, r, "creator", "v1", service) { it() }
        val old = state.revision
        tap(PrivateCallOperation.JOIN)
        tap(PrivateCallOperation.STATUS)
        tap(PrivateCallOperation.JOIN, old)
        tap(PrivateCallOperation.JOIN)
        tap(PrivateCallOperation.DECLINE)
        assertEquals(listOf(PrivateCallOperation.CHECK_JOIN), state.actions())
        tap(PrivateCallOperation.CHECK_JOIN)
        assertEquals(ParticipantReply.Ready, state.reply)
        assertEquals(listOf(PrivateCallOperation.STATUS), state.actions())
        assertEquals(calls[1].second, calls[2].second)
        state.retire()
        tap(PrivateCallOperation.STATUS)
        assertEquals(3, calls.size)
    }

    @Test fun profileAtoBtoASwitchAndServiceSwapPermanentlyLatchUnavailableAndBlockStaleCallbacks() = runBlocking {
        val leaseA1 = lease()
        val controller = PrivateCallController { "req-aba-1" }
        val create = requireNotNull(controller.begin(leaseA1, PrivateCallAction.CREATE, controller.revision))
        val created = receipt()
        controller.finish(create, created) { error("auto share") }
        val inFlight = requireNotNull(controller.begin(leaseA1, PrivateCallAction.CHECK, controller.revision))

        // Switch profile A -> B (different owner incarnation).
        val leaseB = PrivateCallLease(
            owner = leaseA1.owner.copy(createdAtMs = leaseA1.owner.createdAtMs + 100L),
            frame = leaseA1.frame,
            hubVisit = Any(),
            lexiconVersion = leaseA1.lexiconVersion,
            service = leaseA1.service,
        )
        controller.synchronize(leaseB)
        assertEquals(PrivateCallPhase.Unavailable, controller.phase)

        // Return to profile A (A -> B -> A): must NEVER revive retired owner/visit or mutate on stale reply.
        val leaseA2 = PrivateCallLease(leaseA1.owner, leaseA1.frame, Any(), leaseA1.lexiconVersion, leaseA1.service)
        controller.synchronize(leaseA2)
        controller.finish(inFlight, PrivateCallReply.Waiting(created.callId, created.expiresAtMs)) { error("stale share") }
        assertEquals(PrivateCallPhase.Unavailable, controller.phase)
        assertTrue(!controller.fits(leaseA2))
        assertNull(controller.begin(leaseA2, PrivateCallAction.CREATE, controller.revision))
        assertNull(controller.begin(leaseA2, PrivateCallAction.CHECK, controller.revision))
        assertNull(controller.begin(leaseA2, PrivateCallAction.LOOKUP_CREATE, controller.revision))

        // Service instance swap S1 -> S2 -> S1 also latches permanently.
        val serviceController = PrivateCallController { "req-svc-1" }
        val c2 = requireNotNull(serviceController.begin(leaseA1, PrivateCallAction.CREATE, serviceController.revision))
        serviceController.finish(c2, created) { error("auto share") }
        val otherService = object : PrivateCallService {
            override suspend fun exchange(operation: PrivateCallOperation, request: ByteArray,
                                          currentLocalAdmission: suspend () -> Boolean): ByteArray = error("unused")
        }
        val leaseS2 = PrivateCallLease(leaseA1.owner, leaseA1.frame, Any(), leaseA1.lexiconVersion, otherService)
        serviceController.synchronize(leaseS2)
        serviceController.synchronize(leaseA2)
        assertEquals(PrivateCallPhase.Unavailable, serviceController.phase)
        assertNull(serviceController.begin(leaseA2, PrivateCallAction.CREATE, serviceController.revision))
    }

    @Test fun participantLostDeclineAndStartAckLockExactLookupWithOriginalRequestIdAndBlockBlindRetry() = runBlocking {
        var reqCounter = 0
        val declineSession = ParticipantSession { "decline-req-${++reqCounter}" }
        val declineCalls = mutableListOf<Pair<PrivateCallOperation, String>>()
        val r = PrivateCallReply.Reserved("m-dl", 1, 25000)
        val declineService = object : PrivateCallService {
            override suspend fun exchange(operation: PrivateCallOperation, request: ByteArray,
                                          currentLocalAdmission: suspend () -> Boolean): ByteArray {
                assertTrue(currentLocalAdmission())
                declineCalls.add(operation to request.decodeToString())
                return when (operation) {
                    PrivateCallOperation.STATUS -> """{"status":"reserved","matchId":"m-dl","generation":1,"participantSlot":"creator","selfReady":false,"otherReady":true,"observedAtMs":10000,"readyDeadlineMs":25000}""".toByteArray()
                    PrivateCallOperation.DECLINE -> error("lost decline ack")
                    PrivateCallOperation.CHECK_DECLINE -> """{"status":"declined"}""".toByteArray()
                    else -> error("unexpected $operation")
                }
            }
        }
        suspend fun tapDecline(op: PrivateCallOperation, rev: Any = declineSession.revision) =
            declineSession.send(rev, op, r, "creator", "synthetic-en-v1", declineService) { it() }
        tapDecline(PrivateCallOperation.STATUS)
        tapDecline(PrivateCallOperation.DECLINE)
        assertEquals(listOf(PrivateCallOperation.CHECK_DECLINE), declineSession.actions())
        assertEquals(1, reqCounter)
        // Blind retry of DECLINE or JOIN must be ignored.
        tapDecline(PrivateCallOperation.DECLINE)
        tapDecline(PrivateCallOperation.JOIN)
        assertEquals(2, declineCalls.size)
        tapDecline(PrivateCallOperation.CHECK_DECLINE)
        assertEquals(ParticipantReply.Closed, declineSession.reply)
        assertEquals(declineCalls[1].second, declineCalls[2].second)
        assertTrue(declineCalls[1].second.contains("decline-req-1"))

        // Lost START ACK locks strictly to CHECK_START.
        val startSession = ParticipantSession()
        val startCalls = mutableListOf<PrivateCallOperation>()
        val startService = object : PrivateCallService {
            override suspend fun exchange(operation: PrivateCallOperation, request: ByteArray,
                                          currentLocalAdmission: suspend () -> Boolean): ByteArray {
                assertTrue(currentLocalAdmission())
                startCalls.add(operation)
                return when (operation) {
                    PrivateCallOperation.STATUS -> """{"status":"countdown","matchId":"m-dl","generation":1,"participantSlot":"creator","selfReady":true,"otherReady":true,"observedAtMs":10000,"readyDeadlineMs":25000,"countdownDeadlineMs":12000,"reservationExpiresAtMs":14000}""".toByteArray()
                    PrivateCallOperation.START -> error("lost start ack")
                    PrivateCallOperation.CHECK_START -> """{"status":"started","matchId":"m-dl","generation":1,"participantSlot":"creator","firstSlot":"creator","firstLetter":"A","startedAtMs":12000,"deadlineMs":42000,"lexiconVersion":"synthetic-en-v1","language":"en","format":"classic","timing":"fixed-live","turnDurationMs":30000}""".toByteArray()
                    else -> error("unexpected $operation")
                }
            }
        }
        suspend fun tapStart(op: PrivateCallOperation) =
            startSession.send(startSession.revision, op, r, "creator", "synthetic-en-v1", startService) { it() }
        tapStart(PrivateCallOperation.STATUS)
        tapStart(PrivateCallOperation.START)
        assertEquals(listOf(PrivateCallOperation.CHECK_START), startSession.actions())
        tapStart(PrivateCallOperation.START) // blind retry blocked
        assertEquals(listOf(PrivateCallOperation.STATUS, PrivateCallOperation.START), startCalls)
        tapStart(PrivateCallOperation.CHECK_START)
        assertTrue(startSession.reply is ParticipantReply.Started)
        assertTrue(startSession.actions().isEmpty())
    }

    @Test fun senderReturnAfterShareRequiresFreshCreatorStatusBeforeTokenRecovery() = runBlocking {
        val lease = lease()
        var ids = 0
        val controller = PrivateCallController { "share-req-${++ids}" }
        val create = requireNotNull(controller.begin(lease, PrivateCallAction.CREATE, controller.revision))
        val created = receipt()
        controller.finish(create, created) { error("auto share") }
        val share = requireNotNull(controller.begin(lease, PrivateCallAction.SHARE, controller.revision))
        var shares = 0
        controller.finish(share, PrivateCallReply.Waiting(created.callId, created.expiresAtMs)) { shares++ }
        assertEquals(1, shares)

        // OS share chooser pause/return resets waitingConfirmed.
        controller.retire()
        val returned = PrivateCallLease(lease.owner, lease.frame, Any(), lease.lexiconVersion, lease.service)
        assertTrue(controller.phase is PrivateCallPhase.CreateUnknown)
        assertTrue(!(controller.phase as PrivateCallPhase.CreateUnknown).waitingConfirmed)
        assertNull(controller.begin(returned, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        assertNull(controller.begin(returned, PrivateCallAction.SHARE, controller.revision))

        // Fresh creatorStatus confirms waiting call before lookup recovery is allowed.
        val check = requireNotNull(controller.begin(returned, PrivateCallAction.CHECK, controller.revision))
        controller.finish(check, PrivateCallReply.Waiting(created.callId, created.expiresAtMs)) { error("status share") }
        assertTrue((controller.phase as PrivateCallPhase.CreateUnknown).waitingConfirmed)
        val recover = requireNotNull(controller.begin(returned, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        assertEquals(create.request, recover.request)
        assertEquals(1, ids)
    }

    @Test fun invitationRetireStopsInFlightAcceptAndBlocksRevival() = runBlocking {
        val invitation = Invitation("synthetic-en-v1")
        val token = receipt().capability
        var called = 0
        val fakeService = object : PrivateCallService {
            override suspend fun exchange(operation: PrivateCallOperation, request: ByteArray,
                                          currentLocalAdmission: suspend () -> Boolean): ByteArray {
                called++
                invitation.retire()
                assertTrue(!currentLocalAdmission())
                return """{"status":"reserved","matchId":"qf6pLf443hErFZbgLSlelw","generation":1,"readyDeadlineMs":25000}""".toByteArray()
            }
        }
        invitation.submit(invitation.revision, fakeService, { token }) { it() }
        assertEquals(1, called)
        assertEquals(PrivateCallReply.Unavailable, invitation.result)
        invitation.submit(invitation.revision, fakeService, { token }) { it() }
        assertEquals(1, called)
    }

    @Test fun creatorSurfaceEpochChangeRetiresOldLeaseAndPreservesUnknownRequest() = runBlocking {
        val first = lease()
        val controller = PrivateCallController { "request-1" }
        val pending = requireNotNull(controller.begin(first, PrivateCallAction.CREATE, controller.revision))
        val replacement = PrivateCallLease(first.owner, first.frame, first.hubVisit, first.lexiconVersion, first.service, Any())
        controller.synchronize(replacement)
        assertFalse(controller.ownsVisit(first))
        assertTrue(controller.ownsVisit(replacement))
        assertFalse(controller.isCurrent(pending))
        controller.finish(pending, receipt()) { error("stale creator shared") }
        assertTrue(controller.phase is PrivateCallPhase.CreateUnknown)
        assertNull(controller.begin(replacement, PrivateCallAction.CREATE, controller.revision))
        val recovery = requireNotNull(controller.begin(replacement, PrivateCallAction.LOOKUP_CREATE, controller.revision))
        assertEquals(pending.request, recovery.request)
    }

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }
}
