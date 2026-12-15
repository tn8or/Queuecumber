// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Queuecumber"

// core: everything that isn't UI, in plain Kotlin, so it is tested on the JVM
// without an emulator (the counterpart of QueuecumberKit).
include(":core")
// app: the Android app (Compose UI, player service, Android Auto).
include(":app")
