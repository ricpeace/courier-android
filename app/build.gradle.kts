plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.ricmakepeace.courier"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.ricmakepeace.courier"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // The map library ships native code for every CPU (13 MB each). Release is for the phone (arm64);
        // debug also keeps x86_64 for the emulator.
        debug {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            ndk { abiFilters += listOf("arm64-v8a") }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Personal sideloaded app: sign release builds with the local debug key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // Only for Glance's render tests (widget/WidgetContentTest): its unit-test host fills an
        // android.os.Bundle with the widget's options, and on the plain JVM that's a stub that
        // throws. No other test needs or should rely on it (Robolectric tests bring their own Android).
        unitTests.isReturnDefaultValues = true
        // Robolectric (MainViewModelTest) reads the app's merged resources and manifest.
        unitTests.isIncludeAndroidResources = true
    }
}

// What ships in the release APK, written to app/gradle.lockfile, so a vulnerability scan can
// tell the app's own libraries from build tools. A changed version fails the build until the
// lock is rewritten with tools/update_dependency_locks.sh (README, "Updating dependencies").
configurations.matching { it.name == "releaseRuntimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // Window size class and hinge info for the tablet/foldable layout (currentWindowAdaptiveInfoV2).
    // From the BOM: 1.3.0, the newest stable, built against Compose 1.9/1.10 (the BOM has 1.12).
    implementation("androidx.compose.material3.adaptive:adaptive")
    // From the BOM. 1.7.8 is the last release of the icon libraries (Compose itself is at 1.13),
    // and the BOM still lists it, so there is no version to keep here.
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    // ProcessLifecycleOwner: whether the app is opening or open, for the on-device AI's foreground gate.
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    // Coroutines come in through lifecycle, work and ML Kit, and once came out lower in the APK
    // (1.10.2) than in the tests (kotlinx-coroutines-test below). The BOM holds every module to one version.
    implementation(platform("org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.11.0"))
    implementation("org.maplibre.gl:android-sdk:13.8.0")
    // On-device Gemini Nano through Android AICore. Optional at runtime: see data/OnDeviceAi.kt.
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    // Barcode scanning on the Add screen (BarcodeScanner.kt): Google's code scanner, drawn by Play
    // services, so no camera permission. Newest stable as of Nov 2026 (16.1.0); base (newest stable) for ModuleInstallClient.
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.android.gms:play-services-base:18.11.1")
    // Home-screen widget (widget/). Newest stable Glance; 1.3.0 is still alpha.
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
    testImplementation("androidx.glance:glance-appwidget-testing:1.2.0")
    // MainViewModelTest: an Android runtime on the JVM (SDK 37 is the newest 4.18.1 has), a test
    // WorkManager, and a test main dispatcher for viewModelScope.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.work:work-testing:2.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")

    // The on-device Gemini Nano eval (androidTest/.../OnDeviceAiEvalTest.kt); runs on a phone.
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("junit:junit:4.13.2")

    constraints {
        // Not used directly: ML Kit's genai-prompt (1.0.0 and its betas) brings Guava 32.0.0 through
        // kotlinx-coroutines-guava, and 32.0.0 has GHSA-xxph-c9ww-hj94 (fixed in 33.7.2).
        // Drop this once genai-prompt itself brings 33.7.2 or later.
        implementation("com.google.guava:guava:33.8.0-android") {
            because("GHSA-xxph-c9ww-hj94 in the Guava 32.0.0 that genai-prompt brings")
        }
    }
}
