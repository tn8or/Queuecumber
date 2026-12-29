// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.MainActivity
import dk.queuecumber.app.playback.onMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app in Danish (DanishUITests.swift on iOS): the labels both apps must
 * show, from shared-tests/ui/danish.json. The app's own language setting
 * (Android 13 and later) switches it, as a user would in Android's settings.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DanishTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val report = FailureReport(compose)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private var scenario: ActivityScenario<MainActivity>? = null

    private val locales get() = context.getSystemService(LocaleManager::class.java)

    @Before fun danish() {
        assumeTrue("The app's own language needs Android 13", Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        onMain { locales.applicationLocales = LocaleList.forLanguageTags("da") }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun back() {
        scenario?.close()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) onMain { locales.applicationLocales = LocaleList.getEmptyLocaleList() }
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)

    @Test fun theAppIsInDanish() {
        val danish = JSONObject(instrumentation.context.assets.open("danish.json").bufferedReader().readText())
        val tabs = danish.getJSONArray("tabs").let { list -> List(list.length()) { list.getString(it) } }
        for (tab in tabs) waitFor(tab)
        // Each tab shows its Danish name (Up Next, Latest, Library, Profile).
        for ((tab, label) in listOf("UpNext", "Latest", "Library", "Profile").zip(tabs)) {
            compose.onNode(hasTestTag("tab:" + tab) and hasText(label)).assertExists()
        }
        compose.onNodeWithTag("tab:Latest").performClick()
        compose.onNodeWithTag("tab:Library").performClick()

        // Profile, with the settings.
        compose.onNodeWithTag("tab:Profile").performClick()
        waitFor(danish.getString("yourTopics"))
        compose.onNodeWithTag("list").performScrollToNode(hasText(danish.getString("autoplay")))
        compose.onNodeWithTag("tab:UpNext").performClick()

        // Add Series, and its Cancel.
        compose.onNode(hasContentDescription(danish.getString("addSeries"))).performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription(danish.getString("cancel")), 10_000)
    }
}
