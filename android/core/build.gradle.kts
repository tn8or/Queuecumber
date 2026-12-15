// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.animalsniffer)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // JSON for search responses. JetBrains' own Kotlin library; parsing only.
    implementation(libs.kotlinx.serialization.json)
    // The database. Google's SQLite driver with SQLite built in, so every
    // Android version runs the same SQLite (UPSERT, strftime) as the
    // JVM tests do. No network access, no telemetry.
    api(libs.androidx.sqlite)
    implementation(libs.androidx.sqlite.bundled)
    testImplementation(libs.junit)
    // core is plain Kotlin, so Android lint never sees it: this checks that
    // it only calls Java APIs that Android 10 (API 29, minSdk) has.
    signature(libs.android.minsdk.signature) { artifact { type = "signature" } }
}

animalsniffer {
    sourceSets = listOf(project.sourceSets.main.get())
}

tasks.test {
    dependsOn(tasks.named("animalsnifferMain"))
    // The test data both apps check against (see shared-tests/README.md).
    systemProperty("sharedTests", rootProject.file("../shared-tests").absolutePath)
    inputs.dir(rootProject.file("../shared-tests"))
    // SHARED_TESTS_WRITE=queue fills in the expected results of new shared
    // queue cases (see SharedQueueTests).
    providers.environmentVariable("SHARED_TESTS_WRITE").orNull?.let { environment("SHARED_TESTS_WRITE", it) }
}
