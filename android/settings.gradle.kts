// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

pluginManagement {
    repositories {
        google {
            // Only Google's own artifacts come from Google's repository, so
            // resolving anything else never depends on it answering.
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Google's mirror of Maven Central, before Central itself. Central
        // limits how much shared machines may fetch (GitHub's runners, and
        // Renovate, whose lock file updates all failed on it), and Gradle
        // gives up on that answer instead of trying the next repository. The
        // mirror gets new versions a little later; Gradle then asks Central.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            // Only Google's own artifacts come from Google's repository, so
            // resolving anything else never depends on it answering.
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Google's mirror of Maven Central, before Central itself. Central
        // limits how much shared machines may fetch (GitHub's runners, and
        // Renovate, whose lock file updates all failed on it), and Gradle
        // gives up on that answer instead of trying the next repository. The
        // mirror gets new versions a little later; Gradle then asks Central.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

// The plugins are pinned too (settings-gradle.lockfile).
buildscript {
    configurations.classpath { resolutionStrategy.activateDependencyLocking() }
}

rootProject.name = "Queuecumber"

// core: everything that isn't UI, in plain Kotlin, so it is tested on the JVM
// without an emulator (the counterpart of QueuecumberKit).
include(":core")
// app: the Android app (Compose UI, player service, Android Auto).
include(":app")
