// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import dk.queuecumber.core.search.SearchProvider
import kotlinx.coroutines.launch
import android.text.format.Formatter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import dk.queuecumber.app.drive.DriveProblem
import dk.queuecumber.app.drive.DriveSetup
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
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.HeardTopic
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.PlayState
import kotlinx.coroutines.Dispatchers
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
            supportingContent = { Text(stringResource(R.string.reason_last_heard, Format.ago(topic.lastHeard))) },
            // How many episodes you've played with it.
            trailingContent = { Badge { Text(topic.episodeCount.toString()) } },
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

    header(R.string.google_drive)
    item { DriveSection(model) }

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
        ListItem(
            headlineContent = { Text(stringResource(R.string.episodes_with_topics)) },
            trailingContent = { Text(model.snapshot.taggedEpisodes.toString(), modifier = Modifier.testTag("taggedEpisodes")) },
        )
        ListItem(
            modifier = Modifier.testTag("findTopicsAgain").clickableRow { model.retagTopics() },
            headlineContent = { Text(stringResource(R.string.find_topics_again), color = MaterialTheme.colorScheme.primary) },
        )
        Footnote(stringResource(R.string.topics_footer))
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

/** Sync through the user's own Google Drive (the iCloud section on iOS). */
@Composable
private fun DriveSection(model: AppModel) {
    val state = model.drive
    val step = model.driveStep
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        model.driveConsentDone(result.data)
    }
    LaunchedEffect(step) {
        if (step is DriveStep.Consent) consent.launch(IntentSenderRequest.Builder(step.screen).build())
    }
    var showingCode by remember { mutableStateOf(false) }
    var confirmingRemoval by remember { mutableStateOf(false) }

    ListItem(
        modifier = Modifier.testTag("setting:drive").clickableRow {
            if (step != null) return@clickableRow
            if (state.enabled) model.turnOffDrive() else model.turnOnDrive()
        },
        headlineContent = { Text(stringResource(R.string.drive_sync)) },
        supportingContent = if (step != null) ({ Text(stringResource(R.string.drive_connecting)) }) else null,
        trailingContent = { Switch(checked = state.enabled, onCheckedChange = null, enabled = step == null) },
    )
    if (state.enabled) {
        SwitchRow(stringResource(R.string.drive_share_queue), state.shareQueue, "setting:driveShareQueue", model::shareQueueOnDrive)
    }
    val status = when (state.problem) {
        DriveProblem.SignIn -> stringResource(R.string.drive_problem_sign_in)
        DriveProblem.Key -> stringResource(R.string.drive_problem_key)
        DriveProblem.Removed -> stringResource(R.string.drive_problem_removed)
        DriveProblem.Offline -> stringResource(R.string.drive_problem_offline)
        DriveProblem.Failed -> stringResource(R.string.drive_problem_failed)
        null -> if (!state.enabled) null else state.lastSync?.let { stringResource(R.string.drive_last_sync, Format.ago(it)) }
            ?: stringResource(R.string.drive_not_synced)
    }
    if (status != null) {
        Text(
            status,
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.problem != null && state.problem != DriveProblem.Offline) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("driveStatus"),
        )
    }
    if (state.enabled && state.problem == DriveProblem.Key) {
        ListItem(
            modifier = Modifier.testTag("driveEnterCode").clickableRow(model::askForDriveCode),
            headlineContent = { Text(stringResource(R.string.drive_enter_code), color = MaterialTheme.colorScheme.primary) },
        )
    }
    if (state.enabled) {
        ListItem(
            modifier = Modifier.testTag("driveShowCode").clickableRow { showingCode = true },
            headlineContent = { Text(stringResource(R.string.drive_show_code), color = MaterialTheme.colorScheme.primary) },
        )
        ListItem(
            modifier = Modifier.testTag("driveRemove").clickableRow { confirmingRemoval = true },
            headlineContent = { Text(stringResource(R.string.drive_remove), color = MaterialTheme.colorScheme.error) },
        )
    }
    Footnote(stringResource(R.string.drive_footer))

    if (step is DriveStep.Code) DriveCodeDialog(step.error, model::enterDriveCode, model::cancelDriveSetup)
    if (showingCode) KeyCodeDialog(model) { showingCode = false }
    if (confirmingRemoval) {
        AlertDialog(
            onDismissRequest = { confirmingRemoval = false },
            title = { Text(stringResource(R.string.drive_remove_title)) },
            text = { Text(stringResource(R.string.drive_remove_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingRemoval = false
                        model.removeDriveData()
                    },
                    modifier = Modifier.testTag("driveRemoveConfirm"),
                ) { Text(stringResource(R.string.drive_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmingRemoval = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Asks for the code shown on another phone. */
@Composable
private fun DriveCodeDialog(error: DriveSetup?, onEnter: (String) -> Unit, onCancel: () -> Unit) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.drive_enter_code)) },
        text = {
            Column {
                Text(stringResource(R.string.drive_enter_code_text))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text(stringResource(R.string.drive_code_field)) },
                    isError = error != null,
                    supportingText = when (error) {
                        DriveSetup.BadCode -> ({ Text(stringResource(R.string.drive_code_bad)) })
                        DriveSetup.WrongCode -> ({ Text(stringResource(R.string.drive_code_wrong)) })
                        else -> null
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                    modifier = Modifier.padding(top = 12.dp).testTag("driveCode"),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onEnter(code) }, enabled = code.isNotBlank(), modifier = Modifier.testTag("driveCodeOk")) {
                Text(stringResource(R.string.drive_use_code))
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Shows this phone's key as a code, for another phone. */
@Composable
private fun KeyCodeDialog(model: AppModel, onClose: () -> Unit) {
    val code by produceState<String?>(null) { value = model.driveKeyCode() }
    val follows by produceState(true) { value = model.driveKeyFollows() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.drive_code_title)) },
        text = {
            Column {
                SelectionContainer {
                    Text(
                        code ?: "…",
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.testTag("driveKeyCode"),
                    )
                }
                Text(stringResource(R.string.drive_code_text), modifier = Modifier.padding(top = 12.dp))
                if (!follows) Text(stringResource(R.string.drive_code_not_backed_up), modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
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
private fun Footnote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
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
