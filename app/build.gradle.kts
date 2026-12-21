import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // KSP (Kotlin Symbol Processing) runs code generators at compile time; Room uses it to write
    // the DAO and database implementations from the annotated interfaces.
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
}

// Version for this build. release.yml passes both from the git tag; local builds use the defaults.
val vwbVersionName: String = providers.gradleProperty("vwb.versionName").getOrElse("0.1.0")
val vwbVersionCode: Int = providers.gradleProperty("vwb.versionCode").map { raw ->
    raw.toIntOrNull()?.takeIf { it > 0 }
        ?: throw GradleException("vwb.versionCode must be a positive integer, was '$raw'")
}.getOrElse(1)

// The GitHub repository (owner/name) the app updates itself from; empty means no updater at all.
// Unset, release builds use this project's repository and debug builds none, because their app id
// ends in .debug and a release APK can't replace them. release.yml passes it empty for the App
// Bundle: Google Play doesn't allow apps that update themselves.
val vwbUpdateRepo: String? = providers.gradleProperty("vwb.updateRepo").orNull
val defaultUpdateRepo = "umuieme/UMU-Video-Browser"

// Release signing values as [storeFile, storePassword, keyAlias, keyPassword], or null if a source
// is missing any of them. All reads go through `providers` so the configuration cache tracks them.
fun signingFromEnvironment(): List<String>? {
    val names = listOf("VWB_KEYSTORE_FILE", "VWB_KEYSTORE_PASSWORD", "VWB_KEY_ALIAS", "VWB_KEY_PASSWORD")
    val values = names.mapNotNull { providers.environmentVariable(it).orNull?.takeIf { v -> v.isNotBlank() } }
    return values.takeIf { it.size == names.size }
}

fun signingFromPropertiesFile(): List<String>? {
    val file = rootProject.layout.projectDirectory.file("keystore.properties")
    val text = providers.fileContents(file).asText.orNull ?: return null
    val props = Properties().apply { load(text.reader()) }
    val keys = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    val values = keys.mapNotNull { props.getProperty(it)?.takeIf { v -> v.isNotBlank() } }
    if (values.size != keys.size) return null
    // A relative storeFile is resolved against the repo root.
    val storePath = rootProject.projectDir.resolve(values[0]).path
    return listOf(storePath) + values.drop(1)
}

// Environment wins (CI), then keystore.properties (local). A half-filled source counts as missing
// and is never mixed with the other. With neither, assembleRelease still builds, unsigned.
val releaseSigning: List<String>? = signingFromEnvironment() ?: signingFromPropertiesFile()

if (releaseSigning == null && providers.gradleProperty("vwb.requireReleaseSigning").orNull == "true") {
    val missingEnv = listOf("VWB_KEYSTORE_FILE", "VWB_KEYSTORE_PASSWORD", "VWB_KEY_ALIAS", "VWB_KEY_PASSWORD")
        .filter { providers.environmentVariable(it).orNull.isNullOrBlank() }
    throw GradleException(
        "Release signing is required but incomplete. Missing environment variables: " +
            "${missingEnv.joinToString()}; or fill storeFile, storePassword, keyAlias, " +
            "keyPassword in keystore.properties.",
    )
}

android {
    namespace = "com.umuieme.videowebbrowser"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.umuieme.videowebbrowser"
        minSdk = 28
        // Tracks compileSdk (latest stable). Predictive back (which would stop KEYCODE_BACK
        // reaching dispatchKeyEvent) is opted out in the manifest. See CLAUDE.md > Decisions.
        targetSdk = 37
        versionCode = vwbVersionCode
        versionName = vwbVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        releaseSigning?.let { (storePath, storePass, alias, keyPass) ->
            create("release") {
                storeFile = file(storePath)
                storePassword = storePass
                keyAlias = alias
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        debug {
            // Lets a debug build sit next to the release on the same device, with its own data.
            applicationIdSuffix = ".debug"
            // Shown in Settings > About so the two builds can be told apart.
            versionNameSuffix = "-debug"
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Dev sites: the untracked dev-sites.txt at the repo root (see dev-sites.example.txt) becomes
// BuildConfig.DEV_SITES in debug builds, and the app adds those sites at start. Release builds
// always get "", so personal URLs never ship. Read lazily through a Provider, so editing the
// file re-runs only BuildConfig generation (and works with the configuration cache).
val devSitesText = providers.fileContents(rootProject.layout.projectDirectory.file("dev-sites.txt"))
    .asText
    .orElse("")

androidComponents {
    onVariants { variant ->
        // The text as a Java string literal. Inline, not a script function: a lambda that calls
        // one captures the build script, which the configuration cache can't store.
        val value = if (variant.buildType == "debug") {
            devSitesText.map { text ->
                "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "").replace("\n", "\\n") + "\""
            }
        } else {
            provider { "\"\"" }
        }
        variant.buildConfigFields?.put(
            "DEV_SITES",
            value.map { com.android.build.api.variant.BuildConfigField("String", it, "Sites from dev-sites.txt (debug only)") },
        )

        val updateRepo = vwbUpdateRepo ?: if (variant.buildType == "release") defaultUpdateRepo else ""
        variant.buildConfigFields?.put(
            "UPDATE_REPO",
            com.android.build.api.variant.BuildConfigField("String", "\"$updateRepo\"", "GitHub repo for in-app updates, empty = off"),
        )
        // The install permission and the FileProvider exist only in builds that can update themselves.
        if (updateRepo.isNotEmpty()) {
            variant.sources.manifests.addStaticManifestFile("src/selfUpdate/AndroidManifest.xml")
            variant.sources.res?.addStaticSourceDirectory("src/selfUpdate/res")
        }
    }
}

// Room writes the database schema to schemas/<version>.json on every build. The files are
// committed, so a later schema change can be checked against them with a migration.
room3 {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.tv.material)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    // Sites database. Room 3 needs a SQLite driver; sqlite-framework wraps the platform SQLite,
    // so the APK doesn't grow.
    implementation(libs.androidx.room3.runtime)
    implementation(libs.androidx.sqlite.framework)
    ksp(libs.androidx.room3.compiler)
    // Navigation 3: the app owns the back stack as a list of route keys (kept in the ViewModel's
    // state) and NavDisplay draws the top entry.
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    // Document-start script injection and a per-frame message channel for the media agent.
    implementation(libs.androidx.webkit)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // Real org.json for local unit tests: android.jar only has stubs that throw at runtime.
    testImplementation(libs.org.json)
    // A Bitmap stand-in for ViewModel tests (the JVM android.jar can't create one).
    testImplementation(libs.mockito.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    // Compose UI tests: the BOM pins the version of ui-test-junit4 like it does for the app.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
