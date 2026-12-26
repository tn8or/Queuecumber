// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.queuecumber.app.R
import dk.queuecumber.core.storage.ListeningSource

/** The newest episodes of every show, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LatestScreen(model: AppModel) {
    Column {
        TopAppBar(title = { Text(stringResource(R.string.latest)) })
        RefreshableList(
            model,
            isEmpty = model.snapshot.latest.isEmpty(),
            emptyTitle = stringResource(R.string.empty_latest_title),
            emptyText = stringResource(R.string.empty_latest_text),
        ) {
            episodeRows(model, model.snapshot.latest, ListeningSource.Latest, inQueue = false)
        }
    }
}
