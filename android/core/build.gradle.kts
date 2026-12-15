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
    testImplementation(libs.junit)
}

tasks.test {
    // The test data both apps check against (see shared-tests/README.md).
    systemProperty("sharedTests", rootProject.file("../shared-tests").absolutePath)
    inputs.dir(rootProject.file("../shared-tests"))
}
