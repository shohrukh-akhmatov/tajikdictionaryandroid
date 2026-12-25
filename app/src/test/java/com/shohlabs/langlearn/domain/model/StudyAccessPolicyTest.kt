package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.BuildConfig
import com.shohlabs.langlearn.billing.NewPlaySalePolicy
import com.shohlabs.langlearn.billing.PlusProduct
import com.shohlabs.langlearn.data.settings.InMemoryPreferences
import com.shohlabs.langlearn.data.settings.ReaderSentenceVisit
import com.shohlabs.langlearn.data.settings.ReaderTranslationAllowance
import com.shohlabs.langlearn.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyAccessPolicyTest {
    @Test
    fun newSalesCatalogOnlyPermitsPlusAndLeavesHistoricalReceiptMapIntact() {
        assertFalse(BuildConfig.PLAY_BILLING_ENABLED)
        assertTrue(NewPlaySalePolicy.catalog(BuildConfig.PLAY_BILLING_ENABLED).isEmpty())
        assertEquals(listOf(PlusProduct.MONTHLY, PlusProduct.YEARLY), NewPlaySalePolicy.catalog(true))
        for (product in PlusProduct.entries) {
            val period = if (product.yearly) "P1Y" else "P1M"
            assertFalse(NewPlaySalePolicy.permits(false, product, product.sku, period))
            assertEquals(product in listOf(PlusProduct.MONTHLY, PlusProduct.YEARLY),
                NewPlaySalePolicy.permits(true, product, product.sku, period))
            assertFalse(NewPlaySalePolicy.permits(true, product, "unknown", period))
            assertFalse(NewPlaySalePolicy.permits(true, product, product.sku, if (product.yearly) "P1M" else "P1Y"))
            assertFalse(NewPlaySalePolicy.permits(true, product, product.sku, null))
            assertEquals(product.plan, PlusProduct.highestPlan(listOf(product.sku)))
        }
        assertFalse(NewPlaySalePolicy.permits(true, PlusProduct.MONTHLY, PlusProduct.PRO_MONTHLY.sku, "P1M"))
        assertFalse(NewPlaySalePolicy.permits(true, PlusProduct.YEARLY, PlusProduct.AD_FREE_YEARLY.sku, "P1Y"))
    }


    @Test
    fun withoutBillingStudyIsUnlimitedAndProfileLimitIsOne() = runBlocking {
        assertFalse(BuildConfig.PLAY_BILLING_ENABLED)
        assertTrue(StudyAccessPolicy.isStudyUnlimited)
        assertFalse(StudyAccessPolicy.isBillingActive)
        for (plan in StudyPlan.entries) {
            assertEquals(1, StudyAccessPolicy.effectiveProfileLimit(plan))
        }

        val settings = SettingsRepository(InMemoryPreferences())
        settings.setMode(DictionaryMode.TJ_EN)
        val entitlement = settings.writingEntitlement.first()
        assertNotNull(entitlement)
        assertTrue(settings.withCurrentWritingEntitlement(entitlement!!) {})

        // Open-access Writing Studio still enforces owner/presentation invalidation.
        settings.setStudyMode(DictionaryMode.TJ_RU)
        assertFalse(settings.withCurrentWritingEntitlement(entitlement) {})
    }

    @Test
    fun readerTranslationWithoutQuotaAdmitsBeyondDailyCapWhileKeepingStaleFence() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setMode(DictionaryMode.TJ_EN)
        val day = 26_000L
        assertTrue(settings.consumeAllowance(StudyAllowance.TRANSLATIONS, StudyAllowance.TRANSLATIONS.dailyBaseLimit, day))
        assertEquals(0, settings.remainingAllowance(StudyAllowance.TRANSLATIONS, day))

        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        val visit = ReaderSentenceVisit(origin, settings.practicePresentation.value, "One two three.", DictionaryMode.TJ_EN)
        val first = requireNotNull(visit.begin("one"))
        assertEquals(
            ReaderTranslationAllowance.ADMITTED,
            settings.consumeReaderTranslationForOrigin(visit, first, day, enforceQuota = false),
        )
        // Replaying the same consumed attempt must still be rejected as STALE.
        assertEquals(
            ReaderTranslationAllowance.STALE,
            settings.consumeReaderTranslationForOrigin(visit, first, day, enforceQuota = false),
        )
    }
    @Test
    fun installedProfilePolicyPreservesLegacyRowsButCannotUnlockMultipleLearners() = runBlocking {
        val prefs = InMemoryPreferences()
        val legacy = SettingsRepository(prefs)
        legacy.setMode(DictionaryMode.TJ_EN)
        legacy.updatePurchases(StudyPlan.PRO, true)
        val first = requireNotNull(legacy.addProfile("First", "", ""))
        val second = requireNotNull(legacy.addProfile("Second", "", ""))
        val installed = SettingsRepository(prefs, StudyAccessPolicy::effectiveProfileLimit)
        val registry = installed.profiles.first()
        assertEquals(3, registry.size)
        assertEquals(StudyPlan.PRO, installed.studyPlan.first())
        assertEquals(second.id, installed.activeProfile.first().id)
        assertEquals(null, installed.addProfile("Third", "", ""))
        assertEquals(null, installed.captureProfileEditor(null))
        installed.switchProfile(first.id)
        assertEquals(second.id, installed.activeProfile.first().id)
        assertEquals(registry, installed.profiles.first())
    }
}
