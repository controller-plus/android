package controller.plus

import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.QueryPurchasesParams
import org.junit.Assert.assertThrows
import org.junit.Test

/** The real Billing builder, for both purchase types: the 1.13.1 resume crash cannot come back. */
class PurchasesQueryTest {
  @Test fun lifetimeQueryBuilds() {
    purchasesQuery(BillingClient.ProductType.INAPP)
  }

  @Test fun subscriptionQueryBuildsWithSuspendedSubscriptions() {
    purchasesQuery(BillingClient.ProductType.SUBS)
  }

  @Test fun billingStillRejectsTheOptionOnALifetimeQuery() {
    assertThrows(IllegalArgumentException::class.java) {
      QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).includeSuspendedSubscriptions(true).build()
    }
  }
}
