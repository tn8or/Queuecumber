// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.queuecumber.app.R
import dk.queuecumber.core.feeds.ShareLinks
import dk.queuecumber.core.storage.DownloadPolicy
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.PlayState
import dk.queuecumber.core.storage.Podcast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The shows you follow, by title. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(model: AppModel, onAddShow: () -> Unit, onOpenShow: (String) -> Unit) {
    Column {
        TopAppBar(
            title = { Text(stringResource(R.string.library)) },
            actions = {
                IconButton(onClick = onAddShow) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_series)) }
            },
        )
        val shows = model.snapshot.subscriptions
        RefreshableList(
            model,
            isEmpty = shows.isEmpty(),
            emptyTitle = stringResource(R.string.empty_library_title),
            emptyText = stringResource(R.string.empty_library_text),
        ) {
            items(shows, key = { it.key }) { show ->
                ListItem(
                    modifier = Modifier.testTag("show:" + show.key).clickableRow { onOpenShow(show.key) },
                    leadingContent = { Artwork(show.artworkUrl, 56.dp) },
                    headlineContent = { Text(show.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = show.author?.let { author -> { Text(author, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                )
            }
        }
    }
}

/** One show: its episodes, newest first, and what you can set for it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShowScreen(model: AppModel, podcastKey: String, onBack: () -> Unit) {
    val show = model.snapshot.shows[podcastKey]
    // Read again whenever the lists are (a refresh, a download, a played episode).
    val page by produceState<Triple<List<Episode>, Map<String, DownloadRecord>, Map<String, PlayState>>?>(null, podcastKey, model.snapshot) {
        value = withContext(Dispatchers.IO) { model.showPage(podcastKey) }
    }
    var confirmUnsubscribe by remember { mutableStateOf(false) }
    Column {
        TopAppBar(
            title = { Text(show?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) }
            },
        )
        if (show == null) return@Column
        val (episodes, downloads, states) = page ?: Triple(emptyList(), emptyMap(), emptyMap())
        // The show page has its own download and play states, so the rows read from a snapshot that has them.
        val local = model.snapshot.copy(downloads = model.snapshot.downloads + downloads, playStates = model.snapshot.playStates + states)
        RefreshableList(
            model,
            isEmpty = false,
            emptyTitle = "",
            emptyText = "",
        ) {
            item(key = "header") { ShowHeader(model, show, onUnsubscribe = { confirmUnsubscribe = true }) }
            if (page != null && episodes.isEmpty()) {
                item(key = "none") { Centered { Text(stringResource(R.string.no_episodes)) } }
            }
            items(episodes, key = { it.key }) { episode ->
                SwipeRow(start = playNextAction(model, episode), end = null) {
                    EpisodeRow(
                        episode = episode,
                        showTitle = show.title,
                        artwork = local.artwork(episode),
                        detail = episodeDetail(episode),
                        download = local.downloads[episode.key],
                        playState = local.playStates[episode.key],
                        isCurrent = model.player.current?.key == episode.key,
                        actions = episodeActions(model, episode, ListeningSource.Show, inQueue = false),
                        onPlay = { model.play(episode.key, ListeningSource.Show) },
                    )
                }
            }
        }
    }
    if (confirmUnsubscribe && show != null) {
        AlertDialog(
            onDismissRequest = { confirmUnsubscribe = false },
            title = { Text(stringResource(R.string.unsubscribe_title, show.title)) },
            text = { Text(stringResource(R.string.unsubscribe_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnsubscribe = false
                    model.unsubscribe(podcastKey)
                    onBack()
                }) { Text(stringResource(R.string.unsubscribe), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmUnsubscribe = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ShowHeader(model: AppModel, show: Podcast, onUnsubscribe: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(show.artworkUrl, 112.dp)
            Column(Modifier.weight(1f)) {
                Text(show.title, style = MaterialTheme.typography.titleLarge)
                show.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpeedMenu(show.playbackSpeed) { model.setShowSpeed(show.key, it) }
            DownloadPolicyMenu(show.downloadPolicy) { model.setDownloadPolicy(show.key, it) }
            ShareLinks.show(show.websiteUrl, show.feedUrl)?.let { link ->
                IconButton(onClick = { share(context, show.title, link) }) {
                    Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share))
                }
            }
        }
        OutlinedButton(onClick = onUnsubscribe, modifier = Modifier.padding(top = 4.dp)) {
            Text(stringResource(R.string.unsubscribe), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun SpeedMenu(speed: Double, onPick: (Double) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        FilledTonalButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_speed), null)
            Text(Format.speed(speed), modifier = Modifier.padding(start = 6.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (choice in Format.speeds) {
                DropdownMenuItem(
                    text = { Text(Format.speed(choice)) },
                    trailingIcon = if (choice == speed) ({ Icon(painterResource(R.drawable.ic_check_circle), null) }) else null,
                    onClick = {
                        open = false
                        onPick(choice)
                    },
                )
            }
        }
    }
}

@Composable
private fun DownloadPolicyMenu(policy: DownloadPolicy, onPick: (DownloadPolicy) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = @Composable { p: DownloadPolicy ->
        stringResource(
            when (p) {
                DownloadPolicy.FollowQueue -> R.string.policy_follow_queue
                DownloadPolicy.Always -> R.string.policy_always
                DownloadPolicy.Never -> R.string.policy_never
            },
        )
    }
    androidx.compose.foundation.layout.Box {
        FilledTonalButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_download), null)
            Text(label(policy), modifier = Modifier.padding(start = 6.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (choice in DownloadPolicy.entries) {
                DropdownMenuItem(
                    text = { Text(label(choice)) },
                    trailingIcon = if (choice == policy) ({ Icon(painterResource(R.drawable.ic_check_circle), null) }) else null,
                    onClick = {
                        open = false
                        onPick(choice)
                    },
                )
            }
        }
    }
}

/** Add a show by its feed address. (Search comes with the next part.) */
@Composable
fun AddShowDialog(model: AppModel, onDismiss: () -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val add = {
        if (address.isNotBlank() && !adding) {
            adding = true
            model.subscribe(address.trim()) { ok ->
                adding = false
                if (ok) onDismiss()
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!adding) onDismiss() },
        title = { Text(stringResource(R.string.add_series)) },
        text = {
            Column {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(stringResource(R.string.feed_address)) },
                    placeholder = { Text("https://") },
                    singleLine = true,
                    enabled = !adding,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add() }),
                    modifier = Modifier.fillMaxWidth().testTag("feedAddress"),
                )
                if (adding) CircularProgressIndicator(Modifier.padding(top = 16.dp).align(Alignment.CenterHorizontally))
            }
        },
        confirmButton = { TextButton(onClick = add, enabled = address.isNotBlank() && !adding) { Text(stringResource(R.string.add)) } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !adding) { Text(stringResource(R.string.cancel)) } },
    )
}
