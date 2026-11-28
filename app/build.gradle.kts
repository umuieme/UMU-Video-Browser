plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // KSP (Kotlin Symbol Processing) runs code generators at compile time; Room uses it to write
    // the DAO and database implementations from the annotated interfaces.
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
}

android {
    namespace = "com.umuieme.videowebbrowser"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.umuieme.videowebbrowser"
        minSdk = 28
        // Deliberately below compileSdk: targetSdk 36+ turns on predictive back, which stops
        // KEYCODE_BACK reaching dispatchKeyEvent. See CLAUDE.md > Decisions.
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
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

    lint {
        // targetSdk is intentionally held at 35 (see the comment on targetSdk above and
        // CLAUDE.md > Decisions). Re-enable this check when that decision is revisited.
        disable += "OldTargetApi"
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
