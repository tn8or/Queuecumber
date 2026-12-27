// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

// The Android and Kotlin plugins and what they pull in: buildscript-gradle.lockfile.
buildscript {
    configurations.classpath { resolutionStrategy.activateDependencyLocking() }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Every dependency is pinned in a gradle.lockfile per module (and the
// plugins in settings-gradle.lockfile), so a build resolves exactly what
// was reviewed. After changing a dependency: ./gradlew lockDependencies --write-locks
allprojects {
    dependencyLocking { lockAllConfigurations() }
    tasks.register("lockDependencies") {
        notCompatibleWithConfigurationCache("resolves every configuration to write the lock files")
        doFirst {
            // The dependency graph is enough for the lock; artifacts aren't needed.
            configurations.filter { it.isCanBeResolved }.forEach { it.incoming.resolutionResult.root }
        }
    }
}
