// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dk.queuecumber.app.R
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.ListeningSource

/** A list you can pull down to check the feeds, with a message when it's empty. [header] scrolls with it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshableList(
    model: AppModel,
    isEmpty: Boolean,
    emptyTitle: String,
    emptyText: String,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    PullToRefreshBox(isRefreshing = model.isRefreshing, onRefresh = model::refresh, modifier = modifier.fillMaxSize()) {
        if (isEmpty && model.snapshot.loaded) {
            // Scrollable, so pulling down works on an empty list too.
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .then(if (header == null) Modifier.padding(32.dp) else Modifier.padding(bottom = 32.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = if (header == null) Arrangement.Center else Arrangement.Top,
            ) {
                header?.invoke()
                Text(emptyTitle, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text(
                    emptyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        } else {
            val state = rememberLazyListState()
            // The list stays at the row it shows, so a header that comes with folding would be out of sight above the top.
            var hadHeader by remember { mutableStateOf(header != null) }
            if (hadHeader != (header != null)) {
                if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0)
                hadHeader = header != null
            }
            LazyColumn(modifier = Modifier.fillMaxSize().testTag("list"), state = state, contentPadding = PaddingValues(bottom = 8.dp)) {
                header?.let { item(key = "listHeader") { it() } }
                content()
            }
        }
    }
}

/** "2 hours ago · 45 min". */
@Composable
fun episodeDetail(episode: Episode): String {
    val hours = stringResource(R.string.unit_hours)
    val minutes = stringResource(R.string.unit_minutes)
    return listOfNotNull(
        episode.publishedAt?.let { Format.ago(it) },
        episode.duration?.takeIf { it > 0 }?.let { Format.length(it, hours, minutes) },
    ).joinToString(" · ")
}

/** Episode rows, each swipeable: right for Play Next, left for Skip (Up Next only). */
fun LazyListScope.episodeRows(
    model: AppModel,
    episodes: List<Episode>,
    source: ListeningSource,
    inQueue: Boolean,
    detail: @Composable (Episode) -> String? = { episodeDetail(it) },
) {
    items(episodes, key = { it.key }) { episode ->
        val snapshot = model.snapshot
        SwipeRow(
            start = playNextAction(model, episode),
            end = if (inQueue) skipAction(model, episode) else null,
        ) {
            EpisodeRow(
                episode = episode,
                showTitle = snapshot.showTitle(episode.podcastKey),
                artwork = snapshot.artwork(episode),
                detail = detail(episode),
                download = snapshot.downloads[episode.key],
                playState = snapshot.playStates[episode.key],
                isCurrent = model.player.current?.key == episode.key,
                actions = episodeActions(model, episode, source, inQueue),
                onPlay = { model.play(episode.key, source) },
                waitingForWiFi = model.waitsForWiFi(snapshot.downloads[episode.key]),
            )
        }
    }
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { content() }
}
