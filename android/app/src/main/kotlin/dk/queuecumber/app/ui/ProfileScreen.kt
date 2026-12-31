// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.content.Intent
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.app.R
import dk.queuecumber.app.settings.Settings
import dk.queuecumber.core.search.SearchProvider
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.HeardTopic
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.PlayState
import dk.queuecumber.core.topics.TaggingPace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Topics shown before "All Topics" (ProfileView.swift). */
private const val SHOWN_TOPICS = 8

/**
 * The Profile tab (ProfileView.swift): the topics of what you've played,
 * to find more about them, and every setting. Both stay on this device.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(model: AppModel, onOpenTopic: (String) -> Unit, onAllTopics: () -> Unit) {
    Column {
        TopAppBar(title = { Text(stringResource(R.string.profile)) })
        LazyColumn(Modifier.fillMaxSize().testTag("list")) {
            val heard = model.snapshot.heardTopics
            // Only what you come back to: one episode's topics are in All Topics.
            val confirmed = heard.filter { it.isConfirmed }
            header(R.string.your_topics)
            if (heard.isEmpty()) {
                item { Footnote(stringResource(R.string.no_topics_heard)) }
            } else if (confirmed.isEmpty()) {
                item { Footnote(stringResource(R.string.no_confirmed_topics)) }
            }
            topicRows(confirmed.take(SHOWN_TOPICS), onOpenTopic)
            if (heard.size > minOf(confirmed.size, SHOWN_TOPICS)) {
                item {
                    ListItem(
                        modifier = Modifier.clickableRow(onAllTopics),
                        headlineContent = { Text(stringResource(R.string.all_topics)) },
                        trailingContent = { Badge { Text(heard.size.toString()) } },
                    )
                }
            }
            item { Footnote(stringResource(R.string.your_topics_footer)) }

            settingsSections(model)
        }
    }
}

/**
 * Every topic you've heard: those of several episodes, then those only one
 * episode had, each most recent first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllTopicsScreen(model: AppModel, onOpenTopic: (String) -> Unit, onBack: () -> Unit) {
    val (confirmed, once) = model.snapshot.heardTopics.partition { it.isConfirmed }
    Column {
        TopAppBar(title = { Text(stringResource(R.string.your_topics)) }, navigationIcon = { BackButton(onBack) })
        LazyColumn(Modifier.fillMaxSize().testTag("allTopics")) {
            if (confirmed.isNotEmpty()) {
                header(R.string.in_several_episodes)
                topicRows(confirmed, onOpenTopic)
            }
            if (once.isNotEmpty()) {
                header(R.string.in_one_episode)
                topicRows(once, onOpenTopic)
            }
        }
    }
}

private fun LazyListScope.topicRows(topics: List<HeardTopic>, onOpenTopic: (String) -> Unit) {
    items(topics, key = { "topic:" + it.topic }) { topic ->
        ListItem(
            modifier = Modifier.testTag("topic:" + topic.topic).clickableRow { onOpenTopic(topic.topic) },
            headlineContent = { Text(topic.topic) },
            supportingContent = {
                val lastHeard = topic.lastHeard
                Text(
                    if (lastHeard != null) stringResource(R.string.reason_last_heard, Format.ago(lastHeard))
                    else stringResource(R.string.from_other_devices),
                )
            },
            // How many episodes you've played with it, here.
            trailingContent = { if (topic.episodeCount > 0) Badge { Text(topic.episodeCount.toString()) } },
        )
    }
}

/** One topic: the episodes of your shows about it, found on this device. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicScreen(model: AppModel, topic: String, onBack: () -> Unit) {
    val page by produceState<Triple<List<Episode>, Map<String, DownloadRecord>, Map<String, PlayState>>?>(null, topic, model.snapshot) {
        value = withContext(Dispatchers.IO) { model.topicPage(topic) }
    }
    Column {
        TopAppBar(
            title = { Text(topic, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { BackButton(onBack) },
        )
        val (episodes, downloads, states) = page ?: Triple(emptyList(), emptyMap(), emptyMap())
        RefreshableList(
            model,
            isEmpty = page != null && episodes.isEmpty(),
            emptyTitle = stringResource(R.string.no_topic_episodes),
            emptyText = "",
        ) {
            header(R.string.topic_episodes)
            // Like the Topics list: picking it over the queue.
            pageRows(model, episodes, downloads, states, ListeningSource.Latest)
        }
    }
}

/** Rows for a page (a show or a topic) that reads its own download and play states. */
fun LazyListScope.pageRows(
    model: AppModel,
    episodes: List<Episode>,
    downloads: Map<String, DownloadRecord>,
    states: Map<String, PlayState>,
    source: ListeningSource,
) {
    items(episodes, key = { it.key }) { episode ->
        val snapshot = model.snapshot
        SwipeRow(start = playNextAction(model, episode), end = null) {
            EpisodeRow(
                episode = episode,
                showTitle = snapshot.showTitle(episode.podcastKey),
                artwork = snapshot.artwork(episode),
                detail = episodeDetail(episode),
                download = downloads[episode.key] ?: snapshot.downloads[episode.key],
                playState = states[episode.key] ?: snapshot.playStates[episode.key],
                isCurrent = model.player.current?.key == episode.key,
                actions = episodeActions(model, episode, source, inQueue = false),
                onPlay = { model.play(episode.key, source) },
                waitingForWiFi = model.waitsForWiFi(downloads[episode.key] ?: snapshot.downloads[episode.key]),
            )
        }
    }
}

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) }
}

/** The settings (SettingsSections.swift), as rows in the Profile list. */
private fun LazyListScope.settingsSections(model: AppModel) {
    header(R.string.playback)
    item {
        val settings = model.playbackSettings
        SwitchRow(stringResource(R.string.autoplay), settings.autoplay, "setting:autoplay") { on ->
            model.updatePlayback { it.copy(autoplay = on) }
        }
        val seconds = @Composable { value: Int -> pluralStringResource(R.plurals.seconds, value, value) }
        ChoiceRow(stringResource(R.string.skip_back_setting), Settings.skipChoices, settings.skipBack.toInt(), seconds) { value ->
            model.updatePlayback { it.copy(skipBack = value.toDouble()) }
        }
        ChoiceRow(stringResource(R.string.skip_forward_setting), Settings.skipChoices, settings.skipForward.toInt(), seconds) { value ->
            model.updatePlayback { it.copy(skipForward = value.toDouble()) }
        }
        SwitchRow(stringResource(R.string.buttons_skip_episodes), settings.buttonsSkipEpisodes, "setting:buttonsSkipEpisodes") { on ->
            model.updatePlayback { it.copy(buttonsSkipEpisodes = on) }
        }
    }

    header(R.string.downloads)
    item {
        val context = LocalContext.current
        val settings = model.downloadSettings
        SwitchRow(stringResource(R.string.auto_download), settings.autoDownload, "setting:autoDownload") { on ->
            model.updateDownloads { it.copy(autoDownload = on) }
        }
        SwitchRow(stringResource(R.string.wifi_only), settings.wifiOnly, "setting:wifiOnly") { on ->
            model.updateDownloads { it.copy(wifiOnly = on) }
        }
        ChoiceRow(
            stringResource(R.string.storage_limit), Settings.capChoices, settings.capBytes,
            { bytes -> Formatter.formatShortFileSize(context, bytes) },
        ) { bytes -> model.updateDownloads { it.copy(capBytes = bytes) } }
        ChoiceRow(
            stringResource(R.string.keep_manual), Settings.keepChoices, settings.keepManualDays,
            { days -> if (days == null) stringResource(R.string.until_played) else pluralStringResource(R.plurals.days, days, days) },
        ) { days -> model.updateDownloads { it.copy(keepManualDays = days) } }
        Footnote(pluralStringResource(R.plurals.downloads_footer, settings.queueDepth, settings.queueDepth))
    }

    header(R.string.search)
    item {
        val provider = model.searchProvider
        val name = @Composable { p: SearchProvider -> stringResource(p.label()) }
        ChoiceRow(stringResource(R.string.search_with), SearchProvider.entries, provider, name, model::chooseSearchProvider)
        Footnote(
            if (model.searchAvailable(provider)) {
                stringResource(R.string.search_setting_footer, name(provider))
            } else {
                stringResource(R.string.search_not_available_short, name(provider))
            },
        )
    }

    header(R.string.sync_devices)
    item { SyncSection(model) }

    header(R.string.your_series)
    item {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val data = model.exportOpml()
                withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(data) } }
                }
            }
        }
        ListItem(
            modifier = Modifier.testTag("exportOpml").clickableRow { exporter.launch("Queuecumber.opml") },
            leadingContent = { Icon(painterResource(R.drawable.ic_share), null) },
            headlineContent = { Text(stringResource(R.string.export_opml)) },
        )
        Footnote(stringResource(R.string.export_footer))
    }

    header(R.string.topics_setting)
    item {
        val method = if (model.topicsFromModel) R.string.topics_model else R.string.topics_words
        ListItem(headlineContent = { Text(stringResource(R.string.found_with)) }, trailingContent = { Text(stringResource(method)) })
        if (model.topicModel.saysOnItsWay(foundWithModel = model.topicsFromModel)) {
            ListItem(
                modifier = Modifier.testTag("topicModelOnItsWay"),
                headlineContent = { Text(stringResource(R.string.topics_model_on_its_way), color = MaterialTheme.colorScheme.onSurfaceVariant) },
            )
        }
        ListItem(
            headlineContent = { Text(stringResource(R.string.episodes_with_topics)) },
            trailingContent = {
                // "312 of 1197" until it's all of them.
                val progress = model.topicProgress
                val text = when {
                    progress == null -> model.snapshot.taggedEpisodes.toString()
                    progress.tagged < progress.total -> stringResource(R.string.count_of_total, progress.tagged, progress.total)
                    else -> progress.total.toString()
                }
                Text(text, modifier = Modifier.testTag("taggedEpisodes"))
            },
        )
        model.topicWait?.let { wait ->
            val reason = if (wait == TaggingPace.Reason.Warm) R.string.topics_wait_warm else R.string.topics_wait_power_saver
            ListItem(headlineContent = { Text(stringResource(reason), color = MaterialTheme.colorScheme.onSurfaceVariant) })
        }
        ListItem(
            modifier = Modifier.testTag("findTopicsAgain").clickableRow { model.retagTopics() },
            headlineContent = { Text(stringResource(R.string.find_topics_again), color = MaterialTheme.colorScheme.primary) },
        )
        // Gemini Nano runs only while the app is open; word analysis also while charging.
        Footnote(stringResource(if (model.topicsFromModel) R.string.topics_footer else R.string.topics_footer_charging))
    }

    header(R.string.about)
    item {
        val context = LocalContext.current
        val app = context.applicationContext as QueuecumberApplication
        ListItem(headlineContent = { Text(stringResource(R.string.version)) }, trailingContent = { Text(app.appVersion) })
        LinkRow(stringResource(R.string.privacy_policy), "https://queuecumber.dk/privacy.html")
        LinkRow(stringResource(R.string.source_code), "https://github.com/tn8or/QueueCumber")
    }
}

private fun LazyListScope.header(label: Int) {
    item(key = "header:$label") {
        Column {
            HorizontalDivider()
            Text(
                stringResource(label),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
            )
        }
    }
}

@Composable
internal fun Footnote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.testTag(tag).clickableRow { onChange(!checked) },
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    )
}

@Composable
private fun <T> ChoiceRow(label: String, choices: List<T>, selected: T, name: @Composable (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ListItem(
            modifier = Modifier.clickableRow { open = true },
            headlineContent = { Text(label) },
            trailingContent = { Text(name(selected), color = MaterialTheme.colorScheme.primary) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (choice in choices) {
                DropdownMenuItem(
                    text = { Text(name(choice)) },
                    trailingIcon = if (choice == selected) ({ Icon(painterResource(R.drawable.ic_check_circle), null) }) else null,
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
private fun LinkRow(label: String, url: String) {
    val context = LocalContext.current
    ListItem(
        modifier = Modifier.clickableRow {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
        headlineContent = { Text(label, color = MaterialTheme.colorScheme.primary) },
    )
}
