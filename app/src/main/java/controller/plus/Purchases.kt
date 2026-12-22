package controller.plus

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.*

/** Local cosmetics use Play ownership. Hosted resources always need independent server verification. */
/** One completed purchase: the plan, its price, and Google Play's order ID and purchase token. */
data class PurchaseReport(val product:String,val price:Double?,val currency:String?,val order:String?,val token:String)

class Purchases(private val activity:Activity) {
  companion object {
    const val PRODUCT_ID="pro.controller.plus"
    const val MONTHLY_ID="pro.controller.plus.monthly"
    const val ANNUAL_ID="pro.controller.plus.annual"
    /** A restore is not a new sale. Pending completions and purchases started here report once. */
    fun isNewPurchase(token:String,purchaseTime:Long,reported:Set<String>,pending:Set<String>,startedAt:Long)=
      token !in reported&&(token in pending||(startedAt>0&&purchaseTime>=startedAt-60_000))
  }
  private val ledger=activity.getSharedPreferences("purchases",Context.MODE_PRIVATE)
  private var local = LocalProAccess(
    if (ledger.contains("localLifetime")) ledger.getBoolean("localLifetime",false) else null,
    ProPlan.from(ledger.getString("localSubscription",null))?.takeIf { it.subscription },
    ledger.getLong("localSubscriptionChecked",0L)
  )
  var entitledProduct:String?=local.planAt(System.currentTimeMillis())?.productId;private set
  var entitled=entitledProduct!=null;private set
  // A subscriber may have renewed since our last Play check. Keep the saved finish
  // visible while checking, without treating a stale subscription as ownership.
  val checkingSavedLook get()=!entitled && (local.unresolved || local.subscription != null)
  var onProofChanged:(String)->Unit={}
  var products:Map<String,ProductDetails> = emptyMap();private set
  var proof:String?=null;private set
  val isSubscription get()=entitled && ProPlan.from(entitledProduct)?.subscription==true
  var onStatus:(String)->Unit={}
  var onChanged:()->Unit={}
  var onPurchased:(PurchaseReport)->Unit={}
  /** The random install ID given to Google Play with a purchase (null when usage data is off), so the
   *  store's later renewals and refunds can be counted with that install. */
  var accountId:()->String? = {null}
  private val inventory=ProPurchaseInventory()
  private val acknowledged=mutableSetOf<String>()
  private val acknowledging=mutableSetOf<String>()
  private var queryGeneration=0
  private var closed=false
  private val types=listOf(BillingClient.ProductType.INAPP,BillingClient.ProductType.SUBS)
  private val waiting=ArrayList<()->Unit>()
  private var connecting=false
  private val main=Handler(Looper.getMainLooper())
  private val billing=BillingClient.newBuilder(activity).setListener {result,purchases -> activity.runOnUiThread {
    if(closed)return@runOnUiThread
    if(result.responseCode==BillingClient.BillingResponseCode.OK&&purchases!=null) {
      // This is a delta, not an inventory. Preserve the other plan/type and ignore older queries.
      queryGeneration++;inventory.merge(purchases)
      applyPurchases(local.updated(purchases,System.currentTimeMillis()))
      onStatus(if(purchases.any(ProPurchaseRules::active))tr("Pro unlocked. Thank you!") else tr("Purchase pending."))
      refresh()
    } else if(result.responseCode!=BillingClient.BillingResponseCode.USER_CANCELED)
      onStatus(tr("The purchase could not be completed. Try again later."))
  } }.enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
    .enableAutoServiceReconnection().build()
  private val giveUp=Runnable {if(connecting){connecting=false;runWaiting()}}
  private fun runWaiting(){val calls=waiting.toList();waiting.clear();calls.forEach {it()}}
  fun connect(done:()->Unit={}) {
    if(closed)return
    if(billing.isReady){done();return}
    waiting.add(done)
    if(connecting)return
    connecting=true;main.postDelayed(giveUp,15_000)
    billing.startConnection(object:BillingClientStateListener {
      override fun onBillingSetupFinished(result:BillingResult){activity.runOnUiThread {
        if(closed)return@runOnUiThread
        main.removeCallbacks(giveUp);connecting=false
        if(result.responseCode==BillingClient.BillingResponseCode.OK)refresh()
        runWaiting()
      }}
      override fun onBillingServiceDisconnected(){activity.runOnUiThread {
        main.removeCallbacks(giveUp);connecting=false;if(!closed)runWaiting()
      }}
    })
  }
  /** ProductDetails requests contain one type each, as required by Play. */
  fun load(done:()->Unit) {connect {
    var remaining=types.size
    for(type in types) {
      val request=QueryProductDetailsParams.newBuilder().setProductList(ProPlan.entries.filter {it.productType==type}.map {
        QueryProductDetailsParams.Product.newBuilder().setProductId(it.productId).setProductType(type).build()
      }).build()
      billing.queryProductDetailsAsync(request) {result,response -> activity.runOnUiThread {
        if(closed)return@runOnUiThread
        if(result.responseCode==BillingClient.BillingResponseCode.OK) {
          products=products.filterValues {it.productType!=type}+response.productDetailsList
            .filter {ProPlan.from(it.productId)?.productType==type}.associateBy {it.productId}
        }
        remaining--;if(remaining==0)done()
      }}
    }
  }}
  fun sync(){if(billing.isReady)refresh()else connect()}
  /** Apply the two query results together, retaining a type's last answer when that query fails. */
  fun refresh(done:(Boolean?)->Unit={}) {
    if(!billing.isReady||closed){done(null);return}
    val generation=++queryGeneration
    val answers=mutableMapOf<String,List<Purchase>>()
    var remaining=types.size
    for(type in types) {
      val request=purchasesQuery(type)
      billing.queryPurchasesAsync(request) {result,purchases -> activity.runOnUiThread {
        if(closed)return@runOnUiThread
        if(result.responseCode==BillingClient.BillingResponseCode.OK)answers[type]=purchases
        remaining--
        if(remaining==0) {
          if(generation!=queryGeneration){done(null);return@runOnUiThread}
          answers.forEach { (t,p) -> inventory.replace(t,p) }
          applyPurchases(local.refreshed(answers,System.currentTimeMillis()))
          done(if(answers.size==types.size)entitled else null)
        }
      }}
    }
  }
  private fun updateProof() {
    val next=ProPurchaseRules.proof(ProPurchaseRules.best(inventory.all),acknowledged)
    if(proof==next)return
    proof=next
    if(next!=null)onProofChanged(next)
  }
  private fun applyPurchases(access:LocalProAccess) {
    val oldPlan=entitledProduct
    val wasChecking=checkingSavedLook
    if(local!=access) {
      val editor=ledger.edit()
      access.lifetime?.let { editor.putBoolean("localLifetime",it) }
      editor.putString("localSubscription",access.subscription?.productId)
        .putLong("localSubscriptionChecked",access.checkedAt).apply()
      local=access
    }
    entitledProduct=local.planAt(System.currentTimeMillis())?.productId
    entitled=entitledProduct!=null
    val all=inventory.all
    val pending=all.filter {it.purchaseState==Purchase.PurchaseState.PENDING}.map {it.purchaseToken}
    if(pending.isNotEmpty())ledger.edit().putStringSet("pending",pendingTokens()+pending).apply()
    updateProof()
    // Even if lifetime wins, acknowledge and record every newly purchased plan.
    for(p in all.filter(ProPurchaseRules::active)) {
      record(p)
      if(!p.isAcknowledged && p.purchaseToken !in acknowledged && acknowledging.add(p.purchaseToken)) {
        billing.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) {result -> activity.runOnUiThread {
          acknowledging.remove(p.purchaseToken)
          if(closed)return@runOnUiThread
          if(result.responseCode==BillingClient.BillingResponseCode.OK) {
            acknowledged.add(p.purchaseToken)
            updateProof()
          } else onStatus(tr("Purchase saved. Store acknowledgement will retry on restore."))
        }}
      }
    }
    if(oldPlan!=entitledProduct || wasChecking!=checkingSavedLook)onChanged()
  }
  private fun reportedTokens():Set<String> = ledger.getStringSet("reported",null)?.toSet() ?: emptySet()
  private fun pendingTokens():Set<String> = ledger.getStringSet("pending",null)?.toSet() ?: emptySet()
  private fun record(p:Purchase) {
    val plan=ProPurchaseRules.plan(p) ?: return
    val token=p.purchaseToken
    if(!isNewPurchase(token,p.purchaseTime,reportedTokens(),pendingTokens(),ledger.getLong("startedAt",0L)))return
    ledger.edit().putStringSet("reported",reportedTokens()+token).putStringSet("pending",pendingTokens()-token).apply()
    val send={val price=price(plan);onPurchased(PurchaseReport(plan.productId,price?.micros?.div(1e6),price?.currency,p.orderId,token))}
    if(products[plan.productId]!=null)send()else load {send()}
  }
  private data class Offer(val token:String?,val price:PlanPrice)
  /** Use the configured base plan (no trial/intro offer) so card, renewal terms and purchase agree. */
  private fun offer(plan:ProPlan):Offer? {
    val p=products[plan.productId] ?: return null
    if(plan.subscription) {
      val offer=p.subscriptionOfferDetails?.firstOrNull {it.basePlanId==plan.optionId&&it.offerId.isNullOrEmpty()} ?: return null
      val phase=offer.pricingPhases.pricingPhaseList.lastOrNull {it.recurrenceMode==ProductDetails.RecurrenceMode.INFINITE_RECURRING} ?: return null
      return Offer(offer.offerToken,PlanPrice(phase.formattedPrice,phase.billingPeriod,phase.priceAmountMicros,phase.priceCurrencyCode))
    }
    val offer=(p.oneTimePurchaseOfferDetailsList ?: listOfNotNull(p.oneTimePurchaseOfferDetails))
      .firstOrNull {it.purchaseOptionId==plan.optionId&&it.offerId.isNullOrEmpty()} ?: return null
    return Offer(offer.offerToken,PlanPrice(offer.formattedPrice,null,offer.priceAmountMicros,offer.priceCurrencyCode))
  }
  fun price(plan:ProPlan):PlanPrice? = offer(plan)?.price
  fun buy(plan:ProPlan=ProPlan.MONTHLY) {
    val p=products[plan.productId];val offer=offer(plan)
    if(p==null||offer==null){onStatus(tr("This Pro plan is not available yet. Try again later."));return}
    val parameters=BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(p)
    offer.token?.let {parameters.setOfferToken(it)}
    ledger.edit().putLong("startedAt",System.currentTimeMillis()).apply()
    val flow=BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(parameters.build()))
    accountId()?.let {flow.setObfuscatedAccountId(it)}
    val result=billing.launchBillingFlow(activity,flow.build())
    if(result.responseCode!=BillingClient.BillingResponseCode.OK)onStatus(tr("The purchase screen could not be opened."))
  }
  /** true = owned, false = no purchase, null = the complete inventory could not be read. */
  fun restore(done:(Boolean?)->Unit){connect {refresh(done)}}
  fun close(){closed=true;queryGeneration++;waiting.clear();main.removeCallbacks(giveUp);billing.endConnection()}
}

/**
 * The query for one purchase type. Suspended subscriptions are asked for only on the subscription
 * query: Billing 8.3.0 throws "includeSuspendedSubscriptions is only supported for subscription
 * purchases" for a lifetime (INAPP) query, which crashed 1.13.1 on every resume (12 Nov 2026).
 */
internal fun purchasesQuery(type:String):QueryPurchasesParams =
  QueryPurchasesParams.newBuilder().setProductType(type)
    .apply { if(type==BillingClient.ProductType.SUBS)includeSuspendedSubscriptions(true) }
    .build()

