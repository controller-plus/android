package controller.plus

/** Offline screenshots only. These prices are never used to launch a billing flow. */
object CaptureProPrices {
  fun forCapture(enabled:Boolean):Map<ProPlan,PlanPrice> = if(!enabled)emptyMap() else mapOf(
    ProPlan.MONTHLY to PlanPrice("$1.99","P1M",1_990_000,"USD"),
    ProPlan.YEARLY to PlanPrice("$14.99","P1Y",14_990_000,"USD"),
    ProPlan.LIFETIME to PlanPrice("$39.99",null,39_990_000,"USD"),
  )
}
