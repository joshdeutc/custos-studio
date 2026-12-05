package com.jo.selfcontrol.ultimate

import android.app.Activity
import android.content.Context
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Handles Google UMP GDPR consent, AdMob banner ads (Free tier only, strictly inside Custos
 * configuration/stats screens), and Google Play Billing for the one-time `custos_full_unlock`
 * Pro upgrade.
 */
object MonetizationManager : PurchasesUpdatedListener {

    private const val TAG = "Custos.Monetization"
    private const val PREFS_NAME = "custos_monetization"
    private const val KEY_IS_PRO = "is_pro_unlocked"
    private const val KEY_DEBUG_PRO_OVERRIDE = "debug_pro_override"

    private var billingClient: BillingClient? = null
    private var proProductDetails: ProductDetails? = null
    private var consentInformation: ConsentInformation? = null
    private val adsInitialized = AtomicBoolean(false)
    private var statusListener: (() -> Unit)? = null
    private var appContext: Context? = null

    fun isPro(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (BuildConfig.DEBUG && prefs.getBoolean(KEY_DEBUG_PRO_OVERRIDE, false)) {
            return true
        }
        return prefs.getBoolean(KEY_IS_PRO, false)
    }

    fun isPrivacyOptionsRequired(): Boolean {
        return consentInformation?.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    fun getFormattedPrice(): String? {
        return proProductDetails?.oneTimePurchaseOfferDetails?.formattedPrice
    }

    fun init(activity: Activity, onStatusChanged: () -> Unit) {
        appContext = activity.applicationContext
        statusListener = onStatusChanged
        initBilling(activity.applicationContext)
        requestConsentAndInitAds(activity)
    }

    private fun initBilling(context: Context) {
        if (billingClient?.isReady == true) {
            queryExistingPurchases()
            return
        }
        val client = BillingClient.newBuilder(context)
            .setListener(this)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .build()
            )
            .build()
        billingClient = client
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    Log.i(TAG, "Play Billing connected")
                    queryProProductDetails()
                    queryExistingPurchases()
                } else {
                    Log.w(TAG, "Play Billing setup code=${result.responseCode}: ${result.debugMessage}")
                }
            }

            override fun onBillingServiceDisconnected() {
                Log.w(TAG, "Play Billing disconnected")
            }
        })
    }

    private fun queryProProductDetails() {
        val client = billingClient ?: return
        val productList = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(BuildConfig.PRO_PRODUCT_ID)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        )
        val params = QueryProductDetailsParams.newBuilder().setProductList(productList).build()
        client.queryProductDetailsAsync(params) { result, queryResult ->
            val detailsList = queryResult.productDetailsList
            if (result.responseCode == BillingClient.BillingResponseCode.OK && detailsList.isNotEmpty()) {
                proProductDetails = detailsList.first()
                Log.i(TAG, "Loaded Pro product: ${proProductDetails?.productId} (${getFormattedPrice()})")
                statusListener?.invoke()
            }
        }
    }

    private fun queryExistingPurchases() {
        val client = billingClient ?: return
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                handlePurchases(purchases)
            }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            handlePurchases(purchases)
        } else if (result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED) {
            Log.w(TAG, "Purchase update code=${result.responseCode}: ${result.debugMessage}")
        }
    }

    private fun handlePurchases(purchases: List<Purchase>) {
        val ctx = appContext ?: return
        var unlocked = false
        for (purchase in purchases) {
            if (BuildConfig.PRO_PRODUCT_ID in purchase.products &&
                purchase.purchaseState == Purchase.PurchaseState.PURCHASED
            ) {
                unlocked = true
                if (!purchase.isAcknowledged) {
                    val ackParams = AcknowledgePurchaseParams.newBuilder()
                        .setPurchaseToken(purchase.purchaseToken)
                        .build()
                    billingClient?.acknowledgePurchase(ackParams) { ackResult ->
                        Log.i(TAG, "Purchase acknowledged code=${ackResult.responseCode}")
                    }
                }
            }
        }
        if (unlocked) {
            setProUnlocked(ctx, true)
        }
    }

    private fun setProUnlocked(context: Context, unlocked: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_IS_PRO, false) != unlocked) {
            prefs.edit().putBoolean(KEY_IS_PRO, unlocked).apply()
            statusListener?.invoke()
        }
    }

    fun launchProPurchase(activity: Activity) {
        val client = billingClient
        val details = proProductDetails
        if (client == null || !client.isReady || details == null) {
            Toast.makeText(
                activity,
                "Google Play Billing unavailable right now. Make sure the app was installed from Play Store testing.",
                Toast.LENGTH_LONG
            ).show()
            initBilling(activity.applicationContext)
            return
        }
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .build()
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()
        client.launchBillingFlow(activity, flowParams)
    }

    fun toggleDebugProOverride(context: Context): Boolean {
        if (!BuildConfig.DEBUG) return isPro(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = !prefs.getBoolean(KEY_DEBUG_PRO_OVERRIDE, false)
        prefs.edit().putBoolean(KEY_DEBUG_PRO_OVERRIDE, next).apply()
        statusListener?.invoke()
        return isPro(context)
    }

    fun requestConsentAndInitAds(activity: Activity) {
        if (isPro(activity)) return
        val params = ConsentRequestParameters.Builder().build()
        val info = UserMessagingPlatform.getConsentInformation(activity)
        consentInformation = info
        info.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    if (formError != null) {
                        Log.w(TAG, "UMP consent form notice: ${formError.message}")
                    }
                    if (info.canRequestAds()) {
                        initializeMobileAds(activity.applicationContext)
                    }
                    statusListener?.invoke()
                }
            },
            { error ->
                Log.w(TAG, "UMP consent update failed: ${error.message}")
                if (info.canRequestAds()) {
                    initializeMobileAds(activity.applicationContext)
                }
            }
        )
        if (info.canRequestAds()) {
            initializeMobileAds(activity.applicationContext)
        }
    }

    fun showPrivacyOptionsForm(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
            if (formError != null) {
                Log.w(TAG, "Privacy options form error: ${formError.message}")
            }
            statusListener?.invoke()
        }
    }

    private fun initializeMobileAds(context: Context) {
        if (adsInitialized.compareAndSet(false, true)) {
            MobileAds.initialize(context) {
                Log.i(TAG, "AdMob initialized")
                statusListener?.invoke()
            }
        }
    }

    /**
     * Attaches (or removes if Pro) an AdMob banner strictly inside Custos's own settings UI.
     */
    fun syncBannerInto(activity: Activity, container: ViewGroup) {
        if (isPro(activity)) {
            destroyBannerIn(container)
            container.visibility = View.GONE
            return
        }
        val canRequest = consentInformation?.canRequestAds() == true
        if (!canRequest || !adsInitialized.get()) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        if (container.childCount > 0 && container.getChildAt(0) is AdView) {
            return
        }
        container.removeAllViews()
        val adView = AdView(activity).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = BuildConfig.ADMOB_BANNER_UNIT_ID
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        container.addView(adView)
        adView.loadAd(AdRequest.Builder().build())
    }

    private fun destroyBannerIn(container: ViewGroup) {
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child is AdView) {
                runCatching { child.destroy() }
            }
        }
        container.removeAllViews()
    }
}
