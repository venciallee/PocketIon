import java.util.Properties
import org.gradle.api.tasks.testing.Test

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.gradle.test.retry)
}

// Optional Release signing configuration loaded from CI env vars or untracked
// `apps/android/keystore.properties`. Falls back gracefully to unsigned release
// builds on developer machines / PR CI without release credentials.
val keystorePropertiesFile = rootProject.file("apps/android/keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun resolveSigningValue(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(propKey)?.takeIf { it.isNotBlank() }

val releaseKeystorePath = resolveSigningValue("ANDROID_KEYSTORE_PATH", "storeFile")
val releaseKeystoreFile = releaseKeystorePath?.let { rawPath ->
    val direct = file(rawPath)
    if (direct.isAbsolute) direct else rootProject.file("apps/android/$rawPath")
}
val releaseStorePassword = resolveSigningValue("ANDROID_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = resolveSigningValue("ANDROID_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = resolveSigningValue("ANDROID_KEY_PASSWORD", "keyPassword")
val hasReleaseSigning = releaseKeystoreFile?.isFile == true &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

val resolvedVersionCode = (
    providers.gradleProperty("POCKETION_VERSION_CODE").orNull
        ?: System.getenv("POCKETION_VERSION_CODE")
        ?: providers.gradleProperty("POCKETAGY_VERSION_CODE").orNull
        ?: System.getenv("POCKETAGY_VERSION_CODE")
    )?.toIntOrNull() ?: 1

val repoVersionFile = rootProject.file("VERSION")
val repoDefaultVersionName = repoVersionFile
    .takeIf { it.isFile }
    ?.readText()
    ?.trim()
    ?.takeIf { it.isNotBlank() }
    ?: "0.0.3"

val resolvedVersionName = (
    providers.gradleProperty("POCKETION_VERSION_NAME").orNull
        ?: System.getenv("POCKETION_VERSION_NAME")
        ?: providers.gradleProperty("POCKETAGY_VERSION_NAME").orNull
        ?: System.getenv("POCKETAGY_VERSION_NAME")
    )?.takeIf { it.isNotBlank() } ?: repoDefaultVersionName

val localPropertiesFile = rootProject.file("local.properties")
val localProperties = Properties().apply {
    if (localPropertiesFile.isFile) {
        localPropertiesFile.inputStream().use { load(it) }
    }
}

val resolvedGitHubFeedbackClientId = (
    providers.gradleProperty("POCKETION_GITHUB_FEEDBACK_CLIENT_ID").orNull
        ?: System.getenv("POCKETION_GITHUB_FEEDBACK_CLIENT_ID")
        ?: localProperties.getProperty("POCKETION_GITHUB_FEEDBACK_CLIENT_ID")
    )?.trim().orEmpty()

val resolvedNotebookLmClientId = (
    providers.gradleProperty("POCKETION_GOOGLE_NOTEBOOKLM_CLIENT_ID").orNull
        ?: System.getenv("POCKETION_GOOGLE_NOTEBOOKLM_CLIENT_ID")
        ?: localProperties.getProperty("POCKETION_GOOGLE_NOTEBOOKLM_CLIENT_ID")
    )?.trim().orEmpty()

android {
    namespace = "dev.antigravity.android"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.thousandtimes.pocketion"
        minSdk = 29
        targetSdk = 36
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
        manifestPlaceholders["pocketionGitHubFeedbackClientId"] = resolvedGitHubFeedbackClientId
        manifestPlaceholders["pocketionGoogleNotebookLmClientId"] = resolvedNotebookLmClientId
        val googleSuffix = ".apps.googleusercontent.com"
        manifestPlaceholders["pocketionGoogleNotebookLmRedirectScheme"] =
            if (resolvedNotebookLmClientId.endsWith(googleSuffix, ignoreCase = true) &&
                resolvedNotebookLmClientId.length > googleSuffix.length
            ) {
                "com.googleusercontent.apps." + resolvedNotebookLmClientId.dropLast(googleSuffix.length)
            } else {
                "pocketion-notebooklm-oauth"
            }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        // Production sources are still fully linted; skipping 156 Robolectric test files
        // cuts Android Lint CI time from ~4m down to ~1.5m.
        ignoreTestSources = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2",
                )
                System.getProperty("pocketion.perf.run")?.let { perfRun ->
                    it.systemProperty("pocketion.perf.run", perfRun)
                }
                System.getProperty("pocketion.perf.strict")?.let { perfStrict ->
                    it.systemProperty("pocketion.perf.strict", perfStrict)
                }
                // The mark's colours are checked against it.
                it.inputs.file(rootProject.file("assets/brand/icon-spec.json"))

                val configuredForks = providers.gradleProperty("pocketion.testParallelForks").orNull?.toIntOrNull()
                val parallelForks = configuredForks ?: (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 2)
                it.maxParallelForks = parallelForks
                it.jvmArgs(if (parallelForks > 1) "-Xmx1536m" else "-Xmx2048m")

                val skipPureScreenshots = providers.gradleProperty("pocketion.skipPureScreenshots").orNull?.toBoolean() == true
                it.inputs.property("pocketion.skipPureScreenshots", skipPureScreenshots)
                if (skipPureScreenshots) {
                    // Pure zero-assertion Roborazzi gallery tests that only capture PNGs for Full/Release visual diffing.
                    it.exclude(
                        "**/AndroidUeSheetsTest*.class",
                        "**/SignInPagePicturesTest*.class",
                        "**/AndroidUePopupsScreenshotTest*.class",
                        "**/PairingScannerPicturesTest*.class",
                        "**/WordStatesScreenshotTest*.class",
                        "**/PartsButtonsScreenshotTest*.class",
                    )
                }

                val shardIndex = providers.gradleProperty("pocketion.testShardIndex").orNull?.toIntOrNull()
                val shardCount = providers.gradleProperty("pocketion.testShardCount").orNull?.toIntOrNull()
                val useSharding = shardIndex != null && shardCount != null && shardCount > 1 && shardIndex in 0 until shardCount
                it.inputs.property("pocketion.testShardIndex", if (useSharding) shardIndex!! else -1)
                it.inputs.property("pocketion.testShardCount", if (useSharding) shardCount!! else 1)
                if (useSharding) {
                    val targetShard = shardIndex!!
                    val totalShards = shardCount!!
                    it.include { element ->
                        if (element.isDirectory) {
                            true
                        } else {
                            val outerKey = element.path.removeSuffix(".class").substringBefore('$')
                            (outerKey.hashCode() and 0x7fffffff) % totalShards == targetShard
                        }
                    }
                }

                it.testLogging {
                    events("failed")
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                }
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.withType<Test>().configureEach {
    retry {
        maxRetries.set(if (System.getenv("CI") == "true") 1 else 0)
        maxFailures.set(5)
        failOnPassedAfterRetry.set(false)
    }
}

roborazzi {
    outputDir.set(layout.buildDirectory.dir("outputs/roborazzi"))
}

dependencies {
    implementation(project(":shared:core-model"))
    implementation(project(":shared:core-protocol"))
    implementation(project(":shared:core-markdown"))
    implementation(project(":shared:core-domain"))
    implementation(project(":shared:umbrella"))
    implementation(project(":apps:android:core-ui"))
    implementation(project(":apps:android:core-platform"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("io.ktor:ktor-client-mock:${libs.versions.ktor.get()}")
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.espresso.core)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
