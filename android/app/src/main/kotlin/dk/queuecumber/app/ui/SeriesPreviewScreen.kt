// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.queuecumber.app.R
import dk.queuecumber.core.feeds.FeedUrl
import dk.queuecumber.core.feeds.Keys
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.search.SearchResult
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException

/** How many of the newest episodes are listed. */
private const val RECENT_COUNT = 5

/**
 * A series found by search, or shared by someone, shown before subscribing
 * (SearchResultView.swift): its artwork, description and newest episodes,
 * read from its own feed, with a Subscribe button.
 *
 * The feed and artwork are fetched only when this opens, from the
 * publisher's own server, as subscribing would. Nothing is stored until
 * the user subscribes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesPreviewScreen(model: AppModel, result: SearchResult, onClose: () -> Unit) {
    var feed by remember(result.feedUrl) { mutableStateOf<ParsedFeed?>(null) }
    var loadFailed by remember(result.feedUrl) { mutableStateOf(false) }
    var subscribing by remember { mutableStateOf(false) }
    var allDescription by remember { mutableStateOf(false) }
    LaunchedEffect(result.feedUrl) {
        try {
            feed = model.previewFeed(result.feedUrl)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        }
    }
    val key = runCatching { Keys.podcastKey(FeedUrl.normalise(result.feedUrl)) }.getOrNull()
    val subscribed = key != null && model.snapshot.subscriptions.any { it.key == key }
    val loaded = feed
    val recent = loaded?.episodes.orEmpty().sortedByDescending { it.publishedAt ?: Long.MIN_VALUE }.take(RECENT_COUNT)

    Surface(Modifier.fillMaxSize().testTag("seriesPreview")) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopAppBar(
                title = { Text(result.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
            )
            LazyColumn(Modifier.fillMaxSize().testTag("seriesPreview.list")) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Artwork(loaded?.artworkUrl ?: result.artworkUrl, 140.dp)
                        Text(
                            loaded?.title ?: result.title, style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        )
                        (loaded?.author ?: result.author)?.let {
                            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                        when {
                            subscribed -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("preview.subscribed")) {
                                Icon(painterResource(R.drawable.ic_check_circle), null, tint = MaterialTheme.colorScheme.primary)
                                Text(stringResource(R.string.subscribed), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp))
                            }
                            subscribing -> CircularProgressIndicator(Modifier.size(32.dp))
                            else -> Button(
                                onClick = {
                                    subscribing = true
                                    model.subscribe(result.feedUrl) { subscribing = false }
                                },
                                modifier = Modifier.testTag("preview.subscribe"),
                            ) {
                                Icon(painterResource(R.drawable.ic_add), null)
                                Text(stringResource(R.string.subscribe), modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
                loaded?.description?.let { description ->
                    item {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                description,
                                maxLines = if (allDescription) Int.MAX_VALUE else 6,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("preview.description"),
                            )
                            if (!allDescription && description.length > 240) {
                                TextButton(onClick = { allDescription = true }) { Text(stringResource(R.string.more_text)) }
                            }
                        }
                    }
                }
                when {
                    loaded == null && !loadFailed -> item {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp))
                            Text(stringResource(R.string.loading), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                    loadFailed -> item {
                        Text(
                            stringResource(R.string.preview_failed),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                if (loaded != null && loaded.episodes.isNotEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.newest_episodes), style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                        )
                    }
                    // By position: a feed may repeat a guid.
                    itemsIndexed(recent) { _, episode ->
                        ListItem(
                            headlineContent = { Text(episode.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = details(episode)?.let { { Text(it) } },
                        )
                    }
                    item {
                        Text(
                            pluralStringResource(R.plurals.episode_count, loaded.episodes.size, loaded.episodes.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

/** "12 Dec 2026 · 45 min", from what the feed gives. */
@Composable
private fun details(episode: ParsedEpisode): String? {
    val hours = stringResource(R.string.unit_hours)
    val minutes = stringResource(R.string.unit_minutes)
    return listOfNotNull(
        episode.publishedAt?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it * 1000)) },
        episode.duration?.takeIf { it > 0 }?.let { Format.length(it, hours, minutes) },
    ).joinToString(" · ").ifEmpty { null }
}
