import org.gradle.api.tasks.testing.logging.TestLogEvent

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.hilt.android)
  // Kotlin is provided by AGP's built-in Kotlin support; the legacy-kapt plugin
  // drives data binding's annotation processing (everything else is on KSP).
  alias(libs.plugins.android.legacy.kapt)
  alias(libs.plugins.ktfmt)
  alias(libs.plugins.ksp)
  alias(libs.plugins.kotlin.plugin.serialization)
  alias(libs.plugins.kotlin.plugin.compose)
  alias(libs.plugins.aboutlibraries.android)
}

apply<EspressoMetadataEmbeddingPlugin>()

aboutLibraries {
  // Licences come from the dependencies' POMs alone, so builds don't depend on the network
  offlineMode = true
  // The About screen shows each library's name, version and licences, and links to its site
  export {
    excludeFields.addAll(
        "description",
        "developers",
        "organization",
        "scm",
        "funding",
        "License.content",
    )
  }
}

val googleMapsAPIKey =
    System.getenv("GOOGLE_MAPS_API_KEY")
        ?: extra.get("google_maps_api_key")?.toString()
        ?: "PLACEHOLDER_API_KEY"

val gmsImplementation: Configuration by configurations.creating

val versionNameValue = "2.6.0"

fun generateVersionCode(versionName: String): Int {
  val parts = versionName.split(".")
  val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
  val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
  val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
  return 400000000 + major * 10000000 + minor * 100000 + patch * 1000
}

val generatedVersionCode = generateVersionCode(versionNameValue)
val envVersionCode = System.getenv("VERSION_CODE")?.toInt()
val packageVersionCode: Int =
    if (envVersionCode != null && envVersionCode > generatedVersionCode) {
      envVersionCode
    } else {
      generatedVersionCode
    }
val manuallySetVersion: Boolean = System.getenv("VERSION_CODE") != null
val enablePlayPublishing: Boolean = !System.getenv("ANDROID_PUBLISHER_CREDENTIALS").isNullOrBlank()

/** Set (to anything) to mark a build made from a tree with uncommitted changes as "-dirty". */
val markGitDirty: Boolean = !System.getenv("GIT_MARK_DIRTY").isNullOrBlank()

fun gitDescribe(): String =
    providers
        .exec {
          // Always the bare hash, never a tag name, so a local build and a CI one (checked out
          // without tags) read the same.
          commandLine(
              listOfNotNull(
                  "git",
                  "describe",
                  "--always",
                  "--abbrev=8",
                  "--exclude=*",
                  "--dirty".takeIf { markGitDirty },
              ),
          )
          isIgnoreExitValue = true
        }
        .standardOutput
        .asText
        .get()
        .trim()

/**
 * The commit this build was made from, shown on the About screen. "unknown" when there's no git, or
 * no checkout (a source tarball). Not marked "-dirty" unless GIT_MARK_DIRTY is set: F-Droid edits
 * the build scripts before building, so it would otherwise flag every one of its builds.
 */
val gitCommit: String = runCatching { gitDescribe() }.getOrDefault("").ifEmpty { "unknown" }

android {
  compileSdk = 37
  namespace = "org.owntracks.android"

  defaultConfig {
    applicationId = "org.owntracks.android"
    minSdk = 24
    targetSdk = 36

    versionCode = packageVersionCode
    versionName = versionNameValue

    val localeCount = fileTree("src/main/res/").matching { include("**/strings.xml") }.files.size

    buildConfigField(
        "int",
        "TRANSLATION_COUNT",
        localeCount.toString(),
    )
    buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")

    testInstrumentationRunner = "org.owntracks.android.testutils.hilt.CustomTestRunner"

    testInstrumentationRunnerArguments.putAll(
        mapOf(
            "clearPackageData" to "false",
            "coverage" to "true",
            "disableAnalytics" to "true",
            "useTestStorageService" to "false",
        ),
    )
    javaCompileOptions {
      annotationProcessorOptions { arguments["room.schemaLocation"] = "$projectDir/schemas" }
    }
  }

  androidResources { generateLocaleConfig = true }

  if (!System.getenv("KEYSTORE_PASSPHRASE").isNullOrBlank()) {
    signingConfigs {
      register("release") {
        keyAlias = "upload"
        keyPassword = System.getenv("KEYSTORE_PASSPHRASE")
        storeFile = file("../owntracks.release.keystore.jks")
        storePassword = System.getenv("KEYSTORE_PASSPHRASE")
        enableV1Signing = true
        enableV2Signing = true
        enableV3Signing = true
        enableV4Signing = true
      }
    }
  }

  buildTypes {
    named("release") {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles.addAll(
          listOf(
              getDefaultProguardFile("proguard-android-optimize.txt"),
              file("proguard-rules.pro"),
          ),
      )
      resValue("string", "GOOGLE_MAPS_API_KEY", googleMapsAPIKey)
      signingConfig = signingConfigs.findByName("release")
    }

    named("debug") {
      isMinifyEnabled = false
      isShrinkResources = false
      isPseudoLocalesEnabled = true
      proguardFiles.addAll(
          listOf(
              getDefaultProguardFile("proguard-android-optimize.txt"),
              file("proguard-rules.pro"),
          ),
      )
      resValue("string", "GOOGLE_MAPS_API_KEY", googleMapsAPIKey)
      applicationIdSuffix = ".debug"
      enableUnitTestCoverage = true
      enableAndroidTestCoverage = true
    }
  }

  buildFeatures {
    buildConfig = true
    compose = true
    dataBinding = true
    viewBinding = true
    resValues = true
  }

  dataBinding { addKtx = true }

  packaging {
    resources.excludes.add("META-INF/*")
    jniLibs.useLegacyPackaging = false
  }

  lint {
    baseline = file("../../lint/lint-baseline.xml")
    lintConfig = file("../../lint/lint.xml")
    checkAllWarnings = true
    warningsAsErrors = false
    abortOnError = false
    disable.addAll(
        setOf(
            "TypographyFractions",
            "TypographyQuotes",
            "Typos",
            // Renovate keeps dependencies up to date, and these go stale in the baseline with every
            // release.
            "AndroidGradlePluginVersion",
            "GradleDependency",
            "NewerVersionAvailable",
        ),
    )
  }
  testOptions {
    execution = "ANDROIDX_TEST_ORCHESTRATOR"
    animationsDisabled = true
    unitTests { isIncludeAndroidResources = true }
    managedDevices {
      val pixel2api27 =
          localDevices.create("pixel2api27") {
            device = "Pixel 2"
            apiLevel = 27
            systemImageSource = "aosp"
          }
      val pixel8api34 =
          localDevices.create("pixel8api34") {
            device = "Pixel 8"
            apiLevel = 34
            systemImageSource = "google-atd"
          }
      groups {
        create("phoneAtd") {
          targetDevices.add(pixel2api27)
          targetDevices.add(pixel8api34)
        }
      }
    }
  }

  tasks.withType<Test> {
    testLogging {
      events(
          TestLogEvent.SKIPPED,
          TestLogEvent.FAILED,
          TestLogEvent.STANDARD_OUT,
          TestLogEvent.STANDARD_ERROR,
      )
      setExceptionFormat("full")
      showStandardStreams = true

      showCauses = true
      showExceptions = true
      showStackTraces = true
    }
    reports.junitXml.required.set(true)
    reports.html.required.set(true)
    outputs.upToDateWhen { false }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
    isCoreLibraryDesugaringEnabled = true
  }

  flavorDimensions.add("locationProvider")
  productFlavors {
    create("gms") {
      dimension = "locationProvider"
      dependencies {
        gmsImplementation(libs.gms.play.services.maps)
        gmsImplementation(libs.play.services.location)
      }
    }
    create("oss") { dimension = "locationProvider" }
  }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

tasks.withType<Test> {
  systemProperties["junit.jupiter.execution.parallel.enabled"] = false
  systemProperties["junit.jupiter.execution.parallel.mode.default"] = "same_thread"
  systemProperties["junit.jupiter.execution.parallel.mode.classes.default"] = "concurrent"
  maxParallelForks = 1
}

tasks.withType<JavaCompile>().configureEach { options.isFork = true }

tasks.matching { it.name.endsWith("AndroidTest") }.configureEach { outputs.upToDateWhen { false } }

dependencies {
  implementation(libs.bundles.kotlin)
  implementation(libs.bundles.androidx)
  implementation(libs.androidx.test.espresso.idling)

  implementation(libs.google.material)

  // Compose
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.bundles.compose)
  debugImplementation(libs.androidx.compose.ui.tooling)

  // Explicit dependency on conscrypt to give up-to-date TLS support on all devices
  implementation(libs.conscrypt)

  // Mapping
  implementation(libs.osmdroid)

  // Connectivity
  implementation(libs.paho.mqttclient)
  implementation(libs.okhttp)

  // Utility libraries
  implementation(libs.bundles.hilt)
  implementation(libs.square.tape2)
  implementation(libs.timber)
  implementation(libs.bundles.androidx.room)
  implementation(libs.bundles.objectbox.migration)
  implementation(libs.kotlin.datetime)
  implementation(libs.kotlinx.serialization.json)

  // Used directly for its lightweight XSalsa20/Poly1305 primitives (EncryptionProvider); not
  // registered as a JCA Security provider, so only those specific classes end up in the app.
  implementation(libs.bouncycastle)

  // Widget libraries
  implementation(libs.widgets.materialize) { artifact { type = "aar" } }

  // Preprocessors
  ksp(libs.bundles.ksp.hilt)
  ksp(libs.androidx.room.compiler)

  kspTest(libs.bundles.ksp.hilt)

  testImplementation(libs.mockito.kotlin)
  testImplementation(libs.androidx.core.testing)
  testImplementation(libs.kotlin.coroutines.test)
  testImplementation(libs.okhttp.mockwebserver)

  androidTestImplementation(libs.bundles.androidx.test)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Hilt Android Testing
  androidTestImplementation(libs.hilt.android.testing)
  kspAndroidTest(libs.hilt.compiler)

  androidTestImplementation(libs.barista) { exclude("org.jetbrains.kotlin") }
  androidTestImplementation(libs.okhttp.mockwebserver)
  androidTestImplementation(libs.bundles.kmqtt)
  androidTestImplementation(libs.square.leakcanary)

  androidTestUtil(libs.bundles.androidx.test.util)

  coreLibraryDesugaring(libs.desugar)
}
