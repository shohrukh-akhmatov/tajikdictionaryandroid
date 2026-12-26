package com.shohlabs.langlearn.ads

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TcfConsentSignalsTest {
    @Test
    fun `outside GDPR both storage and Yandex are allowed`() {
        val signals = TcfConsentSignals(0, null, null)

        assertTrue(signals.allowsStorage(consentNotRequired = false))
        assertFalse(signals.allowsYandex(consentNotRequired = false))
        assertFalse(signals.allowsYandex(consentNotRequired = false, privacyOptionsNotRequired = false))
        assertTrue(signals.allowsYandex(consentNotRequired = false, privacyOptionsNotRequired = true))
        assertTrue(signals.allowsYandex(consentNotRequired = true))
    }

    @Test
    fun `outside GDPR with obtained status allows personalization only when privacy options not required and no GPP`() {
        val noGpp = TcfConsentSignals.fromStoredValues(mapOf("IABTCF_gdprApplies" to 0))
        assertTrue(noGpp.allowsYandex(consentNotRequired = false, privacyOptionsNotRequired = true))
        assertTrue(noGpp.allowsPersonalization(consentNotRequired = false, privacyOptionsNotRequired = true))
        assertFalse(noGpp.allowsYandex(consentNotRequired = false, privacyOptionsNotRequired = false))
        assertFalse(noGpp.allowsPersonalization(consentNotRequired = false, privacyOptionsNotRequired = false))

        for ((key, value) in listOf(
            "IABGPP_HDR_GppString" to "DBABMA~CPXxRfA",
            "IABGPP_HDR_GppString" to 123,
            "IABGPP_GppSID" to "7",
            "IABGPP_GppSID" to true,
        )) {
            val withGpp = TcfConsentSignals.fromStoredValues(mapOf("IABTCF_gdprApplies" to 0, key to value))
            assertTrue(withGpp.hasGppSignal)
            assertFalse(withGpp.allowsYandex(consentNotRequired = false, privacyOptionsNotRequired = true))
            assertFalse(withGpp.allowsPersonalization(consentNotRequired = false, privacyOptionsNotRequired = true))
            assertFalse(withGpp.allowsYandex(consentNotRequired = true, privacyOptionsNotRequired = true))
            assertFalse(withGpp.allowsPersonalization(consentNotRequired = true, privacyOptionsNotRequired = true))
        }

        val blankGpp = TcfConsentSignals.fromStoredValues(
            mapOf("IABTCF_gdprApplies" to 0, "IABGPP_HDR_GppString" to "   "),
        )
        assertFalse(blankGpp.hasGppSignal)
        assertTrue(blankGpp.allowsYandex(consentNotRequired = false, privacyOptionsNotRequired = true))
        assertTrue(blankGpp.allowsPersonalization(consentNotRequired = false, privacyOptionsNotRequired = true))
    }

    @Test
    fun `fresh not-required status does not override other privacy signals`() {
        for (applies in listOf(0, null)) {
            val clean = TcfConsentSignals(applies, null, null)
            assertTrue(clean.allowsYandex(consentNotRequired = true))
            assertTrue(clean.allowsPersonalization(consentNotRequired = true))
            assertFalse(clean.allowsYandex(consentNotRequired = true, privacyOptionsRequired = true))
            assertFalse(clean.allowsPersonalization(consentNotRequired = true, privacyOptionsRequired = true))
            val gpp = clean.copy(hasGppSignal = true)
            assertFalse(gpp.allowsYandex(consentNotRequired = true))
            assertFalse(gpp.allowsPersonalization(consentNotRequired = true))
            assertTrue(AdConsentSnapshot(
                gpp, null, obtained = false, notRequired = true,
                privacyOptionsRequired = true,
            ).mode() == AdConsentSnapshot.Mode.STANDARD)
        }
    }

    @Test
    fun `purpose one denial prevents Yandex even when vendor is listed`() {
        val signals = TcfConsentSignals(1, "0", "1~1033")

        assertFalse(signals.allowsStorage(consentNotRequired = false))
        assertFalse(signals.allowsYandex(consentNotRequired = false))
    }

    @Test
    fun `Yandex requires its additional-consent ID inside GDPR`() {
        val absent = TcfConsentSignals(1, "1", null)
        val present = TcfConsentSignals(1, "1", "1~755.1033")

        assertFalse(absent.allowsYandex(consentNotRequired = false))
        assertTrue(present.allowsYandex(consentNotRequired = false))
    }

    @Test
    fun `unknown region follows UMP not-required status conservatively`() {
        val signals = TcfConsentSignals(null, null, null)

        assertFalse(signals.allowsStorage(consentNotRequired = false))
        assertFalse(signals.allowsYandex(consentNotRequired = false, privacyOptionsNotRequired = true))
        assertFalse(signals.allowsPersonalization(consentNotRequired = false, privacyOptionsNotRequired = true))
        assertTrue(signals.allowsStorage(consentNotRequired = true))
        assertTrue(signals.allowsYandex(consentNotRequired = true))
    }

    @Test
    fun `declining inside GDPR still serves ads but not personalized ones`() {
        // Purpose 1 granted, personalization purposes 3 and 4 denied: the
        // user declined personalization, so ads must keep serving as
        // non-personalized rather than disappearing.
        val declined = TcfConsentSignals(1, "1000", "1~1033")

        assertTrue(declined.allowsStorage(consentNotRequired = false))
        assertTrue(declined.allowsYandex(consentNotRequired = false))
        assertFalse(declined.allowsPersonalization(consentNotRequired = false))
    }

    @Test
    fun `personalization needs both profile-building purposes`() {
        val onlyThree = TcfConsentSignals(1, "1010", "1~1033")
        val onlyFour = TcfConsentSignals(1, "1001", "1~1033")
        val both = TcfConsentSignals(1, "1011", "1~1033")

        assertFalse(onlyThree.allowsPersonalization(consentNotRequired = false))
        assertFalse(onlyFour.allowsPersonalization(consentNotRequired = false))
        assertTrue(both.allowsPersonalization(consentNotRequired = false))
    }

    @Test
    fun `outside GDPR personalization is allowed`() {
        assertFalse(TcfConsentSignals(0, null, null).allowsPersonalization(consentNotRequired = false))
        assertTrue(TcfConsentSignals(0, null, null).allowsPersonalization(consentNotRequired = true))
        assertTrue(TcfConsentSignals(null, null, null).allowsPersonalization(consentNotRequired = true))
        assertFalse(TcfConsentSignals(null, null, null).allowsPersonalization(consentNotRequired = false))
    }

    @Test
    fun `explicit invalid GDPR value never gets the missing-key fallback`() {
        for (bad in listOf(null, -1, 2, true, 0L, "unknown", "+0", " 0")) {
            val invalid = TcfConsentSignals.fromStoredValues(mapOf("IABTCF_gdprApplies" to bad))
            assertFalse(invalid.allowsStorage(true))
            assertFalse(invalid.allowsPersonalization(true))
            assertFalse(invalid.allowsYandex(true))
        }
        val absent = TcfConsentSignals.fromStoredValues(emptyMap<String, Any>())
        assertTrue(absent.allowsStorage(true))
        assertFalse(absent.allowsStorage(false))
        for (valid in listOf(0, "0")) {
            assertTrue(TcfConsentSignals.fromStoredValues(mapOf("IABTCF_gdprApplies" to valid)).allowsStorage(false))
        }
        val conflicting = TcfConsentSignals(1, "1000", "1~1033")
        assertFalse(conflicting.allowsPersonalization(true))
        assertFalse(TcfConsentSignals(1, "0000", "1~1033").allowsStorage(true))
        assertFalse(TcfConsentSignals(1, "1011", "1~1033").allowsStorage(true))
        assertFalse(TcfConsentSignals(1, "1011", "1~1033").allowsPersonalization(true))
        assertFalse(TcfConsentSignals(1, "1011", "1~1033").allowsYandex(true))
    }

    @Test
    fun `malformed purpose bits cannot grant storage or personalization`() {
        val malformed = TcfConsentSignals(1, "1011x", "1~1033")
        assertFalse(malformed.allowsStorage(false))
        assertFalse(malformed.allowsPersonalization(false))
        assertFalse(malformed.allowsYandex(false))
    }

    @Test
    fun `vendor consent is restricted to valid AC versions and consented lists`() {
        for (allowed in listOf("1~1033", "2~1033~dv.", "2~1033~dv", "2~1033.755~dv.42")) {
            assertTrue(TcfConsentSignals(1, "1011", allowed).allowsYandex(false))
        }
        for (denied in listOf("3~1033", "1~1033~other", "2~1033", "2~~dv.1033",
            "2~1033~oops", "2~1033~dv..42", "1~+1033", "1~1033..42", "1~1033.x")) {
            assertFalse(TcfConsentSignals(1, "1011", denied).allowsYandex(false))
        }
    }

    @Test
    fun `limited mode requires a fresh explicit valid purpose one refusal`() {
        val deniedStorage = TcfConsentSignals(1, "0000", "1~1033")
        val eligible = AdConsentSnapshot(deniedStorage, "Csample.valid", obtained = true, notRequired = false)
        assertTrue(eligible.mode() == AdConsentSnapshot.Mode.LIMITED)
        assertFalse(eligible.signals.allowsStorage(false))
        assertFalse(eligible.signals.allowsYandex(false))
        assertFalse(eligible.signals.allowsPersonalization(false))
        for (invalidTc in listOf(null, "", " ", "abc", "Cabc..def", "Ca?b", ".abc")) {
            assertTrue(eligible.copy(tcString = invalidTc).mode() == AdConsentSnapshot.Mode.DENIED)
        }
        assertTrue(eligible.copy(obtained = false).mode() == AdConsentSnapshot.Mode.DENIED)
        assertTrue(eligible.copy(notRequired = true).mode() == AdConsentSnapshot.Mode.DENIED)
        assertTrue(eligible.copy(signals = deniedStorage.copy(gdprApplies = null)).mode() == AdConsentSnapshot.Mode.DENIED)
        assertTrue(eligible.copy(signals = deniedStorage.copy(purposeConsents = "0x")).mode() == AdConsentSnapshot.Mode.DENIED)
    }

    @Test
    fun `standard mode does not manufacture storage or personalization consent`() {
        val outside = AdConsentSnapshot(TcfConsentSignals(null, null, null), null, obtained = false, notRequired = true)
        assertTrue(outside.mode() == AdConsentSnapshot.Mode.STANDARD)
        val nonpersonalized = AdConsentSnapshot(TcfConsentSignals(1, "1000", null), "Csample", obtained = true, notRequired = false)
        assertTrue(nonpersonalized.mode() == AdConsentSnapshot.Mode.STANDARD)
        assertFalse(nonpersonalized.signals.allowsPersonalization(false))
    }
}
