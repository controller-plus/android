package controller.plus

import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.Purchase
import org.json.JSONObject
import java.math.BigDecimal
import java.util.Locale

enum class ProPlan(val productId:String,val title:String,val productType:String,val optionId:String) {
  MONTHLY("pro.controller.plus.monthly","Monthly",BillingClient.ProductType.SUBS,"monthly"),
  YEARLY("pro.controller.plus.annual","Yearly",BillingClient.ProductType.SUBS,"yearly"),
  LIFETIME("pro.controller.plus","Lifetime",BillingClient.ProductType.INAPP,"lifetime");
  val subscription get() = this != LIFETIME
  companion object { fun from(productId:String?) = entries.firstOrNull {it.productId==productId} }
}

/** Display strings are supplied by Play; only the period's English label is local. */
data class PlanPrice(val formattedPrice:String,val billingPeriod:String?,val micros:Long,val currency:String) {
  fun text(short:Boolean=false):String {
    if(billingPeriod.isNullOrEmpty())return formattedPrice
    // Play's own price; the period in the app's words. A period Play does not use for these
    // plans keeps its English unit.
    return when(billingPeriod) {
      "P1M" -> if(short)tr("{0}/mo",formattedPrice) else tr("{0} / month",formattedPrice)
      "P1Y" -> if(short)tr("{0}/yr",formattedPrice) else tr("{0} / year",formattedPrice)
      "P1W","P7D" -> if(short)tr("{0}/wk",formattedPrice) else tr("{0} / week",formattedPrice)
      "P1D" -> if(short)tr("{0}/day",formattedPrice) else tr("{0} / day",formattedPrice)
      else -> formattedPrice+(if(short)"/" else " / ")+BillingPeriod.unit(billingPeriod,short)
    }
  }
}

object ProPlanText {
  const val TERMS_URL="https://controller.plus/terms"
  const val PRIVACY_URL="https://controller.plus/privacy"
  /** The line under the controller: thanks when Pro is active, the held look's choice, or the free offer. */
  fun summary(entitled:Boolean,preview:ControllerLook?) = when {
    entitled -> tr("You have Pro. Thank you!")
    preview?.needsPro==true -> tr("Get Pro to keep this look. Closing brings back your previous look.")
    else -> tr("Play for free. Pro adds custom looks, sounds and effects.")
  }
  fun button(price:PlanPrice?) = tr("★ GET PRO")+(price?.let {" · "+L10n.upper(it.text())} ?: "")
  fun terms(plan:ProPlan,price:PlanPrice?) = when {
    price==null -> tr("Connecting to Google Play…")
    !plan.subscription -> tr("One payment. Pro is yours for good on this Google account.")
    else -> tr("Renews automatically at {0} until you cancel. Cancel anytime in Google Play › Payments & subscriptions.",price.text())
  }
  /** A plan's name as the player reads it ([ProPlan.title] stays English for reports). */
  fun title(plan:ProPlan) = when(plan) { ProPlan.MONTHLY -> tr("Monthly"); ProPlan.YEARLY -> tr("Yearly"); ProPlan.LIFETIME -> tr("Lifetime") }
  fun planTitle(plan:ProPlan) = when(plan) { ProPlan.MONTHLY -> tr("Monthly plan"); ProPlan.YEARLY -> tr("Yearly plan"); ProPlan.LIFETIME -> tr("Lifetime plan") }
  fun saving(monthly:PlanPrice?,yearly:PlanPrice?):String? {
    if(monthly==null||yearly==null||monthly.currency!=yearly.currency||monthly.micros<=0||yearly.micros<=0)return null
    // Do not invent a saving if Play changes the billing periods or currency.
    if(monthly.billingPeriod!="P1M"||yearly.billingPeriod !in listOf("P1Y","P12M"))return null
    val annual=BigDecimal.valueOf(monthly.micros).multiply(BigDecimal(12))
    val percent=BigDecimal.ONE.subtract(BigDecimal.valueOf(yearly.micros).divide(annual,12,java.math.RoundingMode.HALF_UP)).multiply(BigDecimal(100)).toInt()
    return if(percent>=5)tr("SAVE {0}%",percent) else null
  }
  fun note(plan:ProPlan,prices:Map<ProPlan,PlanPrice>) = when(plan) {
    ProPlan.YEARLY -> saving(prices[ProPlan.MONTHLY],prices[ProPlan.YEARLY])
    ProPlan.LIFETIME -> tr("ONCE")
    else -> null
  }
  fun manageUrl(productId:String?):String? = ProPlan.from(productId)?.takeIf {it.subscription}?.let {
    "https://play.google.com/store/account/subscriptions?sku=${it.productId}&package=controller.plus"
  }
}

/** Queries return current ownership, including a cancelled subscription until it expires. */
object ProPurchaseRules {
  fun plan(p:Purchase) = ProPlan.entries.firstOrNull {it.productId in p.products}
  fun active(p:Purchase) = plan(p)!=null && p.purchaseState==Purchase.PurchaseState.PURCHASED && !p.isSuspended
  fun best(purchases:Collection<Purchase>):Purchase? = purchases.filter(::active)
    .sortedWith(compareByDescending<Purchase> {plan(it)==ProPlan.LIFETIME}.thenByDescending {it.purchaseTime}).firstOrNull()
  /** Token and product for servers that ask Google, plus Google's signed purchase (its JSON exactly as
   *  signed, and the signature) so a server can check it offline at once. */
  fun proof(p:Purchase?,acknowledged:Set<String> = emptySet()):String? {
    if(p==null||!active(p)||(!p.isAcknowledged&&p.purchaseToken !in acknowledged))return null
    return JSONObject().put("provider","google").put("purchaseToken",p.purchaseToken)
      .put("productId",plan(p)!!.productId).put("purchaseJson",p.originalJson).put("signature",p.signature).toString()
  }
}

/** Keep the two product types separate: a subscription callback must never erase a lifetime. */
class ProPurchaseInventory {
  private val byType=mutableMapOf<String,List<Purchase>>()
  val all get() = byType.values.flatten().distinctBy {it.purchaseToken}
  fun replace(type:String,purchases:List<Purchase>) {
    byType[type]=purchases.filter {ProPurchaseRules.plan(it)?.productType==type}
  }
  fun merge(updates:List<Purchase>) {
    for(p in updates) {
      val type=ProPurchaseRules.plan(p)?.productType ?: continue
      byType[type]=(byType[type].orEmpty().filter {it.purchaseToken!=p.purchaseToken}+p)
    }
  }
}

/**
 * A cold launch needs the previous store decision before Play connects. Remember only the
 * plan and when Play last confirmed a subscription. No receipts, tokens or prices here.
 * An unanswered query is different from one that positively reported no purchase.
 */
internal data class LocalProAccess(
  val lifetime: Boolean? = null,
  val subscription: ProPlan? = null,
  val checkedAt: Long = 0L
) {
  fun planAt(now: Long): ProPlan? = when {
    lifetime == true -> ProPlan.LIFETIME
    checkedAt <= 0 || now < checkedAt || now - checkedAt >= SUBSCRIPTION_WINDOW -> null
    else -> subscription?.takeIf { it.subscription }
  }

  // During migration, keep an already saved look on screen until Play answers both queries.
  // This does not unlock the Pro menu or allow another paid look to be saved.
  val unresolved get() = lifetime == null || checkedAt == 0L

  fun refreshed(answers: Map<String, List<Purchase>>, now: Long): LocalProAccess {
    var result = this
    for ((type, purchases) in answers) {
      val owned = ProPurchaseRules.best(purchases.filter { ProPurchaseRules.plan(it)?.productType == type })
      when (type) {
        BillingClient.ProductType.INAPP -> result = result.copy(lifetime = owned != null)
        BillingClient.ProductType.SUBS -> result = result.copy(subscription = owned?.let(ProPurchaseRules::plan), checkedAt = now)
      }
    }
    return result
  }

  // A purchase notification only reports the affected purchases. A pending change cannot
  // undo ownership of another plan or renew the offline window.
  fun updated(changes: List<Purchase>, now: Long): LocalProAccess {
    val active = changes.filter(ProPurchaseRules::active)
    val answer = active.groupBy { ProPurchaseRules.plan(it)!!.productType }
    val result = refreshed(answer, now)
    if (BillingClient.ProductType.SUBS !in answer && subscription != null &&
        changes.any { it.isSuspended && ProPurchaseRules.plan(it) == subscription }) {
      return result.copy(subscription = null, checkedAt = now)
    }
    return result
  }

  companion object {
    // Play's client purchase has no renewal end date. A failed check never extends this limit.
    const val SUBSCRIPTION_WINDOW = 7L * 24 * 60 * 60 * 1000
  }
}
