// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.queuecumber.app.R
import dk.queuecumber.core.queue.ListPick
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.ListeningSource

/** Up Next's three lists (UpNextView.swift): the queue, then episodes about topics you like, then shows you haven't heard lately. */
enum class UpNextMode(val label: Int) {
    Series(R.string.mode_series),
    Topics(R.string.mode_topics),
    Suggestions(R.string.mode_suggestions),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpNextScreen(model: AppModel, onAddShow: () -> Unit) {
    var mode by rememberSaveable { mutableStateOf(UpNextMode.Series) }
    val picker = @Composable {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            UpNextMode.entries.forEachIndexed { index, entry ->
                SegmentedButton(
                    selected = mode == entry,
                    onClick = { mode = entry },
                    shape = SegmentedButtonDefaults.itemShape(index, UpNextMode.entries.size),
                    label = { Text(stringResource(entry.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
    Screen(
        stringResource(R.string.up_next),
        actions = {
            IconButton(onClick = onAddShow) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_series)) }
        },
    ) {
        // In a short window it scrolls with the list instead of taking a row's place.
        val scrolling = picker.takeIf { isShortWindow() }
        if (scrolling == null) picker()
        val snapshot = model.snapshot
        when (mode) {
            UpNextMode.Series -> RefreshableList(
                model,
                isEmpty = snapshot.queue.isEmpty(),
                emptyTitle = stringResource(R.string.empty_queue_title),
                emptyText = stringResource(R.string.empty_queue_text),
                header = scrolling,
            ) {
                episodeRows(model, snapshot.queue, ListeningSource.UpNext, inQueue = true)
            }
            UpNextMode.Topics -> PickList(
                model, snapshot.topics,
                stringResource(R.string.empty_topics_title), stringResource(R.string.empty_topics_text), scrolling,
            )
            UpNextMode.Suggestions -> PickList(
                model, snapshot.suggestions,
                stringResource(R.string.empty_suggestions_title), stringResource(R.string.empty_suggestions_text), scrolling,
            )
        }
    }
}

@Composable
private fun PickList(model: AppModel, picks: List<ListPick>, emptyTitle: String, emptyText: String, header: (@Composable () -> Unit)?) {
    val snapshot = model.snapshot
    val episodes = picks.mapNotNull { snapshot.listEpisodes[it.episodeKey] }
    val reasons = picks.associateBy { it.episodeKey }
    RefreshableList(model, isEmpty = episodes.isEmpty(), emptyTitle = emptyTitle, emptyText = emptyText, header = header) {
        episodeRows(model, episodes, ListeningSource.UpNext, inQueue = false, detail = { episode -> reason(reasons[episode.key], episode) })
    }
}

/** Why the episode is on the list (UpNextView.swift's `reason`). */
@Composable
private fun reason(pick: ListPick?, episode: Episode): String? = when (pick?.kind) {
    ListPick.Kind.Topic -> pick.topic?.let { stringResource(R.string.reason_topic, it) }
    ListPick.Kind.NewShow -> stringResource(R.string.reason_new_show)
    ListPick.Kind.NotHeardLately -> pick.lastHeard?.let { stringResource(R.string.reason_last_heard, Format.ago(it)) }
    null -> episodeDetail(episode)
}
