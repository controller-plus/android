package controller.plus

import com.android.billingclient.api.Purchase
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProPlansTest {
  private fun purchase(plan:ProPlan,token:String=plan.productId,ack:Boolean=true,pending:Boolean=false,suspended:Boolean=false,renewing:Boolean=true,time:Long=1000) =
    Purchase(JSONObject().put("productId",plan.productId).put("purchaseToken",token).put("purchaseTime",time)
      .put("acknowledged",ack).put("purchaseState",if(pending)4 else 0).put("suspended",suspended).put("autoRenewing",renewing).toString(),"test-signature")
  private val prices=mapOf(
    ProPlan.MONTHLY to PlanPrice("$1.99","P1M",1_990_000,"USD"),
    ProPlan.YEARLY to PlanPrice("$14.99","P1Y",14_990_000,"USD"),
    ProPlan.LIFETIME to PlanPrice("$39.99",null,39_990_000,"USD"))
  @Test fun coldAccessSurvivesAStoreOutageWithoutExtendingTheOfflineWindow() {
    val start = 1_000_000_000L
    for (plan in listOf(ProPlan.MONTHLY, ProPlan.YEARLY)) {
      val local = LocalProAccess().refreshed(mapOf("subs" to listOf(purchase(plan))), start)
      val missed = local.refreshed(mapOf("inapp" to emptyList()), start + 100)
      assertEquals(plan, missed.planAt(start + 101))
      assertEquals(missed, missed.refreshed(emptyMap(), start + 200))
      assertEquals(start, missed.checkedAt)
      assertNull(missed.planAt(start - 1))
      assertNull(missed.planAt(start + LocalProAccess.SUBSCRIPTION_WINDOW))
      assertFalse(missed.unresolved)
    }
  }
  @Test fun partialInventoryNeverRemovesTheOtherPlanAndConfirmedAbsenceWins() {
    val now = 123_456_789L
    val both = LocalProAccess().refreshed(mapOf(
      "subs" to listOf(purchase(ProPlan.YEARLY)),
      "inapp" to listOf(purchase(ProPlan.LIFETIME))), now)
    assertEquals(ProPlan.LIFETIME, both.planAt(now + 2 * LocalProAccess.SUBSCRIPTION_WINDOW))
    assertEquals(ProPlan.LIFETIME, both.refreshed(mapOf("subs" to emptyList()), now).planAt(now))
    val sub = both.refreshed(mapOf("inapp" to emptyList()), now)
    assertEquals(ProPlan.YEARLY, sub.planAt(now))
    assertNull(sub.refreshed(mapOf("subs" to emptyList()), now).planAt(now))
    assertNull(sub.refreshed(mapOf("subs" to listOf(purchase(ProPlan.YEARLY, suspended=true))), now).planAt(now))
    assertNull(sub.updated(listOf(purchase(ProPlan.YEARLY, suspended=true)), now).planAt(now))
  }
  @Test fun pendingOrUnrelatedUpdatesNeverCacheAPlanOrResetAValidOne() {
    val now = 123_456_789L
    val legacy = LocalProAccess()
    val pending = purchase(ProPlan.MONTHLY, pending=true)
    assertNull(legacy.updated(listOf(pending),now).planAt(now))
    assertNull(legacy.refreshed(mapOf("inapp" to listOf(purchase(ProPlan.MONTHLY))),now).planAt(now))
    val yearly = legacy.updated(listOf(purchase(ProPlan.YEARLY)),now)
    assertEquals(yearly, yearly.updated(listOf(pending),now+100))
    assertEquals(ProPlan.YEARLY,yearly.planAt(now))
    assertEquals(ProPlan.LIFETIME,yearly.updated(listOf(purchase(ProPlan.LIFETIME)),now).planAt(now))
  }
  @Test fun onlyACompleteNegativeInventoryEndsAnUncachedUpgrade() {
    val partial = LocalProAccess().refreshed(mapOf("inapp" to emptyList()), 1000)
    assertTrue(partial.unresolved)
    assertNull(partial.planAt(1000))
    val complete = partial.refreshed(mapOf("subs" to emptyList()), 1001)
    assertFalse(complete.unresolved)
    assertNull(complete.planAt(1001))
  }
  @Test fun queriesUseTheThreeConfiguredProductsAndOptions() {
    assertEquals(listOf(Purchases.MONTHLY_ID,Purchases.ANNUAL_ID,Purchases.PRODUCT_ID),ProPlan.entries.map {it.productId})
    assertEquals(listOf("subs","subs","inapp"),ProPlan.entries.map {it.productType})
    assertEquals(listOf("monthly","yearly","lifetime"),ProPlan.entries.map {it.optionId})
  }
  @Test fun everyPurchasedUnsuspendedPlanGrantsProAndHasAProductProof() {
    for(plan in ProPlan.entries) {
      val p=purchase(plan);assertTrue(ProPurchaseRules.active(p));assertSame(p,ProPurchaseRules.best(listOf(p)))
      val proof=JSONObject(ProPurchaseRules.proof(p)!!)
      assertEquals(setOf("provider","purchaseToken","productId","purchaseJson","signature"),proof.keys().asSequence().toSet())
      assertEquals("google",proof.getString("provider"));assertEquals(p.purchaseToken,proof.getString("purchaseToken"));assertEquals(plan.productId,proof.getString("productId"))
    }
  }
  /** The server checks Google's signature over the purchase JSON offline, so both travel exactly as Play gave them. */
  @Test fun proofCarriesGooglesSignedPurchaseForLifetimeAndSubscriptions() {
    // Realistic sizes: a ~200-character token, a 2048-bit RSA signature (344 base64 characters) and Play's full JSON.
    val token="test-"+"t".repeat(200);val signature="S".repeat(342)+"=="
    fun signed(plan:ProPlan,ack:Boolean=true,pending:Boolean=false)=Purchase(JSONObject().put("orderId","GPA.0000-0000-0000-00000")
      .put("packageName","controller.plus").put("productId",plan.productId).put("purchaseTime",1_762_900_000_000L)
      .put("purchaseState",if(pending)4 else 0).put("purchaseToken",token).put("obfuscatedAccountId","a".repeat(32))
      .put("quantity",1).put("autoRenewing",plan.subscription).put("acknowledged",ack).toString(),signature)
    for(plan in listOf(ProPlan.LIFETIME,ProPlan.MONTHLY,ProPlan.YEARLY)) {
      val p=signed(plan);val text=ProPurchaseRules.proof(p)!!;val proof=JSONObject(text)
      assertEquals(setOf("provider","purchaseToken","productId","purchaseJson","signature"),proof.keys().asSequence().toSet())
      assertEquals("google",proof.getString("provider"));assertEquals(token,proof.getString("purchaseToken"));assertEquals(plan.productId,proof.getString("productId"))
      assertEquals("The signed JSON must arrive byte for byte",p.originalJson,proof.getString("purchaseJson"))
      assertEquals(signature,proof.getString("signature"))
      assertTrue("The relay takes at most 12,000 bytes",text.toByteArray().size<=12000)
      // Acknowledged here after the query: the proof still carries Play's original signed JSON.
      val late=signed(plan,ack=false)
      assertEquals(late.originalJson,JSONObject(ProPurchaseRules.proof(late,setOf(token))!!).getString("purchaseJson"))
    }
    for(plan in ProPlan.entries) {
      assertNull("Pending purchases prove nothing",ProPurchaseRules.proof(signed(plan,pending=true),setOf(token)))
      assertNull("Unacknowledged purchases prove nothing",ProPurchaseRules.proof(signed(plan,ack=false)))
    }
  }
  @Test fun pendingAndSuspendedNeverGrantOrProvePro() {
    for(plan in ProPlan.entries)for(p in listOf(purchase(plan,pending=true),purchase(plan,suspended=true))) {
      assertFalse(ProPurchaseRules.active(p));assertNull(ProPurchaseRules.best(listOf(p)));assertNull(ProPurchaseRules.proof(p,setOf(p.purchaseToken)))
    }
    assertNull(ProPurchaseRules.best(emptyList()));assertNull(ProPurchaseRules.proof(null))
    val unrelated=Purchase("{\"productId\":\"other\",\"purchaseToken\":\"test-other\",\"purchaseState\":0}","")
    assertFalse(ProPurchaseRules.active(unrelated));assertNull(ProPurchaseRules.proof(unrelated))
  }
  @Test fun acknowledgementIsRequiredForEveryProof() {
    for(plan in ProPlan.entries) {
      val p=purchase(plan,ack=false);assertTrue(ProPurchaseRules.active(p));assertNull(ProPurchaseRules.proof(p))
      assertNotNull(ProPurchaseRules.proof(p,setOf(p.purchaseToken)));assertNull(ProPurchaseRules.proof(p,setOf("different-test-token")))
    }
  }
  @Test fun lifetimeWinsOverNewerSubscriptionsAndQueryOrder() {
    val life=purchase(ProPlan.LIFETIME,time=1);val month=purchase(ProPlan.MONTHLY,time=2000);val year=purchase(ProPlan.YEARLY,time=3000)
    assertSame(life,ProPurchaseRules.best(listOf(month,life,year)));assertSame(life,ProPurchaseRules.best(listOf(life,year,month)))
    assertSame(year,ProPurchaseRules.best(listOf(month,year)))
  }
  @Test fun cancelledSubscriptionRemainsProUntilAbsentOrSuspended() {
    val p=purchase(ProPlan.MONTHLY,renewing=false);assertTrue(ProPurchaseRules.active(p))
    val inv=ProPurchaseInventory();inv.replace("subs",listOf(p));assertSame(p,ProPurchaseRules.best(inv.all))
    inv.replace("subs",emptyList());assertNull(ProPurchaseRules.best(inv.all))
  }
  @Test fun queryAndPurchaseDeltasCannotDiscardOtherPlans() {
    val inv=ProPurchaseInventory();val life=purchase(ProPlan.LIFETIME);val sub=purchase(ProPlan.MONTHLY)
    inv.replace("inapp",listOf(life));inv.replace("subs",listOf(sub));assertEquals(2,inv.all.size);assertSame(life,ProPurchaseRules.best(inv.all))
    inv.merge(listOf(purchase(ProPlan.MONTHLY,suspended=true)));assertSame(life,ProPurchaseRules.best(inv.all))
    inv.replace("subs",emptyList());assertSame(life,ProPurchaseRules.best(inv.all))
    inv.merge(listOf(sub));inv.replace("inapp",emptyList());assertSame(sub,ProPurchaseRules.best(inv.all))
  }
  @Test fun newPendingCompletionsReportOnceForEveryPlanButRestoresNeverDo() {
    for(plan in ProPlan.entries) {
      val token="test-${plan.name}";val now=100_000L
      assertTrue(Purchases.isNewPurchase(token,now+5,emptySet(),emptySet(),now));assertTrue(Purchases.isNewPurchase(token,1,emptySet(),setOf(token),0))
      assertFalse(Purchases.isNewPurchase(token,now+5,setOf(token),setOf(token),now));assertFalse(Purchases.isNewPurchase(token,1,emptySet(),emptySet(),0))
    }
  }
  @Test fun cardsAndButtonsUseStorePricesAndPeriods() {
    assertEquals(listOf("Monthly","Yearly","Lifetime"),ProPlan.entries.map {it.title})
    assertEquals(listOf("$1.99/mo","$14.99/yr","$39.99"),ProPlan.entries.map {prices[it]!!.text(true)})
    assertEquals("★ GET PRO · $1.99 / MONTH",ProPlanText.button(prices[ProPlan.MONTHLY]));assertEquals("★ GET PRO · $14.99 / YEAR",ProPlanText.button(prices[ProPlan.YEARLY]))
    assertEquals("★ GET PRO · $39.99",ProPlanText.button(prices[ProPlan.LIFETIME]));assertEquals("★ GET PRO",ProPlanText.button(null))
    assertEquals("€8,49 / 3 months",PlanPrice("€8,49","P3M",8_490_000,"EUR").text())
    assertEquals("￥300/wk",PlanPrice("￥300","P7D",300_000_000,"JPY").text(true))
    assertEquals("£10 / billing period",PlanPrice("£10","unknown",10_000_000,"GBP").text())
  }
  @Test fun renewalTermsNameChosenPriceAndPlayCancellationRoute() {
    assertEquals("Renews automatically at $1.99 / month until you cancel. Cancel anytime in Google Play › Payments & subscriptions.",ProPlanText.terms(ProPlan.MONTHLY,prices[ProPlan.MONTHLY]))
    assertTrue(ProPlanText.terms(ProPlan.YEARLY,prices[ProPlan.YEARLY]).contains("$14.99 / year"))
    assertEquals("One payment. Pro is yours for good on this Google account.",ProPlanText.terms(ProPlan.LIFETIME,prices[ProPlan.LIFETIME]))
    assertEquals("Connecting to Google Play…",ProPlanText.terms(ProPlan.MONTHLY,null))
  }
  @Test fun savingsAreFlooredFromComparableStorePrices() {
    assertEquals("SAVE 37%",ProPlanText.note(ProPlan.YEARLY,prices));assertEquals("ONCE",ProPlanText.note(ProPlan.LIFETIME,prices))
    val m=prices.getValue(ProPlan.MONTHLY);val y=prices.getValue(ProPlan.YEARLY)
    assertEquals("SAVE 50%",ProPlanText.saving(m,y.copy(micros=11_940_000)))
    for(other in listOf(y.copy(currency="EUR"),y.copy(billingPeriod="P6M"),y.copy(micros=30_000_000),y.copy(micros=23_000_000),y.copy(micros=0)))assertNull(ProPlanText.saving(m,other))
    assertNull(ProPlanText.saving(null,y));assertNull(ProPlanText.saving(m.copy(micros=0),y))
  }
  @Test fun manageOnlyLinksTheOwnedSubscriptionAndReleasePackage() {
    for(plan in listOf(ProPlan.MONTHLY,ProPlan.YEARLY))assertEquals("https://play.google.com/store/account/subscriptions?sku=${plan.productId}&package=controller.plus",ProPlanText.manageUrl(plan.productId))
    assertNull(ProPlanText.manageUrl(ProPlan.LIFETIME.productId));assertNull(ProPlanText.manageUrl(null));assertNull(ProPlanText.manageUrl("other"))
    assertEquals("https://controller.plus/terms",ProPlanText.TERMS_URL);assertEquals("https://controller.plus/privacy",ProPlanText.PRIVACY_URL)
  }
}
