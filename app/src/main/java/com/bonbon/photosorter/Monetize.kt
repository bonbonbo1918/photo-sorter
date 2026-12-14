package com.bonbon.photosorter

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback

/**
 * 수익화 설정
 *
 * - 다시 뽑기: 하루 FREE_REROLLS 번은 무료, 그 뒤로는 광고(애드몹 보상형 광고)를 보면 한 번 더
 * - 2달러 한 번 결제(PRODUCT_ID)하면 광고 없이 평생 무제한
 *
 * ▶ 정식 출시할 때 바꿀 곳
 *   1. USE_TEST_ADS = false
 *   2. REAL_REWARDED_ID 에 애드몹에서 만든 보상형 광고 단위 ID 넣기
 *   3. AndroidManifest.xml 의 APPLICATION_ID 를 애드몹 앱 ID로 바꾸기
 *   4. 플레이 콘솔 > 인앱 상품에 PRODUCT_ID 와 같은 ID로 2달러 상품 만들기
 */
object Monetize {
    /** true면 테스트 광고만 나와요(수익 없음). 출시할 때 false로 */
    const val USE_TEST_ADS = true

    /** 하루에 무료로 다시 뽑을 수 있는 횟수 */
    const val FREE_REROLLS = 1

    /** 플레이 콘솔 인앱 상품 ID (2달러, 한 번만 구매) */
    const val PRODUCT_ID = "unlimited_reroll"

    private const val TEST_REWARDED_ID = "ca-app-pub-3940256099942544/5224354917"
    private const val REAL_REWARDED_ID = "ca-app-pub-0000000000000000/0000000000" // TODO 애드몹 광고 단위 ID

    private val rewardedId get() = if (USE_TEST_ADS) TEST_REWARDED_ID else REAL_REWARDED_ID

    /** 무제한 구매 여부 */
    var premium by mutableStateOf(false)
        private set

    /** 플레이스토어에 표시되는 실제 가격 (예: ₩2,900). 못 불러오면 null */
    var price by mutableStateOf<String?>(null)
        private set

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var started = false

    private var ad: RewardedAd? = null
    private var adLoading = false

    private var billing: BillingClient? = null
    private var product: ProductDetails? = null

    fun init(ctx: Context) {
        if (started) return
        started = true
        app = ctx.applicationContext
        premium = prefs().getBoolean("premium", false)
        runCatching { MobileAds.initialize(app) { loadAd() } }
        connectBilling()
    }

    private fun prefs() = app.getSharedPreferences("store", Context.MODE_PRIVATE)

    private fun savePremium(v: Boolean) {
        main.post {
            premium = v
            prefs().edit().putBoolean("premium", v).apply()
        }
    }

    private fun toast(msg: String) = main.post { Toast.makeText(app, msg, Toast.LENGTH_LONG).show() }

    // ───────────── 광고 ─────────────

    private fun loadAd() {
        if (premium || ad != null || adLoading) return
        adLoading = true
        RewardedAd.load(app, rewardedId, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(loaded: RewardedAd) {
                ad = loaded
                adLoading = false
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                ad = null
                adLoading = false
            }
        })
    }

    /**
     * 광고를 보여주고, 끝까지 보면 onReward 실행.
     * 광고를 아직 못 불러왔으면(인터넷 문제 등) onUnavailable 실행.
     */
    fun showAd(activity: Activity, onReward: () -> Unit, onUnavailable: () -> Unit) {
        val current = ad
        if (current == null) {
            loadAd()
            onUnavailable()
            return
        }
        ad = null
        var earned = false
        current.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                if (earned) onReward()
                loadAd()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                loadAd()
                onUnavailable()
            }
        }
        current.show(activity) { earned = true }
    }

    // ───────────── 결제 ─────────────

    private fun connectBilling() {
        val client = BillingClient.newBuilder(app)
            .setListener { result, purchases -> onPurchases(result, purchases) }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build()
        billing = client
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode != BillingClient.BillingResponseCode.OK) return
                loadProduct()
                refreshPurchases()
            }

            override fun onBillingServiceDisconnected() {}
        })
    }

    private fun loadProduct() {
        val client = billing ?: return
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            ).build()
        client.queryProductDetailsAsync(params) { result, list ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryProductDetailsAsync
            val pd = list.firstOrNull { it.productId == PRODUCT_ID } ?: return@queryProductDetailsAsync
            product = pd
            val p = pd.oneTimePurchaseOfferDetails?.formattedPrice
            main.post { price = p }
        }
    }

    /** 이미 산 적이 있는지 확인 (앱을 다시 설치해도 무제한이 복원돼요) */
    fun refreshPurchases() {
        val client = billing ?: return
        if (!client.isReady) return
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { result, purchases ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryPurchasesAsync
            val owned = purchases.firstOrNull {
                PRODUCT_ID in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED
            }
            if (owned != null) handle(owned, announce = false) else savePremium(false)
        }
    }

    /** 2달러 무제한 구매 화면 띄우기 */
    fun buy(activity: Activity) {
        val client = billing
        val pd = product
        if (client == null || !client.isReady || pd == null) {
            toast("결제는 플레이스토어에서 받은 앱에서만 할 수 있어요.")
            if (client != null && client.isReady) loadProduct()
            return
        }
        val flow = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pd).build())
            ).build()
        client.launchBillingFlow(activity, flow)
    }

    private fun onPurchases(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK ->
                purchases.orEmpty().filter { PRODUCT_ID in it.products }.forEach { handle(it, announce = true) }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> refreshPurchases()
            BillingClient.BillingResponseCode.USER_CANCELED -> {}
            else -> toast("결제를 마치지 못했어요. 잠시 뒤에 다시 해 주세요.")
        }
    }

    private fun handle(p: Purchase, announce: Boolean) {
        when (p.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> {
                savePremium(true)
                if (announce) toast("고마워요! 이제 광고 없이 무제한으로 다시 뽑을 수 있어요 🎉")
                if (!p.isAcknowledged) {
                    val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()
                    billing?.acknowledgePurchase(params) {}
                }
            }
            Purchase.PurchaseState.PENDING ->
                if (announce) toast("결제가 처리 중이에요. 완료되면 무제한이 켜져요.")
            else -> {}
        }
    }
}

/** Compose 안의 Context에서 Activity 꺼내기 */
fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
