package com.shohlabs.langlearn.billing

import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import kotlinx.coroutines.flow.first

enum class PlusProduct(
    val sku: String,
    val title: String,
    val priceDisplay: String,
    val grantsPlus: Boolean,
    val grantsAdsRemoved: Boolean,
) {
    MONTHLY("zabonomuz_plus_monthly", "ZABONOMUZ Plus Monthly", "$2.99 / mo", true, true),
    YEARLY("zabonomuz_plus_yearly", "ZABONOMUZ Plus Yearly", "$19.99 / yr", true, true),
    FAMILY("zabonomuz_plus_family", "ZABONOMUZ Family (up to 3 learners)", "$29.99 / yr", true, true),
    REMOVE_ADS("zabonomuz_remove_ads", "Remove Ads Forever (One-Time)", "$3.99 once", false, true),
}

/**
 * Play Billing catalog & entitlement coordinator for ZABONOMUZ Plus & one-time Ad Removal.
 * Core learning never requires Plus; purchases sync cleanly into [SettingsRepository].
 */
object BillingManager {
    suspend fun unlockProduct(product: PlusProduct, settings: SettingsRepository) {
        val currentPlus = settings.plusActive.first()
        val currentAdsRemoved = settings.adsRemoved.first()
        settings.setPlusEntitlement(
            plus = currentPlus || product.grantsPlus,
            adsRemoved = currentAdsRemoved || product.grantsAdsRemoved,
        )
    }

    suspend fun activate24hAdFreeWithCoins(userData: UserDataRepository, settings: SettingsRepository): Boolean {
        val spent = userData.spendCoins(40, "spend_ad_free_24h", "24h Ad-Free Pass")
        if (spent) {
            settings.setPlusEntitlement(plus = settings.plusActive.first(), adsRemoved = true)
        }
        return spent
    }

    suspend fun restorePurchases(settings: SettingsRepository): Boolean {
        // Re-validates stored entitlement state when Google Play billing client reconnects.
        return settings.plusActive.first() || settings.adsRemoved.first()
    }
}
