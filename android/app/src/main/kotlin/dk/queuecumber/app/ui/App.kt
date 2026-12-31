// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dk.queuecumber.app.R

/** The tabs (RootView.swift). */
enum class Tab(val label: Int, val icon: Int) {
    UpNext(R.string.up_next, R.drawable.ic_queue_music),
    Latest(R.string.latest, R.drawable.ic_schedule),
    Library(R.string.library, R.drawable.ic_podcasts),
    Profile(R.string.profile, R.drawable.ic_person),
}

/** A page opened from a tab: a show, a topic, or every topic. Kept as text so it survives a restart. */
private object Page {
    fun show(key: String) = "show:$key"
    fun topic(name: String) = "topic:$name"
    const val ALL_TOPICS = "topics"
}

@Composable
fun QueuecumberApp(model: AppModel) {
    QueuecumberTheme {
        var tab by rememberSaveable { mutableStateOf(Tab.UpNext) }
        // The pages opened from the current tab, the top one last. Switching tabs starts over.
        var pages by rememberSaveable { mutableStateOf(listOf<String>()) }
        val open = { page: String -> pages = pages + page }
        val back = { pages = pages.dropLast(1) }
        var nowPlaying by rememberSaveable { mutableStateOf(false) }
        var addingShow by rememberSaveable { mutableStateOf(false) }
        val snackbar = remember { SnackbarHostState() }
        val resources = LocalResources.current
        val short = isShortWindow()
        val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        LaunchedEffect(model.problem) {
            val problem = model.problem ?: return@LaunchedEffect
            // Cleared once shown: clearing it first would change this effect's key and cancel the snackbar.
            snackbar.showSnackbar(resources.getString(problem))
            model.problemShown()
        }
        BackHandler(enabled = pages.isNotEmpty() && !nowPlaying) { back() }
        BackHandler(enabled = nowPlaying) { nowPlaying = false }
        BackHandler(enabled = addingShow) { addingShow = false }

        Box(Modifier.fillMaxSize()) {
            Scaffold(
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    Column {
                        MiniPlayer(model) { nowPlaying = true }
                        // In a short window, lower and without the labels.
                        NavigationBar(if (short) Modifier.height(48.dp + bottomInset) else Modifier) {
                            for (entry in Tab.entries) {
                                val label = stringResource(entry.label)
                                NavigationBarItem(
                                    selected = tab == entry,
                                    onClick = {
                                        pages = emptyList()
                                        tab = entry
                                    },
                                    icon = { Icon(painterResource(entry.icon), if (short) label else null) },
                                    label = if (short) null else ({ Text(label) }),
                                    modifier = Modifier.testTag("tab:" + entry.name),
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    val page = pages.lastOrNull()
                    when {
                        page == Page.ALL_TOPICS -> AllTopicsScreen(model, onOpenTopic = { open(Page.topic(it)) }, onBack = back)
                        page != null && page.startsWith("topic:") -> TopicScreen(model, page.removePrefix("topic:"), onBack = back)
                        page != null && page.startsWith("show:") -> ShowScreen(model, page.removePrefix("show:"), onBack = back)
                        tab == Tab.UpNext -> UpNextScreen(model, onAddShow = { addingShow = true })
                        tab == Tab.Latest -> LatestScreen(model)
                        tab == Tab.Library -> LibraryScreen(model, onAddShow = { addingShow = true }, onOpenShow = { open(Page.show(it)) })
                        else -> ProfileScreen(model, onOpenTopic = { open(Page.topic(it)) }, onAllTopics = { open(Page.ALL_TOPICS) })
                    }
                }
            }
            AnimatedVisibility(
                visible = nowPlaying && model.player.current != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                NowPlayingScreen(
                    model,
                    onClose = { nowPlaying = false },
                    // The series' page under the player, which slides away: picking an episode there plays it.
                    onOpenSeries = { key ->
                        if (pages.lastOrNull() != Page.show(key)) open(Page.show(key))
                        nowPlaying = false
                    },
                )
            }
            if (addingShow) AddShowScreen(model) { addingShow = false }
            // A series someone shared, opened from its queuecumber.dk/share link.
            model.sharedSeries?.let { shared ->
                BackHandler { model.sharedSeriesClosed() }
                SeriesPreviewScreen(model, shared) { model.sharedSeriesClosed() }
            }
            // Above every screen, so a problem shows wherever you are, and above the mini player, so it doesn't take its taps.
            val above = (if (model.player.current != null) 160.dp else 96.dp) - (if (short) 32.dp else 0.dp)
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = above))
        }
    }
}
