package controller.plus

import org.junit.Assert.*
import org.junit.Test

/** docs/usage-data-builds.md: self-built copies report nothing unless their builder names an endpoint. */
class UsageBuildTest {
  private val official = "https://controller.plus/api/events"

  @Test fun aSelfBuiltCopyHasNoEndpoint() {
    assertNull(UsageBuild.endpoint(optionSet = false, option = "", official = ""))
  }

  @Test fun aFirstPartyReleaseUsesTheOfficialEndpoint() {
    assertEquals(official, UsageBuild.endpoint(optionSet = false, option = "", official = official))
  }

  @Test fun anEmptyAnalyticsUrlStillTurnsSendingOff() {
    assertNull(UsageBuild.endpoint(optionSet = true, option = "", official = official))
    assertNull(UsageBuild.endpoint(optionSet = true, option = "  ", official = official))
  }

  @Test fun aCustomEndpointWorksInAnyBuild() {
    assertEquals("http://127.0.0.1:8787/api/events", UsageBuild.endpoint(optionSet = true, option = "http://127.0.0.1:8787/api/events", official = ""))
  }

  @Test fun anUnusableEndpointMeansNone() {
    for (bad in listOf("ftp://x/y", "events", "https://")) assertNull(bad, UsageBuild.endpoint(optionSet = true, option = bad, official = ""))
  }

  @Test fun thisTestBuildWasNotGivenTheOfficialAddress() {
    // Unit tests build the debug variant, which never compiles in the official endpoint.
    assertEquals("", BuildConfig.OFFICIAL_ANALYTICS_URL)
  }
}
