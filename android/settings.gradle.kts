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
    }
}

rootProject.name = "Queuecumber"

// core: everything that isn't UI, in plain Kotlin, so it is tested on the JVM
// without an emulator (the counterpart of QueuecumberKit).
include(":core")
// app: the Android app (Compose UI, player service, Android Auto).
include(":app")
