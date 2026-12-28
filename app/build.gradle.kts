import org.gradle.api.GradleException
import java.time.Duration
import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.secrets)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.roborazzi)
}

android {
  namespace = "ir.thepoo7an.chand"
  compileSdk { version = release(37) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "ir.thepoo7an.chand"
    minSdk = 24
    targetSdk = 36
    val resolvedVersionCode = System.getenv("VERSION_CODE")?.toIntOrNull()
      ?: project.findProperty("versionCode")?.toString()?.toIntOrNull()
      ?: 1
    // versionName is the semver in the committed version.txt (CI passes the same value through
    // VERSION_NAME after scripts/compute-version.sh validates it); -PversionName still overrides it.
    // versionCode stays CI-computed and is the only value used to decide which build is newer.
    val versionTxtName = providers.fileContents(rootProject.layout.projectDirectory.file("version.txt"))
      .asText.orNull?.trim()?.takeIf { it.isNotBlank() }
    val resolvedVersionName = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() }
      ?: project.findProperty("versionName")?.toString()?.takeIf { it.isNotBlank() }
      ?: versionTxtName
      ?: "1.0.0-dev"
    println("Nerkhnama build version -> versionCode=$resolvedVersionCode, versionName=$resolvedVersionName")

    versionCode = resolvedVersionCode
    versionName = resolvedVersionName

    val githubRepo = System.getenv("GITHUB_REPOSITORY")?.takeIf { it.isNotBlank() }
      ?: project.findProperty("githubRepo")?.toString()?.takeIf { it.isNotBlank() }
      ?: "thepoo7an/chand-iran-currency-gold-crypto"
    buildConfigField("String", "GITHUB_REPOSITORY", "\"$githubRepo\"")

    val expectedReleaseCertSha256 = (System.getenv("CERT_SHA256")?.takeIf { it.isNotBlank() }
      ?: project.findProperty("expectedReleaseCertSha256")?.toString()?.takeIf { it.isNotBlank() }
      ?: "8cbacff1b11ee42a6e527d1a577007c20d375a75d419a368852b301ee2846d8b")
      .lowercase()
      .replace(":", "")
      .trim()
    buildConfigField("String", "EXPECTED_RELEASE_CERT_SHA256", "\"$expectedReleaseCertSha256\"")

    // Live-config trust store: `keyId:base64SubjectPublicKeyInfo` pairs. Only PUBLIC keys live
    // here; the matching private key stays outside the repository (LIVE_CONFIG_SIGNING_KEY secret).
    // Override with LIVE_CONFIG_PUBLIC_KEYS (env) or -PliveConfigPublicKeys=... for forks.
    val liveConfigKeysFile = rootProject.file("gradle/live-config-keys.properties")
    val liveConfigKeysFromFile = if (liveConfigKeysFile.exists()) {
      Properties().apply {
        liveConfigKeysFile.inputStream().use { stream -> load(stream) }
      }.getProperty("liveConfigPublicKeys").orEmpty()
    } else {
      ""
    }
    val liveConfigPublicKeys = (
      System.getenv("LIVE_CONFIG_PUBLIC_KEYS")?.takeIf { it.isNotBlank() }
        ?: project.findProperty("liveConfigPublicKeys")?.toString()?.takeIf { it.isNotBlank() }
        ?: liveConfigKeysFromFile
      )
      .trim()
      .replace("\\", "")
      .replace("\"", "")

    // A release build with an empty trust store would ship a fail-closed live config that can never verify
    // anything (see LiveConfigSignature): the app would quietly lose every remote setting. Fail the build
    // instead, and say exactly how to fix it. Debug builds stay open so a fork can build and test.
    val requestedTasks = gradle.startParameter.taskNames.joinToString(" ").lowercase()
    val buildingRelease = requestedTasks.contains("release")
    val publishingOfficial = System.getenv("PUBLISH_OFFICIAL") == "true"
    if ((buildingRelease || publishingOfficial) && liveConfigPublicKeys.isBlank()) {
      throw GradleException(
        "LIVE_CONFIG_PUBLIC_KEYS is empty, so this release build could not verify the signed live config. " +
          "Set it as an environment variable, with -PliveConfigPublicKeys=..., or in " +
          "gradle/live-config-keys.properties (see docs/live-config.md)."
      )
    }
    buildConfigField("String", "LIVE_CONFIG_PUBLIC_KEYS", "\"$liveConfigPublicKeys\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // One APK per distribution channel. Both flavors keep the same applicationId, signing key and
  // versionCode scheme, so a store install and a GitHub install are the same app to Android (they
  // cannot be installed side by side). See docs/store-distribution.md.
  flavorDimensions += "distribution"
  productFlavors {
    create("github") {
      dimension = "distribution"
      isDefault = true
      buildConfigField("String", "DISTRIBUTION", "\"github\"")
      buildConfigField("boolean", "SELF_UPDATE_ENABLED", "true")
    }
    create("store") {
      dimension = "distribution"
      // Cafe Bazaar / Myket own updates: no GitHub release checks, no APK downloads, and no
      // REQUEST_INSTALL_PACKAGES (removed in src/store/AndroidManifest.xml).
      buildConfigField("String", "DISTRIBUTION", "\"store\"")
      buildConfigField("boolean", "SELF_UPDATE_ENABLED", "false")
    }
  }

  // Do not change the release signing identity (keystore, alias "upload"). The in-app updater
  // (EXPECTED_RELEASE_CERT_SHA256), the release workflow's signer-continuity guard and store
  // channel switching all require every release to be signed by this same key.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
      // Signature schemes are stated instead of inherited from a plugin default, because the thing they
      // protect is exactly the thing nobody can fix after shipping: Android refuses an update signed by a
      // different key, and stores / Play Protect prefer APKs that carry the modern schemes. v2 is required
      // for `targetSdk >= 30`; v3 adds the proof-of-rotation block, so a future key rotation is possible
      // without a new package name. v1 is kept for the API 24-27 tail that still checks it. v4 is left off:
      // it produces a separate `.idsig` file that nothing in our distribution (GitHub, Bazaar, Myket) uses.
      // The release workflow asserts all three are actually present with `apksigner verify -v`.
      enableV1Signing = true
      enableV2Signing = true
      enableV3Signing = true
      enableV4Signing = false
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Release builds (both flavors) are signed with the release key above.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      applicationIdSuffix = ".debug"
      // Debug builds use debug.keystore (git-ignored; CI decodes or generates it).
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  packaging {
    resources {
      excludes += listOf(
        "/META-INF/{AL2.0,LGPL2.1}",
        "DebugProbesKt.bin",
        "kotlin-tooling-metadata.json"
      )
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  if (project.hasProperty("enableAbiSplits")) {
    splits {
      abi {
        isEnable = true
        reset()
        include("armeabi-v7a", "arm64-v8a")
        isUniversalApk = true
      }
    }
  }
}

secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
  // EIA_API_KEY belonged to the removed U.S. EIA oil feed (only Iranian price sources remain); a stale
  // local `.env` entry is ignored instead of becoming an unused BuildConfig field.
  ignoreList.add("EIA_API_KEY")
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.glance.appwidget)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.okhttp)

  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  // Compose screenshots without a device: Robolectric draws the real UI, Roborazzi stores the PNG.
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.okhttp.mockwebserver)

  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
}

// A test that never returns used to sit in the CI job until the job-level cap (45 minutes) with no
// retrievable log, so nobody could tell which test it was. The task now gives up on its own, and on CI it
// prints each test as it starts: the last "started" line in the log names the one that hung.
//
// 8 minutes: the full suite takes 3.5-4.5 minutes on CI when nothing hangs (measured across runs), so this
// is a 2x margin rather than a deadline. ChandAppRobolectricTest now holds only the single cold-start
// smoke test (booting the real application and MainActivity); the other tests that used to share it run
// hermetically under HermeticTestApplication. Eight minutes keeps any unexpected hang from costing the
// job's 45, and the "last test started" annotation names it.
tasks.withType<Test>().configureEach {
  timeout.set(Duration.ofMinutes(8))
  if (System.getenv("CI") == "true") {
    testLogging {
      events("started", "failed")
      exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
  }
}

// Reference screenshots of the Compose UI. They live under app/src/test/screenshots so a UI change shows
// up as an image diff in review instead of as a green check nobody looks at. `UiScreenshotTest` renders
// real screens with fixed state, and Robolectric's native graphics draws them on the JVM: no device, no
// emulator, and the captures run inside the existing unit-test job.
//
//   ./gradlew :app:recordRoborazziGithubDebug    # write/update the reference images
//   ./gradlew :app:verifyRoborazziGithubDebug    # compare against them (fails on any pixel change)
roborazzi {
  outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
}
