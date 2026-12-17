package com.shohlabs.langlearn.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.shohlabs.langlearn.BuildConfig
import com.shohlabs.langlearn.ambient.AmbientLessonScheduler
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository

enum class PlusProduct(
    val sku: String,
    val title: String,
    val priceDisplay: String,
    val grantsPlus: Boolean,
    val grantsAdsRemoved: Boolean,
    val isSubscription: Boolean,
) {
    MONTHLY("zabonomuz_plus_monthly", "Plus Monthly", "$2.99 / mo", true, true, true),
    YEARLY("zabonomuz_plus_yearly", "Plus Yearly", "$19.99 / yr", true, true, true),
    FAMILY("zabonomuz_plus_family", "Family (up to 3 learners)", "$29.99 / yr", true, true, true),
    REMOVE_ADS("zabonomuz_remove_ads", "Remove Ads Forever (One-Time)", "$3.99 once", false, true, false),
}

/**
 * Google Play Billing 7.1 coordinator for Plus & one-time Ad Removal.
 * Core learning never requires Plus; purchases sync cleanly into [SettingsRepository].
 */
object BillingManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeSettings: SettingsRepository? = null

    @Volatile
    private var billingClient: BillingClient? = null

    private fun ensureClient(context: Context, settings: SettingsRepository): BillingClient {
        activeSettings = settings
        billingClient?.let { return it }
        val appCtx = context.applicationContext
        val client = BillingClient.newBuilder(appCtx)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .enablePrepaidPlans()
                    .build(),
            )
            .setListener { billingResult, purchases ->
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
                    scope.launch { handlePurchases(appCtx, purchases, activeSettings ?: settings, authoritative = false, isRestore = false) }
                }
            }
            .build()
        billingClient = client
        return client
    }

    private suspend fun connectIfNeeded(client: BillingClient): Boolean {
        if (client.isReady) return true
        val ready = CompletableDeferred<Boolean>()
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (!ready.isCompleted) {
                    ready.complete(result.responseCode == BillingClient.BillingResponseCode.OK)
                }
            }

            override fun onBillingServiceDisconnected() {
                if (!ready.isCompleted) ready.complete(false)
            }
        })
        return withTimeoutOrNull(4000L) { ready.await() } ?: false
    }

    private suspend fun handlePurchases(
        context: Context,
        purchases: List<Purchase>,
        settings: SettingsRepository,
        authoritative: Boolean,
        isRestore: Boolean,
    ) {
        val client = billingClient
        var anyPlus = false
        var anyAdsRemoved = false
        var sawSubscription = false

        for (purchase in purchases) {
            if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) continue
            // Acknowledge independently of entitlement: a transient ack failure must not hide a paid purchase.
            if (!purchase.isAcknowledged && client != null && client.isReady) {
                val ackParams = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(purchase.purchaseToken)
                    .build()
                runCatching {
                    val done = CompletableDeferred<BillingResult>()
                    client.acknowledgePurchase(ackParams) { res -> done.complete(res) }
                    withTimeoutOrNull(3000L) { done.await() }
                }
            }

            val matched = purchase.products.mapNotNull { sku -> PlusProduct.entries.firstOrNull { it.sku == sku } }
            for (product in matched) {
                if (product.grantsPlus) anyPlus = true
                if (product.grantsAdsRemoved) anyAdsRemoved = true
                if (product.isSubscription) sawSubscription = true
            }
        }

        val currentPlus = settings.plusActive.first()
        val currentAdsRemoved = settings.adsRemoved.first()
        val nextPlus = if (authoritative) anyPlus else currentPlus || anyPlus
        val nextAdsRemoved = if (authoritative) {
            anyAdsRemoved || anyPlus
        } else {
            currentAdsRemoved || anyAdsRemoved || anyPlus
        }
        settings.setPlusEntitlement(plus = nextPlus, adsRemoved = nextAdsRemoved)

        // Only schedule a trial reminder for a fresh subscription purchase, never on restore or
        // for an already-active paid subscription.
        if (!isRestore && sawSubscription && settings.recordTrialStartIfUnset()) {
            val trialStart = settings.trialStartEpochMs.first()
            if (trialStart > 0L) {
                AmbientLessonScheduler.scheduleTrialReminder(
                    context,
                    trialStart + 5L * AmbientLessonScheduler.DAY_MS,
                )
            }
        }
    }

    suspend fun launchPurchase(
        activity: Activity,
        product: PlusProduct,
        settings: SettingsRepository,
    ): Boolean {
        val client = ensureClient(activity, settings)
        val connected = runCatching { connectIfNeeded(client) }.getOrDefault(false)
        if (connected) {
            val productType = if (product.isSubscription) {
                BillingClient.ProductType.SUBS
            } else {
                BillingClient.ProductType.INAPP
            }
            val queryParams = QueryProductDetailsParams.newBuilder()
                .setProductList(
                    listOf(
                        QueryProductDetailsParams.Product.newBuilder()
                            .setProductId(product.sku)
                            .setProductType(productType)
                            .build(),
                    ),
                )
                .build()
            val result = runCatching { client.queryProductDetails(queryParams) }.getOrNull()
            val details = result?.productDetailsList?.firstOrNull()
            if (details != null) {
                val flowProductBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(details)
                if (product.isSubscription) {
                    details.subscriptionOfferDetails?.firstOrNull()?.offerToken?.let { token ->
                        flowProductBuilder.setOfferToken(token)
                    }
                }
                val flowParams = BillingFlowParams.newBuilder()
                    .setProductDetailsParamsList(listOf(flowProductBuilder.build()))
                    .build()
                val res = client.launchBillingFlow(activity, flowParams)
                if (res.responseCode == BillingClient.BillingResponseCode.OK) {
                    return true
                }
            }
        }
        // Graceful offline/local debug fallback when Play Console SKU is not yet published.
        if (BuildConfig.DEBUG) {
            unlockProduct(product, settings)
            if (product.isSubscription && settings.recordTrialStartIfUnset()) {
                val trialStart = settings.trialStartEpochMs.first()
                if (trialStart > 0L) {
                    AmbientLessonScheduler.scheduleTrialReminder(
                        activity,
                        trialStart + 5L * AmbientLessonScheduler.DAY_MS,
                    )
                }
            }
            return true
        }
        return false
    }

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
            settings.setAdFreeUntilEpochMs(System.currentTimeMillis() + 24L * 3_600_000L)
        }
        return spent
    }

    suspend fun restorePurchases(settings: SettingsRepository, context: Context? = null): Boolean {
        if (context != null) {
            val client = ensureClient(context, settings)
            if (runCatching { connectIfNeeded(client) }.getOrDefault(false)) {
                val subsResult = runCatching {
                    client.queryPurchasesAsync(
                        QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(),
                    )
                }.getOrNull()
                val inappResult = runCatching {
                    client.queryPurchasesAsync(
                        QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
                    )
                }.getOrNull()
                val subsOk = subsResult?.billingResult?.responseCode == BillingClient.BillingResponseCode.OK
                val inappOk = inappResult?.billingResult?.responseCode == BillingClient.BillingResponseCode.OK
                val purchases = buildList {
                    if (subsOk) addAll(subsResult?.purchasesList.orEmpty())
                    if (inappOk) addAll(inappResult?.purchasesList.orEmpty())
                }
                // Only an authoritative successful query of both product types may revoke entitlement.
                if (subsOk && inappOk) {
                    handlePurchases(context.applicationContext, purchases, settings, authoritative = true, isRestore = true)
                } else if (subsOk || inappOk) {
                    handlePurchases(context.applicationContext, purchases, settings, authoritative = false, isRestore = true)
                }
            }
        }
        return settings.plusActive.first() || settings.adsRemovedEffective.first()
    }
}
