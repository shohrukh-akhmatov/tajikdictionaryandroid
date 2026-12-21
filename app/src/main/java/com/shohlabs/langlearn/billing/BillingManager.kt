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
import com.shohlabs.langlearn.domain.model.StudyPlan
import com.android.billingclient.api.ProductDetails
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shohlabs.langlearn.data.settings.SettingsRepository

enum class PlusProduct(val sku: String, val plan: StudyPlan, val yearly: Boolean = false) {
    AD_FREE_MONTHLY("jahon_adfree_monthly", StudyPlan.AD_FREE),
    AD_FREE_YEARLY("jahon_adfree_yearly", StudyPlan.AD_FREE, true),
    MONTHLY("zabonomuz_plus_monthly", StudyPlan.PLUS),
    YEARLY("zabonomuz_plus_yearly", StudyPlan.PLUS, true),
    PRO_MONTHLY("jahon_pro_monthly", StudyPlan.PRO),
    PRO_YEARLY("jahon_pro_yearly", StudyPlan.PRO, true),
    FAMILY("zabonomuz_plus_family", StudyPlan.PRO, true),
    REMOVE_ADS("zabonomuz_remove_ads", StudyPlan.FREE);

    val forSale get() = this != FAMILY && this != REMOVE_ADS &&
        (plan != StudyPlan.AD_FREE || BuildConfig.ADS_ENABLED)

    companion object {
        fun highestPlan(ids: List<String>) =
            entries.filter { it.sku in ids }.maxOfOrNull { it.plan } ?: StudyPlan.FREE
    }
}

data class PlanOffer(
    val product: PlusProduct,
    val details: ProductDetails,
    val offerToken: String,
    val price: String,
)

object BillingManager {
    private val connection = Mutex()
    private val refresh = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeSettings: SettingsRepository? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Synchronized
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
                    scope.launch { restorePurchases(activeSettings ?: settings, appCtx) }
                }
            }
            .build()
        billingClient = client
        return client
    }

    private suspend fun connectIfNeeded(client: BillingClient): Boolean = connection.withLock {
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

    private suspend fun owned(client: BillingClient, type: String): List<Purchase>? {
        val result = runCatching {
            client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build())
        }.getOrNull() ?: return null
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) return null
        return result.purchasesList.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
    }

    suspend fun restorePurchases(settings: SettingsRepository, context: Context): Boolean = refresh.withLock {
        val client = ensureClient(context, settings)
        if (!connectIfNeeded(client)) return false
        val subs = owned(client, BillingClient.ProductType.SUBS)
        val items = owned(client, BillingClient.ProductType.INAPP)
        // Preserve each entitlement independently if its Play query fails.
        settings.updatePurchases(
            subs?.let { PlusProduct.highestPlan(it.flatMap { purchase -> purchase.products }) },
            items?.any { PlusProduct.REMOVE_ADS.sku in it.products },
        )
        for (purchase in subs.orEmpty() + items.orEmpty()) {
            if (purchase.isAcknowledged || PlusProduct.entries.none { it.sku in purchase.products }) continue
            val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
            client.acknowledgePurchase(params) { /* Unacknowledged purchases retry on resume. */ }
        }
        subs != null && items != null
    }

    suspend fun offers(context: Context, settings: SettingsRepository): List<PlanOffer> {
        val client = ensureClient(context, settings)
        if (!connectIfNeeded(client)) return emptyList()
        val products = PlusProduct.entries.filter { it.forSale }
        val query = QueryProductDetailsParams.newBuilder().setProductList(products.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it.sku)
                .setProductType(BillingClient.ProductType.SUBS).build()
        }).build()
        val result = runCatching { client.queryProductDetails(query) }.getOrNull()
        return products.mapNotNull { product ->
            val details = result?.productDetailsList?.find { it.productId == product.sku } ?: return@mapNotNull null
            val period = if (product.yearly) "P1Y" else "P1M"
            val offer = details.subscriptionOfferDetails?.find {
                it.offerId == null && it.pricingPhases.pricingPhaseList.singleOrNull()?.billingPeriod == period
            } ?: return@mapNotNull null
            PlanOffer(product, details, offer.offerToken, offer.pricingPhases.pricingPhaseList.single().formattedPrice)
        }
    }

    suspend fun launchPurchase(activity: Activity, offer: PlanOffer, settings: SettingsRepository): Boolean {
        if (!offer.product.forSale || settings.activeProfile.first().isChild) return false
        val client = ensureClient(activity, settings)
        if (!connectIfNeeded(client)) return false
        val subs = owned(client, BillingClient.ProductType.SUBS) ?: return false
        val current = subs.maxByOrNull { PlusProduct.highestPlan(it.products) }
        val plan = PlusProduct.highestPlan(current?.products.orEmpty())
        if (plan >= offer.product.plan) return false
        val product = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(offer.details).setOfferToken(offer.offerToken).build()
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(product))
        if (current != null && plan != StudyPlan.FREE) {
            params.setSubscriptionUpdateParams(
                BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                    .setOldPurchaseToken(current.purchaseToken)
                    .setSubscriptionReplacementMode(
                        BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITH_TIME_PRORATION,
                    ).build(),
            )
        }
        return client.launchBillingFlow(activity, params.build()).responseCode == BillingClient.BillingResponseCode.OK
    }
}
