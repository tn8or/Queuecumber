// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

plugins {
    alias(libs.plugins.kotlin.jvm)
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
}

tasks.test {
    // The test data both apps check against (see shared-tests/README.md).
    systemProperty("sharedTests", rootProject.file("../shared-tests").absolutePath)
    inputs.dir(rootProject.file("../shared-tests"))
    // SHARED_TESTS_WRITE=queue fills in the expected results of new shared
    // queue cases (see SharedQueueTests).
    providers.environmentVariable("SHARED_TESTS_WRITE").orNull?.let { environment("SHARED_TESTS_WRITE", it) }
}
