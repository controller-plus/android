import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

// Store uploads are signed with a key kept outside this repository: point the environment
// variable CONTROLLER_PLUS_UPLOAD_PROPERTIES at a properties file with storeFile, storePassword,
// keyAlias and keyPassword (storeFile may be relative to that file). Without it, release builds
// are unsigned. Nothing from the file is printed.
val uploadPropertiesFile = System.getenv("CONTROLLER_PLUS_UPLOAD_PROPERTIES")?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf {
  // A variable that names a missing file leaves release unsigned instead of breaking every build.
  it.isFile.also { found -> if (!found) logger.warn("CONTROLLER_PLUS_UPLOAD_PROPERTIES does not name a readable file; release builds stay unsigned.") }
}
val uploadProperties = uploadPropertiesFile?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

// Usage analytics, health reports and campaign attribution (docs/usage-data-builds.md).
// Self-built copies record, store and send none of it. Only an explicitly configured first party
// release (-PfirstPartyBuild=true) reports to controller.plus, and still only while the player's
// Settings > Usage data is on. -PanalyticsUrl=<url> chooses an endpoint for any build (for testing
// your own collector, e.g. -PanalyticsUrl=http://127.0.0.1:8787/api/events); an empty value
// (-PanalyticsUrl=) turns sending off, first party or not. The official address is compiled
// into first party releases only. The app resolves these in UsageBuild.
fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
val analyticsUrlOption = project.findProperty("analyticsUrl") as String?
val firstPartyBuild = (project.findProperty("firstPartyBuild") as String?)?.trim()?.lowercase() == "true"

android {
  namespace = "controller.plus"
  compileSdk = 36
  ndkVersion = "27.1.12297006"
  defaultConfig {
    buildConfigField("boolean", "PLAY_REVIEWS", firstPartyBuild.toString())
    // Relays besides controller.plus that may carry entitlement proofs and the desktop fallback
    // (comma-separated origins), e.g. -PtrustedRelayOrigins=https://relay.example
    buildConfigField("String", "TRUSTED_RELAY_ORIGINS", "\"" + (project.findProperty("trustedRelayOrigins") ?: "") + "\"")
    // Where the app learns the other relays (see README). An empty value (-PrelayDirectoryUrl=) turns it off.
    buildConfigField("boolean", "ANALYTICS_URL_SET", (analyticsUrlOption != null).toString())
    buildConfigField("String", "ANALYTICS_URL_OPTION", quoted(analyticsUrlOption ?: ""))
    buildConfigField("String", "RELAY_DIRECTORY_URL", "\"" + (project.findProperty("relayDirectoryUrl") ?: "https://controller.plus/api/relays") + "\"")
    applicationId = "controller.plus"
    minSdk = 26
    targetSdk = 36
    versionCode = 68
    versionName = "1.26.5"
    testInstrumentationRunner = (project.findProperty("testRunner") as String?) ?: "controller.plus.ControllerSmokeTest"
    ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    externalNativeBuild {
      cmake {
        // libdatachannel is C++; link its runtime statically. 16 KB pages for Android 15+.
        arguments += listOf("-DANDROID_STL=c++_static", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
      }
    }
  }
  externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
  buildFeatures { buildConfig = true }
  signingConfigs {
    if (uploadProperties != null && uploadPropertiesFile != null) create("upload") {
      val store = File(uploadProperties.getProperty("storeFile") ?: "")
      storeFile = if (store.isAbsolute) store else File(uploadPropertiesFile.absoluteFile.parentFile, store.path)
      storePassword = uploadProperties.getProperty("storePassword")
      keyAlias = uploadProperties.getProperty("keyAlias")
      keyPassword = uploadProperties.getProperty("keyPassword")
    }
  }
  buildTypes {
    getByName("debug") {
      // Debug installs beside release under a prefixed id (debug.controller.plus), never a suffix.
      buildConfigField("boolean", "PRO_PREVIEW", "true")
      // Debug builds never default to the official endpoint, first party or not.
      buildConfigField("String", "OFFICIAL_ANALYTICS_URL", quoted(""))
    }
    getByName("release") {
      isMinifyEnabled = false
      buildConfigField("boolean", "PRO_PREVIEW", "false")
      buildConfigField("String", "OFFICIAL_ANALYTICS_URL", quoted(if (firstPartyBuild) "https://controller.plus/api/events" else ""))
      if (uploadProperties != null) signingConfig = signingConfigs.getByName("upload")
    }
  }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }
  testOptions {
    unitTests.isReturnDefaultValues = true
    // Unit tests run in two JVMs side by side (each class in one of them; org.gradle.workers.max
    // caps it at two). Their listening ports are per class and no class writes a shared file.
    unitTests.all { it.maxParallelForks = 2 }
  }
}

dependencies {
  testImplementation("junit:junit:4.13.2")
  testImplementation("org.json:json:20240303")
  implementation("com.squareup.okhttp3:okhttp:4.12.0")
  implementation("com.google.zxing:core:3.5.3")
  implementation("com.android.billingclient:billing:8.3.0")
  implementation("com.google.android.play:review:2.0.2")
  // System Back through OnBackPressedDispatcher (predictive back on Android 13+).
  implementation("androidx.activity:activity:1.9.0")
  // Campaign labels from Play; the app never reads device advertising identifiers.
  implementation("com.android.installreferrer:installreferrer:2.2")
  constraints {
    // Google Play services still ask for fragment 1.1.0, which Google Play advises against. The app has no fragments.
    implementation("androidx.fragment:fragment:1.8.9")
  }
}

androidComponents {
  onVariants(selector().withBuildType("debug")) { variant -> variant.applicationId.set("debug.controller.plus") }
}

// libdatachannel + Mbed TLS from pinned upstream source, built once per checkout.
val buildDataChannel = tasks.register<Exec>("buildDataChannel") {
  val out = rootProject.file("build/datachannel/android")
  onlyIf { listOf("arm64-v8a", "x86_64").any { !File(out, "$it/lib/libdatachannel.a").exists() } }
  workingDir = rootProject.projectDir
  commandLine("bash", "scripts/build_datachannel.sh")
}
tasks.named("preBuild").configure { dependsOn(buildDataChannel) }
