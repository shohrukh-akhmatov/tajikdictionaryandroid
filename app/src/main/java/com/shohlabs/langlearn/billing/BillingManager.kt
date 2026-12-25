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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.shohlabs.langlearn.BuildConfig
import com.shohlabs.langlearn.domain.model.StudyPlan
import com.android.billingclient.api.ProductDetails
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.domain.model.ProfileKind

enum class PlusProduct(val sku: String, val plan: StudyPlan, val yearly: Boolean = false) {
    AD_FREE_MONTHLY("jahon_adfree_monthly", StudyPlan.AD_FREE),
    AD_FREE_YEARLY("jahon_adfree_yearly", StudyPlan.AD_FREE, true),
    MONTHLY("zabonomuz_plus_monthly", StudyPlan.PLUS),
    YEARLY("zabonomuz_plus_yearly", StudyPlan.PLUS, true),
    PRO_MONTHLY("jahon_pro_monthly", StudyPlan.PRO),
    PRO_YEARLY("jahon_pro_yearly", StudyPlan.PRO, true),
    FAMILY("zabonomuz_plus_family", StudyPlan.PRO, true),
    REMOVE_ADS("zabonomuz_remove_ads", StudyPlan.FREE);

    // New sales are separate from the full historical receipt/entitlement map.
    val forSale get() = this == MONTHLY || this == YEARLY

    companion object {
        fun highestPlan(ids: List<String>) =
            entries.filter { it.sku in ids }.maxOfOrNull { it.plan } ?: StudyPlan.FREE
    }
}

/** Pure future new-sale policy. Restoring historical receipts does not use this whitelist. */
internal object NewPlaySalePolicy {
    fun catalog(billingEnabled: Boolean): List<PlusProduct> =
        if (billingEnabled) PlusProduct.entries.filter { it.forSale } else emptyList()

    fun permits(billingEnabled: Boolean, product: PlusProduct, productId: String, billingPeriod: String?): Boolean =
        billingEnabled && product.forSale && product.sku == productId &&
            billingPeriod == if (product.yearly) "P1Y" else "P1M"
}

data class PlanOffer(
    val product: PlusProduct,
    val details: ProductDetails,
    val offerToken: String,
    val price: String,
)

/** One intentional adult Plans visit; never remint authority after an await or modal dismissal. */
internal class AdultBillingVisit(
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    private val mounted: () -> Boolean,
) {
    @Volatile private var retired = false

    fun close() { retired = true }

    fun permits(current: PracticeOwnership?, currentFrame: PracticePresentation): Boolean =
        !retired && mounted() && current != null && current == owner &&
            current.admitsAdultFeature &&
            currentFrame === frame && frame.allows(current)

    fun dispatchIfPermitted(
        current: PracticeOwnership?, currentFrame: PracticePresentation, action: () -> Unit,
    ): Boolean {
        if (!permits(current, currentFrame)) return false
        action()
        return true
    }

    /** Synchronous action only: no network suspension, nested Settings or Room locks. */
    suspend fun admit(settings: SettingsRepository, action: () -> Unit = {}): Boolean =
        withContext(Dispatchers.Main.immediate) {
            var allowed = false
            settings.withCurrentGeneralLearningOwnership(owner) { current ->
                allowed = dispatchIfPermitted(current, settings.practicePresentation.value, action)
            }
            allowed
        }
}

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

    // Automatic startup/listener entitlement reconciliation remains owner-independent.
    suspend fun restorePurchases(settings: SettingsRepository, context: Context): Boolean = refresh.withLock {
        refreshPurchasesLocked(settings, context)
    }

    internal suspend fun restoreFromPlans(
        settings: SettingsRepository, context: Context, visit: AdultBillingVisit,
    ): Boolean = refresh.withLock {
        // A queued explicit restore must acquire fresh admission inside the refresh mutex.
        refreshPurchasesLocked(settings, context, visit)
    }

    private suspend fun refreshPurchasesLocked(
        settings: SettingsRepository, context: Context, visit: AdultBillingVisit? = null,
    ): Boolean {
        suspend fun admitted(): Boolean {
            if (visit == null) return true
            currentCoroutineContext().ensureActive()
            return visit.admit(settings)
        }
        if (!admitted()) return false
        val client = ensureClient(context, settings)
        if (!connectIfNeeded(client) || !admitted()) return false
        val subs = owned(client, BillingClient.ProductType.SUBS)
        if (!admitted()) return false
        val items = owned(client, BillingClient.ProductType.INAPP)
        if (!admitted()) return false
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
        return subs != null && items != null && admitted()
    }

    internal suspend fun offers(
        context: Context, settings: SettingsRepository, visit: AdultBillingVisit,
    ): List<PlanOffer> {
        val products = NewPlaySalePolicy.catalog(BuildConfig.PLAY_BILLING_ENABLED)
        if (products.isEmpty() || !visit.admit(settings)) return emptyList()
        val client = ensureClient(context, settings)
        if (!connectIfNeeded(client) || !visit.admit(settings)) return emptyList()
        val query = QueryProductDetailsParams.newBuilder().setProductList(products.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it.sku)
                .setProductType(BillingClient.ProductType.SUBS).build()
        }).build()
        val result = try {
            client.queryProductDetails(query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return emptyList()
        }
        currentCoroutineContext().ensureActive()
        if (!visit.admit(settings) || result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            return emptyList()
        }
        return products.mapNotNull { product ->
            val details = result?.productDetailsList?.find { it.productId == product.sku } ?: return@mapNotNull null
            val offer = matchingBaseOffer(product, details) ?: return@mapNotNull null
            PlanOffer(product, details, offer.offerToken, offer.pricingPhases.pricingPhaseList.single().formattedPrice)
        }
    }

    private fun matchingBaseOffer(product: PlusProduct, details: ProductDetails, token: String? = null) =
        details.subscriptionOfferDetails?.firstOrNull { offer ->
            details.productType == BillingClient.ProductType.SUBS && offer.offerId == null &&
                offer.offerToken.isNotBlank() && (token == null || offer.offerToken == token) &&
                NewPlaySalePolicy.permits(BuildConfig.PLAY_BILLING_ENABLED, product, details.productId,
                    offer.pricingPhases.pricingPhaseList.singleOrNull()?.billingPeriod)
        }

    internal suspend fun launchPurchase(
        activity: Activity, offer: PlanOffer, settings: SettingsRepository, visit: AdultBillingVisit,
    ): Boolean {
        if (matchingBaseOffer(offer.product, offer.details, offer.offerToken) == null || !visit.admit(settings)) return false
        val client = ensureClient(activity, settings)
        if (!connectIfNeeded(client) || !visit.admit(settings)) return false
        val subs = owned(client, BillingClient.ProductType.SUBS) ?: return false
        currentCoroutineContext().ensureActive()
        if (!visit.admit(settings)) return false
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
        // Recheck the exact frozen adult visit at the actual synchronous Play dispatch.
        // No lock is held while connecting, reading products or querying subscriptions.
        var launched = false
        val admitted = visit.admit(settings) {
            if (!activity.isFinishing && !activity.isDestroyed && client.isReady &&
                matchingBaseOffer(offer.product, offer.details, offer.offerToken) != null) {
                launched = client.launchBillingFlow(activity, params.build()).responseCode ==
                    BillingClient.BillingResponseCode.OK
            }
        }
        return admitted && launched
    }
}
