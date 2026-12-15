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
import androidx.compose.foundation.layout.padding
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

/** The tabs (RootView.swift). Profile and its settings come with the next part. */
enum class Tab(val label: Int, val icon: Int) {
    UpNext(R.string.up_next, R.drawable.ic_queue_music),
    Latest(R.string.latest, R.drawable.ic_schedule),
    Library(R.string.library, R.drawable.ic_podcasts),
}

@Composable
fun QueuecumberApp(model: AppModel) {
    QueuecumberTheme {
        var tab by rememberSaveable { mutableStateOf(Tab.UpNext) }
        var openShow by rememberSaveable { mutableStateOf<String?>(null) }
        var nowPlaying by rememberSaveable { mutableStateOf(false) }
        var addingShow by rememberSaveable { mutableStateOf(false) }
        val snackbar = remember { SnackbarHostState() }
        val resources = LocalResources.current

        LaunchedEffect(model.problem) {
            val problem = model.problem ?: return@LaunchedEffect
            // Cleared once shown: clearing it first would change this effect's key and cancel the snackbar.
            snackbar.showSnackbar(resources.getString(problem))
            model.problemShown()
        }
        BackHandler(enabled = openShow != null && !nowPlaying) { openShow = null }
        BackHandler(enabled = nowPlaying) { nowPlaying = false }

        Box(Modifier.fillMaxSize()) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    Column {
                        MiniPlayer(model) { nowPlaying = true }
                        NavigationBar {
                            for (entry in Tab.entries) {
                                val label = stringResource(entry.label)
                                NavigationBarItem(
                                    selected = tab == entry,
                                    onClick = {
                                        if (tab == entry) openShow = null
                                        tab = entry
                                    },
                                    icon = { Icon(painterResource(entry.icon), null) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("tab:" + entry.name),
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    val show = openShow
                    when {
                        show != null && tab == Tab.Library -> ShowScreen(model, show) { openShow = null }
                        tab == Tab.UpNext -> UpNextScreen(model, onAddShow = { addingShow = true })
                        tab == Tab.Latest -> LatestScreen(model)
                        else -> LibraryScreen(model, onAddShow = { addingShow = true }, onOpenShow = { openShow = it })
                    }
                }
            }
            AnimatedVisibility(
                visible = nowPlaying && model.player.current != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                NowPlayingScreen(model) { nowPlaying = false }
            }
        }
        if (addingShow) AddShowDialog(model) { addingShow = false }
    }
}
