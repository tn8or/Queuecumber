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
        mavenCentral()
        // Google's mirror of Maven Central. Central sometimes answers
        // GitHub's runners as if an artifact didn't exist (several CI runs
        // failed on "Could not find kotlin-stdlib"); Gradle then looks here.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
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
        mavenCentral()
        // Google's mirror of Maven Central. Central sometimes answers
        // GitHub's runners as if an artifact didn't exist (several CI runs
        // failed on "Could not find kotlin-stdlib"); Gradle then looks here.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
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
