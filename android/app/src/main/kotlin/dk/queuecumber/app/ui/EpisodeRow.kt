// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.queuecumber.app.R
import dk.queuecumber.core.feeds.ShareLinks
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.DownloadState
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.PlayState
import dk.queuecumber.core.storage.Podcast
import dk.queuecumber.core.storage.QueuePlacement

/** One entry of a row's menu. */
data class RowAction(val label: String, @param:DrawableRes val icon: Int, val destructive: Boolean = false, val run: () -> Unit)

/**
 * An episode in a list: artwork, title, show and a detail line, how far
 * you've got, and whether it's on the device. Tap to play; the ⋮ menu has
 * everything else.
 */
@Composable
fun EpisodeRow(
    episode: Episode,
    showTitle: String,
    artwork: String?,
    detail: String?,
    download: DownloadRecord?,
    playState: PlayState?,
    isCurrent: Boolean,
    actions: List<RowAction>,
    onPlay: () -> Unit,
    waitingForWiFi: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    val played = playState?.completedAt != null
    ListItem(
        modifier = Modifier.testTag("episode:" + episode.key).clickableRow(onPlay),
        leadingContent = { Artwork(artwork, 56.dp) },
        overlineContent = { Text(showTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        headlineContent = {
            Text(
                episode.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.SemiBold else null,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Unspecified,
            )
        },
        supportingContent = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DownloadMark(download, waitingForWiFi)
                    if (played) {
                        Icon(
                            painterResource(R.drawable.ic_check_circle), stringResource(R.string.played),
                            modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    detail?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                val duration = episode.duration
                val position = playState?.position ?: 0.0
                if (!played && duration != null && duration > 0 && position > 0) {
                    Spacer(Modifier.size(4.dp))
                    LinearProgressIndicator(
                        progress = { (position / duration).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.width(120.dp),
                        drawStopIndicator = {},
                    )
                }
            }
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    for (action in actions) {
                        val tint = if (action.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        DropdownMenuItem(
                            text = { Text(action.label, color = tint) },
                            leadingIcon = { Icon(painterResource(action.icon), null, tint = tint) },
                            onClick = {
                                menu = false
                                action.run()
                            },
                        )
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(),
    )
}

@Composable
private fun DownloadMark(download: DownloadRecord?, waitingForWiFi: Boolean) {
    val (icon, label, tint) = when (download?.state) {
        DownloadState.Done -> Triple(R.drawable.ic_download_done, R.string.downloaded, MaterialTheme.colorScheme.primary)
        // Held back until Wi-Fi (AppModel.waitsForWiFi): not shown as running.
        DownloadState.Queued, DownloadState.Downloading ->
            if (waitingForWiFi) {
                Triple(R.drawable.ic_wifi, R.string.waiting_for_wifi, MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Triple(R.drawable.ic_download, R.string.downloading, MaterialTheme.colorScheme.onSurfaceVariant)
            }
        DownloadState.Failed -> Triple(R.drawable.ic_error, R.string.download_failed, MaterialTheme.colorScheme.error)
        DownloadState.Expired, null -> return
    }
    val text = stringResource(label)
    Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(14.dp).semantics { contentDescription = text })
}

/**
 * A row you can swipe: right for [start] (Play Next), left for [end]
 * (Skip). The row springs back; the action runs once the swipe is through.
 */
@Composable
fun SwipeRow(start: RowAction?, end: RowAction?, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    // Once the swipe has gone through: run its action and spring back.
    LaunchedEffect(state.currentValue) {
        when (state.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> start?.run?.invoke()
            SwipeToDismissBoxValue.EndToStart -> end?.run?.invoke()
            SwipeToDismissBoxValue.Settled -> return@LaunchedEffect
        }
        state.snapTo(SwipeToDismissBoxValue.Settled)
    }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = start != null,
        enableDismissFromEndToStart = end != null,
        backgroundContent = {
            val action = when (state.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd -> start
                SwipeToDismissBoxValue.EndToStart -> end
                SwipeToDismissBoxValue.Settled -> null
            }
            val color = when {
                action == null -> Color.Transparent
                action.destructive -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.primaryContainer
            }
            Row(
                modifier = Modifier.fillMaxSize().background(color).padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart) Arrangement.End else Arrangement.Start,
            ) {
                if (action != null) {
                    Icon(painterResource(action.icon), null)
                    Spacer(Modifier.width(8.dp))
                    Text(action.label)
                }
            }
        },
        content = { content() },
    )
}

/** The menu every episode row has. [inQueue] adds Skip and Less From This Series. */
@Composable
fun episodeActions(model: AppModel, episode: Episode, source: ListeningSource, inQueue: Boolean): List<RowAction> {
    val context = LocalContext.current
    val snapshot = model.snapshot
    val download = snapshot.downloads[episode.key]
    val played = snapshot.playStates[episode.key]?.completedAt != null
    val show = snapshot.shows[episode.podcastKey]
    val strings = ActionStrings(context)
    return buildList {
        add(RowAction(strings.play, R.drawable.ic_play_arrow) { model.play(episode.key, source) })
        add(RowAction(strings.playNext, R.drawable.ic_playlist_add) { model.addToQueue(episode.key, QueuePlacement.Next) })
        add(RowAction(strings.playLast, R.drawable.ic_queue_music) { model.addToQueue(episode.key, QueuePlacement.Last) })
        if (download?.state == DownloadState.Done || download?.state == DownloadState.Downloading || download?.state == DownloadState.Queued) {
            add(RowAction(strings.removeDownload, R.drawable.ic_delete) { model.deleteDownload(episode.key) })
        } else {
            add(RowAction(strings.download, R.drawable.ic_download) { model.download(episode.key) })
        }
        if (played) {
            add(RowAction(strings.markUnplayed, R.drawable.ic_check_circle) { model.markPlayed(episode.key, false) })
        } else {
            add(RowAction(strings.markPlayed, R.drawable.ic_check_circle) { model.markPlayed(episode.key, true) })
        }
        shareLink(episode, show)?.let { link ->
            add(RowAction(strings.share, R.drawable.ic_share) { share(context, shareText(episode, show), link) })
        }
        if (inQueue) {
            add(RowAction(strings.skip, R.drawable.ic_skip_next) { model.skipEpisode(episode.key) })
            add(RowAction(strings.less, R.drawable.ic_thumb_down, destructive = true) { model.lessFromShow(episode.key) })
        }
    }
}

/** Play Next, for a swipe to the right. */
@Composable
fun playNextAction(model: AppModel, episode: Episode) =
    RowAction(stringResource(R.string.play_next), R.drawable.ic_playlist_add) { model.addToQueue(episode.key, QueuePlacement.Next) }

/** Skip This Episode, for a swipe to the left in Up Next. */
@Composable
fun skipAction(model: AppModel, episode: Episode) =
    RowAction(stringResource(R.string.skip_episode), R.drawable.ic_skip_next) { model.skipEpisode(episode.key) }

private class ActionStrings(context: Context) {
    val play = context.getString(R.string.play)
    val playNext = context.getString(R.string.play_next)
    val playLast = context.getString(R.string.play_last)
    val download = context.getString(R.string.download)
    val removeDownload = context.getString(R.string.remove_download)
    val markPlayed = context.getString(R.string.mark_played)
    val markUnplayed = context.getString(R.string.mark_unplayed)
    val share = context.getString(R.string.share)
    val skip = context.getString(R.string.skip_episode)
    val less = context.getString(R.string.less_from_series)
}

/**
 * The share page on queuecumber.dk, with the episode named and linked; for
 * a private feed the episode's own web page, never a link with its login
 * or token (see ShareLinks).
 */
fun shareLink(episode: Episode, show: Podcast?): String? {
    show ?: return null
    val own = ShareLinks.episode(episode.link, episode.enclosureUrl, show.feedUrl)
    return ShareLinks.page(ShareLinks.Shared(show.feedUrl, show.title, episode.title, own)) ?: own
}

/** "Series: Episode", above the link. */
fun shareText(episode: Episode, show: Podcast?): String = show?.let { "${it.title}: ${episode.title}" } ?: episode.title

/** The share page for a series, or for a private feed its website. */
fun shareLink(show: Podcast): String? =
    ShareLinks.page(ShareLinks.Shared(show.feedUrl, show.title)) ?: ShareLinks.show(show.websiteUrl, show.feedUrl)

/** Hands [text] and [link] to the app the user picks. */
fun share(context: Context, text: String, link: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, text)
        putExtra(Intent.EXTRA_TEXT, "$text\n$link")
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** The row's own tap target, filling its width. */
fun Modifier.clickableRow(onClick: () -> Unit): Modifier = fillMaxWidth().clickable(onClick = onClick)
