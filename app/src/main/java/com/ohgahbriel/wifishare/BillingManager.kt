package com.ohgahbriel.wifishare

import android.content.Context
import android.content.SharedPreferences
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class BillingManager(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "surge_tunnel_prefs"
        private const val KEY_FIRST_LAUNCH = "first_launch_time"
        private const val TRIAL_DAYS = 14L
        private const val KEY_TRIAL_ACKNOWLEDGED = "trial_acknowledged"

        val SUB_MONTHLY = "surge_tunnel_monthly"
        val SUB_YEARLY = "surge_tunnel_yearly"
    }

    sealed class SubscriptionState {
        object Loading : SubscriptionState()
        object TrialActive : SubscriptionState()
        data class TrialDaysLeft(val days: Int) : SubscriptionState()
        object Subscribed : SubscriptionState()
        object Expired : SubscriptionState()
        object Unavailable : SubscriptionState()
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var billingClient: BillingClient? = null
    private val _subscriptionState = MutableStateFlow<SubscriptionState>(SubscriptionState.Loading)
    val subscriptionState: StateFlow<SubscriptionState> = _subscriptionState

    private var productDetails: Map<String, ProductDetails> = emptyMap()

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            handlePurchases(purchases)
        }
    }

    fun initialize() {
        billingClient = BillingClient.newBuilder(context)
            .setListener(purchasesUpdatedListener)
            .enablePendingPurchases()
            .build()

        billingClient?.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    queryProductDetails()
                    queryExistingPurchases()
                } else {
                    evaluateLocalState()
                }
            }

            override fun onBillingServiceDisconnected() {
                evaluateLocalState()
            }
        })
    }

    private fun queryProductDetails() {
        val productList = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(SUB_MONTHLY)
                .setProductType(BillingClient.ProductType.SUBS)
                .build(),
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(SUB_YEARLY)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        )
        val params = QueryProductDetailsParams.newBuilder().setProductList(productList).build()

        billingClient?.queryProductDetailsAsync(params) { _, details ->
            productDetails = details.associateBy { it.productId }
        }
    }

    private fun queryExistingPurchases() {
        billingClient?.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        ) { _, purchases ->
            handlePurchases(purchases)
        }
    }

    private fun handlePurchases(purchases: List<Purchase>) {
        val activeSub = purchases.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED && !it.isAcknowledged }
        activeSub?.let { acknowledgePurchase(it) }

        val hasActive = purchases.any {
            it.purchaseState == Purchase.PurchaseState.PURCHASED &&
            (it.isAutoRenewing || !it.isAcknowledged)
        }

        if (hasActive) {
            _subscriptionState.value = SubscriptionState.Subscribed
        } else {
            evaluateLocalState()
        }
    }

    private fun acknowledgePurchase(purchase: Purchase) {
        val params = com.android.billingclient.api.AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        billingClient?.acknowledgePurchase(params) { _, _ -> }
    }

    private fun evaluateLocalState() {
        val firstLaunch = prefs.getLong(KEY_FIRST_LAUNCH, 0L)
        if (firstLaunch == 0L) {
            _subscriptionState.value = SubscriptionState.TrialActive
            return
        }

        val elapsed = System.currentTimeMillis() - firstLaunch
        val daysLeft = TRIAL_DAYS - (elapsed / (24 * 60 * 60 * 1000))

        when {
            daysLeft > 0 -> _subscriptionState.value = SubscriptionState.TrialDaysLeft(daysLeft.toInt())
            else -> _subscriptionState.value = SubscriptionState.Expired
        }
    }

    fun recordFirstLaunch() {
        prefs.edit().putLong(KEY_FIRST_LAUNCH, System.currentTimeMillis()).apply()
    }

    fun isFirstLaunch(): Boolean = prefs.getLong(KEY_FIRST_LAUNCH, 0L) == 0L

    fun startPurchase(productId: String, activity: android.app.Activity) {
        val details = productDetails[productId]
        if (details == null) {
            queryProductDetails()
            return
        }

        val offerToken = details.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: return
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        billingClient?.launchBillingFlow(activity, flowParams)
    }

    fun restorePurchases() {
        queryExistingPurchases()
    }

    fun destroy() {
        billingClient?.endConnection()
    }
}