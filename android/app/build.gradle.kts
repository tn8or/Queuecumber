// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dk.queuecumber.app"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "dk.queuecumber.app"
        minSdk = 29
        targetSdk = 37
        // Release builds number themselves like TestFlight builds: 100 + the
        // workflow's run number (android-release.yml), so each upload is higher.
        versionCode = providers.environmentVariable("QUEUECUMBER_VERSION_CODE").orNull?.toIntOrNull() ?: 1
        versionName = "0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // The Podcast Index API key, for official builds only: from the
        // environment (CI secrets) or a local gradle property, never from
        // the repository. Without it the app searches Apple Podcasts.
        fun secret(name: String): String =
            providers.environmentVariable(name).orElse(providers.gradleProperty(name)).getOrElse("")
                .replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "PODCASTINDEX_API_KEY", "\"${secret("PODCASTINDEX_API_KEY")}\"")
        buildConfigField("String", "PODCASTINDEX_API_SECRET", "\"${secret("PODCASTINDEX_API_SECRET")}\"")

        // The sync server (sync-server/ in this repository).
        buildConfigField("String", "SYNC_SERVER", "\"https://sync.queuecumber.dk\"")
    }

    // The upload key, for Play App Signing: Google signs what users get, this
    // key only proves an upload is ours. From the "play" environment's
    // secrets in android-release.yml, never from the repository; without it
    // the release build is unsigned.
    val uploadKeystore = providers.environmentVariable("UPLOAD_KEYSTORE_FILE").orNull
    signingConfigs {
        // One debug key for every machine and CI run, so a debug build from
        // CI installs over the last one. A debug key proves nothing and
        // signs nothing for Play: it's fine in the repository.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (uploadKeystore != null) {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = providers.environmentVariable("UPLOAD_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("UPLOAD_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("UPLOAD_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            if (uploadKeystore != null) signingConfig = signingConfigs.getByName("upload")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // The instrumented tests read the shared test data (the Danish labels,
    // the screenshot library) and the iOS UI tests' clips and artwork.
    sourceSets["androidTest"].assets.srcDirs(
        "../../shared-tests/ui",
        "../../Queuecumber/Resources/UITest",
        "../../Queuecumber/Resources/Screenshots",
    )

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.ui.compose)
    implementation(libs.work.runtime)
    // Tells when a foldable is half folded, and where the fold is. Material
    // brings it along anyway. It has no code that uses the network.
    implementation(libs.window)
    // Gemini Nano on the phone, for episode topics (POD-40). Its usage
    // logging to Google is switched off in AndroidManifest.xml (no upload
    // backend) and checked by NoUsageLoggingTest.
    implementation(libs.mlkit.genai.prompt)
    // Connecting devices with a QR code: CameraX for the camera, ZXing
    // (plain Java, no network) to read and draw the code. Not Google's code
    // scanner or ML Kit's, which report their use to Google.
    implementation(libs.camera.camera2)
    implementation(libs.camera.view)
    implementation(libs.zxing.core)
    // The Play Store's own rating prompt. No datatransport/Firelog (NoUsageLoggingTest).
    implementation(libs.play.review)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.work.testing)
    androidTestImplementation(libs.window.testing)
    debugImplementation(libs.compose.ui.test.manifest)
}
