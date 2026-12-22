package com.shohlabs.langlearn.ui.settings

import com.shohlabs.langlearn.data.settings.AppLanguage
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsExternalGateTest {
    private val settingsIdentity = Any()
    private val frame = Any()

    private fun owner(kind: ProfileKind = ProfileKind.ADULT, registered: Boolean = true) = PracticeOwnership(
        learner = SavedRowsOrigin("fixture", "activation"),
        mode = DictionaryMode.TJ_EN,
        studyModeEpoch = "mode",
        kind = kind,
        createdAtMs = 12L,
        registered = registered,
        settingsIdentity = settingsIdentity,
    )

    @Test
    fun onlyPreviouslyDisplayedFixedDestinationsAreAvailable() {
        val expected = mapOf(
            SettingsExternalTarget.WEBSITE to listOf(
                "https://shohrukh-akhmatov.github.io/tajikdictionary/",
                "https://shohrukh-akhmatov.github.io/tajikdictionary/?lang=ru",
            ),
            SettingsExternalTarget.SUPPORT to listOf(
                "https://shohrukh-akhmatov.github.io/support/",
                "https://shohrukh-akhmatov.github.io/support/?lang=ru",
            ),
            SettingsExternalTarget.PRIVACY_POLICY to listOf(
                "https://shohrukh-akhmatov.github.io/tajikdictionary/en/privacy.html",
                "https://shohrukh-akhmatov.github.io/tajikdictionary/ru/privacy.html",
            ),
            SettingsExternalTarget.TERMS to listOf(
                "https://shohrukh-akhmatov.github.io/tajikdictionary/en/terms.html",
                "https://shohrukh-akhmatov.github.io/tajikdictionary/ru/terms.html",
            ),
        )
        for ((target, urls) in expected) {
            for ((index, address) in urls.withIndex()) {
                assertEquals(address, target.url(index == 1))
                val uri = URI(address)
                assertEquals("https", uri.scheme)
                assertEquals("shohrukh-akhmatov.github.io", uri.host)
                assertTrue(uri.rawQuery == null || uri.rawQuery == "lang=ru")
                assertNull(uri.userInfo)
                assertNull(uri.fragment)
                assertEquals(-1, uri.port)
            }
        }
        assertNull(SettingsExternalTarget.AD_PRIVACY.url(false))
        assertNull(SettingsExternalTarget.AD_PRIVACY.url(true))
    }

    @Test
    fun adultDirectIsOneUseAndUnknownOrUnregisteredIsDenied() {
        val gate = SettingsExternalGate()
        val adult = owner()
        assertNull(gate.begin(null, gate.visit, frame, SettingsExternalTarget.WEBSITE, AppLanguage.ENGLISH, true))
        assertNull(gate.begin(owner(registered = false), gate.visit, frame, SettingsExternalTarget.WEBSITE, AppLanguage.ENGLISH, true))
        assertNull(gate.begin(adult, Any(), frame, SettingsExternalTarget.WEBSITE, AppLanguage.ENGLISH, true))
        assertNull(gate.begin(adult, gate.visit, frame, SettingsExternalTarget.WEBSITE, AppLanguage.ENGLISH, false))
        val request = gate.begin(adult, gate.visit, frame, SettingsExternalTarget.WEBSITE, AppLanguage.RUSSIAN, true)!!
        assertTrue(gate.busy)
        assertNull(gate.begin(adult, gate.visit, frame, SettingsExternalTarget.TERMS, AppLanguage.RUSSIAN, true))
        assertFalse(gate.awaitParent(request, adult, frame, AppLanguage.RUSSIAN, true))
        assertFalse(gate.confirmParent(request))
        assertFalse(gate.consume(request, adult.copy(kind = ProfileKind.CHILD), frame, AppLanguage.RUSSIAN, true))
        assertFalse(gate.consume(request, adult, Any(), AppLanguage.RUSSIAN, true))
        assertFalse(gate.consume(request, adult, frame, AppLanguage.RUSSIAN, false))
        assertTrue(gate.consume(request, adult, frame, AppLanguage.RUSSIAN, true))
        assertFalse(gate.consume(request, adult, frame, AppLanguage.RUSSIAN, true))
        assertFalse(gate.busy)

        val consent = gate.begin(adult, gate.visit, frame, SettingsExternalTarget.AD_PRIVACY, AppLanguage.ENGLISH, true)!!
        assertTrue(gate.consume(consent, adult, frame, AppLanguage.ENGLISH, true))
        assertNull(gate.begin(owner(ProfileKind.CHILD), gate.visit, frame, SettingsExternalTarget.AD_PRIVACY, AppLanguage.ENGLISH, true))
    }

    @Test
    fun childActionRequiresSameRequestParentApprovalAndFreshOwnerAdmission() {
        val gate = SettingsExternalGate()
        val child = owner(ProfileKind.CHILD)
        val request = gate.begin(child, gate.visit, frame, SettingsExternalTarget.PRIVACY_POLICY, AppLanguage.ENGLISH, true)!!
        assertFalse(gate.consume(request, child, frame, AppLanguage.ENGLISH, true))
        assertFalse(gate.confirmParent(request))
        assertFalse(gate.awaitParent(request, child.copy(createdAtMs = 13L), frame, AppLanguage.ENGLISH, true))
        assertTrue(gate.awaitParent(request, child, frame, AppLanguage.ENGLISH, true))
        assertSame(request, gate.parentRequest)
        gate.cancelUnlessWaiting(request)
        assertSame(request, gate.parentRequest)
        assertFalse(gate.consume(request, child, frame, AppLanguage.ENGLISH, true))
        assertTrue(gate.confirmParent(request))
        assertNull(gate.parentRequest)
        assertFalse(gate.confirmParent(request))
        val changed = listOf(
            child.copy(kind = ProfileKind.ADULT),
            child.copy(learner = SavedRowsOrigin("fixture", "after-restore")),
            child.copy(learner = SavedRowsOrigin("another", "activation")),
            child.copy(createdAtMs = 13L),
            child.copy(settingsIdentity = Any()),
            child.copy(registered = false),
            child.copy(studyModeEpoch = "mode-aba"),
        )
        for (other in changed) assertFalse(gate.consume(request, other, frame, AppLanguage.ENGLISH, true))
        assertFalse(gate.consume(request, null, frame, AppLanguage.ENGLISH, true))
        assertFalse(gate.consume(request, child, Any(), AppLanguage.ENGLISH, true))
        assertFalse(gate.consume(request, child, frame, AppLanguage.ENGLISH, false))
        assertTrue(gate.consume(request, child, frame, AppLanguage.ENGLISH, true))
        assertFalse(gate.consume(request, child, frame, AppLanguage.ENGLISH, true))
    }

    @Test
    fun canceledReopenedOrRetiredChallengeCannotAuthorizeANewRequest() {
        val gate = SettingsExternalGate()
        val child = owner(ProfileKind.CHILD)
        val first = gate.begin(child, gate.visit, frame, SettingsExternalTarget.SUPPORT, AppLanguage.ENGLISH, true)!!
        assertTrue(gate.awaitParent(first, child, frame, AppLanguage.ENGLISH, true))
        gate.cancel(first)
        val second = gate.begin(child, gate.visit, frame, SettingsExternalTarget.SUPPORT, AppLanguage.ENGLISH, true)!!
        assertNotSame(first, second)
        assertTrue(gate.awaitParent(second, child, frame, AppLanguage.ENGLISH, true))
        assertFalse(gate.confirmParent(first))
        gate.cancel(first)
        assertSame(second, gate.parentRequest)
        val renderedVisit = gate.visit
        assertTrue(gate.confirmParent(second))
        gate.retire()
        assertNotSame(renderedVisit, gate.visit)
        assertFalse(gate.consume(second, child, frame, AppLanguage.ENGLISH, true))
        assertNull(gate.begin(child, renderedVisit, frame, SettingsExternalTarget.SUPPORT, AppLanguage.ENGLISH, true))
        val third = gate.begin(child, gate.visit, frame, SettingsExternalTarget.SUPPORT, AppLanguage.ENGLISH, true)!!
        gate.retireIfOwnerChanged(child.copy(learner = SavedRowsOrigin("fixture", "changed")))
        assertFalse(gate.awaitParent(third, child, frame, AppLanguage.ENGLISH, true))
        assertFalse(gate.busy)
    }

    @Test
    fun unconfirmedValidationOrDeniedParentReturnReleasesOnlyThatRequest() {
        val gate = SettingsExternalGate()
        val adult = owner()
        val first = gate.begin(adult, gate.visit, frame, SettingsExternalTarget.TERMS, AppLanguage.ENGLISH, true)!!
        gate.cancelUnlessWaiting(first)
        val second = gate.begin(adult, gate.visit, frame, SettingsExternalTarget.TERMS, AppLanguage.ENGLISH, true)!!
        gate.cancelUnlessWaiting(first)
        assertTrue(gate.consume(second, adult, frame, AppLanguage.ENGLISH, true))

        val child = owner(ProfileKind.CHILD)
        val pending = gate.begin(child, gate.visit, frame, SettingsExternalTarget.TERMS, AppLanguage.ENGLISH, true)!!
        assertTrue(gate.awaitParent(pending, child, frame, AppLanguage.ENGLISH, true))
        assertTrue(gate.confirmParent(pending))
        gate.cancelUnlessWaiting(pending)
        assertFalse(gate.consume(pending, child, frame, AppLanguage.ENGLISH, true))
        assertFalse(gate.busy)
    }

    @Test
    fun currentExactLanguageAndSynchronousLocaleTransitionRetireOldParentApproval() {
        val gate = SettingsExternalGate()
        val child = owner(ProfileKind.CHILD)
        val request = gate.begin(child, gate.visit, frame, SettingsExternalTarget.TERMS, AppLanguage.TAJIK, true)!!
        assertFalse(gate.awaitParent(request, child, frame, AppLanguage.RUSSIAN, true))
        assertTrue(gate.awaitParent(request, child, frame, AppLanguage.TAJIK, true))
        assertTrue(gate.confirmParent(request))
        // Both Tajik and Russian map to the same website URI, but not the same tap.
        assertFalse(gate.consume(request, child, frame, AppLanguage.RUSSIAN, true))
        assertFalse(gate.consume(request, child, frame, null, true))
        val originalVisit = gate.visit
        val changing = gate.beginLocaleChange()!!
        assertNotSame(originalVisit, gate.visit)
        assertNull(gate.begin(child, gate.visit, frame, SettingsExternalTarget.TERMS, AppLanguage.RUSSIAN, true))
        assertFalse(gate.consume(request, child, frame, AppLanguage.TAJIK, true))
        assertNull(gate.beginLocaleChange())
        gate.finishLocaleChange(Any())
        assertTrue(gate.changingLocale)
        gate.finishLocaleChange(changing)
        val back = gate.beginLocaleChange()!!
        gate.finishLocaleChange(back)
        assertFalse(gate.consume(request, child, frame, AppLanguage.TAJIK, true))
        assertNull(gate.begin(child, originalVisit, frame, SettingsExternalTarget.TERMS, AppLanguage.TAJIK, true))
        assertNull(gate.begin(child, gate.visit, frame, SettingsExternalTarget.TERMS, "unknown", true))
        val fresh = gate.begin(child, gate.visit, frame, SettingsExternalTarget.TERMS, AppLanguage.TAJIK, true)!!
        assertTrue(gate.awaitParent(fresh, child, frame, AppLanguage.TAJIK, true))
        assertTrue(gate.confirmParent(fresh))
        assertTrue(gate.consume(fresh, child, frame, AppLanguage.TAJIK, true))
    }
}
