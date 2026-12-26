package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicStudyRecoveryTest {
    @Test fun uncertainSaveNeverCountsOrReturnsToWritingAfterExplicitContinuation() {
        val active = ClassicStudyRecovery().confirmed().confirmed()
        assertEquals(2, active.confirmedCount)
        assertTrue(active.mayWrite)
        val waiting = active.saveUnconfirmed()
        assertTrue(waiting.awaitingChoice)
        assertFalse(waiting.mayWrite)
        assertEquals(2, waiting.confirmedCount)
        assertEquals(0, waiting.localCount)
        assertSame(waiting, waiting.confirmed())
        assertSame(waiting, waiting.localReview())
        val local = waiting.continueLocally()
        assertTrue(local.localOnly)
        assertFalse(local.mayWrite)
        // Skipped unconfirmed card does not contribute either counter.
        assertEquals(2, local.confirmedCount)
        assertEquals(0, local.localCount)
        val answered = local.localReview().localReview()
        assertEquals(2, answered.confirmedCount)
        assertEquals(2, answered.localCount)
        assertSame(answered, answered.confirmed())
        assertSame(answered, answered.saveUnconfirmed())
        assertSame(answered, answered.proofUnavailable())
        assertSame(answered, answered.continueLocally())
    }

    @Test fun proofFailureSkipsWithoutAnyDurableGradeAndCanOnlyContinueExplicitly() {
        val active = ClassicStudyRecovery()
        assertSame(active, active.continueLocally())
        val waiting = active.proofUnavailable()
        assertTrue(waiting.awaitingChoice)
        assertEquals(ClassicStudyRecovery.Phase.PROOF_UNAVAILABLE, waiting.phase)
        assertEquals(0, waiting.confirmedCount)
        assertEquals(0, waiting.localCount)
        assertFalse(waiting.mayWrite)
        val continued = waiting.continueLocally()
        assertTrue(continued.localOnly)
        assertEquals(0, continued.localCount)
        assertEquals(1, continued.localReview().localCount)
        assertEquals(0, continued.localReview().confirmedCount)
    }

    @Test fun staleStateRoundIndexOwnerVisitAndPendingWriteCannotAdoptSuccessor() {
        val waiting = ClassicStudyRecovery().saveUnconfirmed()
        fun admit(expected: ClassicStudyRecovery = waiting, actual: ClassicStudyRecovery = waiting,
                  round: Boolean = true, index: Boolean = true, visit: Boolean = true,
                  mount: Boolean = true, pending: Boolean = false, failed: Boolean = false) =
            classicStudyActionAdmitted(expected, actual, round, index, visit, mount, pending, failed)
        assertTrue(admit())
        assertFalse(admit(actual = waiting.copy()))
        assertFalse(admit(actual = waiting.continueLocally()))
        assertFalse(admit(round = false))
        assertFalse(admit(index = false))
        assertFalse(admit(visit = false))
        assertFalse(admit(mount = false))
        assertFalse(admit(pending = true))
        assertFalse(admit(failed = true))
        val local = waiting.continueLocally()
        assertTrue(admit(expected = local, actual = local))
        assertFalse(admit(expected = local, actual = local.localReview()))
    }

    @Test fun freshVisitCannotAdoptReplacementRouteDependencies() {
        val dictionary = Any()
        val repository = Any()
        val settings = Any()
        assertTrue(classicStudyRouteMatches(dictionary, dictionary, repository, repository, settings, settings))
        assertFalse(classicStudyRouteMatches(dictionary, Any(), repository, repository, settings, settings))
        assertFalse(classicStudyRouteMatches(dictionary, dictionary, repository, Any(), settings, settings))
        assertFalse(classicStudyRouteMatches(dictionary, dictionary, repository, repository, settings, Any()))
    }

    @Test fun freshVisitStillRequiresOriginalOwnerFrameAndWitnessAfterClick() {
        val frame = Any()
        val witness = Any()
        assertTrue(classicStudyMountMatches("original", "original", frame, frame, witness, witness))
        assertFalse(classicStudyMountMatches("original", "replacement", frame, frame, witness, witness))
        assertFalse(classicStudyMountMatches("original", "original", frame, Any(), witness, witness))
        assertFalse(classicStudyMountMatches("original", "original", frame, frame, witness, Any()))
    }

    @Test fun onlyOrdinaryExactLifecycleRetirementAllowsFreshVisit() {
        assertTrue(classicStudyCanReopen(true, true, false, true, true))
        assertFalse(classicStudyCanReopen(false, true, false, true, true))
        assertFalse(classicStudyCanReopen(true, false, false, true, true))
        assertFalse(classicStudyCanReopen(true, true, true, true, true))
        assertFalse(classicStudyCanReopen(true, true, false, false, true))
        // Save/proof failure, local-only or earlier uncertain/in-flight write
        // remains sticky even after the writer drains or lifecycle resumes.
        assertFalse(classicStudyCanReopen(true, true, false, true, false))
        val old = ClassicStudyVisit()
        val token = requireNotNull(old.current())
        old.revoke()
        val successor = ClassicStudyVisit()
        assertFalse(old.allows(token))
        assertFalse(successor.allows(token))
        assertTrue(successor.allows(requireNotNull(successor.current())))
    }
}
