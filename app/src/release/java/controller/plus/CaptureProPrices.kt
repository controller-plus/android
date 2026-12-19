package controller.plus

/** Store prices are the only prices in release builds. */
object CaptureProPrices {
  fun forCapture(enabled:Boolean):Map<ProPlan,PlanPrice> = emptyMap()
}
