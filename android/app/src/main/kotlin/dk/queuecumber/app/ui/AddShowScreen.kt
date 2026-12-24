// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.queuecumber.app.R
import dk.queuecumber.core.feeds.FeedListImport
import dk.queuecumber.core.feeds.Keys
import dk.queuecumber.core.feeds.FeedUrl
import dk.queuecumber.core.search.SearchError
import dk.queuecumber.core.search.SearchProvider
import dk.queuecumber.core.search.SearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun SearchProvider.label(): Int = when (this) {
    SearchProvider.PodcastIndex -> R.string.provider_podcast_index
    SearchProvider.Apple -> R.string.provider_apple
}

/**
 * Add Series (AddShowView.swift): search the chosen provider, paste one or
 * more feed addresses, or import an OPML file. Results show title and
 * author only, so a search contacts nobody but the provider; tapping one
 * opens its details ([SeriesPreviewScreen]), read from its own feed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddShowScreen(model: AppModel, onClose: () -> Unit) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<SearchResult?>(null) }
    val provider = model.searchProvider
    val providerName = stringResource(provider.label())
    val subscribed = model.snapshot.subscriptions.map { it.key }.toSet()

    fun runSearch() {
        val term = query.trim()
        if (term.isEmpty() || searching) return
        if (!model.searchAvailable()) {
            message = resources.getString(R.string.search_not_available, providerName)
            return
        }
        searching = true
        message = null
        scope.launch {
            model.search(term)
                .onSuccess { results = it }
                .onFailure { error ->
                    results = null
                    message = when (error) {
                        is SearchError.Network -> resources.getString(R.string.search_offline)
                        is SearchError.HttpStatus -> resources.getString(R.string.search_failed, providerName)
                        is SearchError.NotConfigured -> resources.getString(R.string.search_not_available, providerName)
                        else -> resources.getString(R.string.search_unreachable, providerName)
                    }
                }
            searching = false
        }
    }

    fun addAll(addresses: List<String>) {
        if (addresses.isEmpty() || adding) return
        adding = true
        message = pluralStringResource(resources, R.plurals.adding_series, addresses.size)
        scope.launch {
            val (added, failed) = model.subscribeAll(addresses)
            adding = false
            message = when {
                added == 0 -> pluralStringResource(resources, R.plurals.none_added, addresses.size)
                failed > 0 -> resources.getString(R.string.added_some, added, failed)
                else -> null
            }
            if (added > 0 && failed == 0) onClose()
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val data = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            when {
                data == null -> message = resources.getString(R.string.import_unreadable)
                else -> FeedListImport.addresses(data).let { found ->
                    if (found.isEmpty()) message = resources.getString(R.string.import_empty) else addAll(found)
                }
            }
        }
    }

    val pasted = FeedListImport.addresses(address)
    Surface(Modifier.fillMaxSize().testTag("addShow")) {
        Column(Modifier.fillMaxSize().imePadding()) {
            TopAppBar(
                title = { Text(stringResource(R.string.add_series)) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.cancel)) } },
                actions = {
                    TextButton(
                        onClick = { if (pasted.size > 1) addAll(pasted) else subscribeOne(model, address.trim(), { adding = it }, onClose) },
                        enabled = address.isNotBlank() && !adding,
                    ) { Text(if (pasted.size > 1) stringResource(R.string.add_count, pasted.size) else stringResource(R.string.add)) }
                },
            )
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            if (it.isEmpty()) {
                                results = null
                                message = null
                            }
                        },
                        label = { Text(stringResource(R.string.search_for_series)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                        modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("searchField"),
                    )
                }
                if (searching || adding) item { Centered { CircularProgressIndicator() } }
                message?.let { text ->
                    item { Text(text, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
                }
                results?.let { found ->
                    if (found.isEmpty()) item { Note(stringResource(R.string.no_series_found)) }
                    items(found, key = { "result:" + it.feedUrl }) { result ->
                        val key = runCatching { Keys.podcastKey(FeedUrl.normalise(result.feedUrl)) }.getOrNull()
                        val isSubscribed = key != null && key in subscribed
                        ListItem(
                            // Tap for more about the series; + subscribes right away.
                            modifier = Modifier.testTag("result:" + result.title).clickableRow { opened = result },
                            headlineContent = { Text(result.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = result.author?.let { author -> { Text(author, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                            trailingContent = {
                                if (isSubscribed) {
                                    Icon(painterResource(R.drawable.ic_check_circle), stringResource(R.string.subscribed), tint = MaterialTheme.colorScheme.primary)
                                } else {
                                    IconButton(onClick = { model.subscribe(result.feedUrl) }, enabled = !adding) {
                                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.subscribe_to, result.title))
                                    }
                                }
                            },
                        )
                    }
                    item { Note(stringResource(R.string.search_footer, providerName)) }
                }
                item {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text(stringResource(R.string.feed_address)) },
                        placeholder = { Text("https://") },
                        minLines = 1,
                        maxLines = 8,
                        enabled = !adding,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp).testTag("feedAddress"),
                    )
                    Note(stringResource(R.string.feed_address_footer))
                }
                item {
                    OutlinedButton(
                        onClick = { importer.launch(arrayOf("text/xml", "application/xml", "text/x-opml", "application/octet-stream", "text/plain", "*/*")) },
                        enabled = !adding,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_upload_file), null)
                        Text(stringResource(R.string.import_opml), modifier = Modifier.padding(start = 8.dp))
                    }
                    Note(stringResource(R.string.import_footer))
                }
            }
        }
    }
    opened?.let { result ->
        BackHandler { opened = null }
        SeriesPreviewScreen(model, result) { opened = null }
    }
}

private fun subscribeOne(model: AppModel, address: String, setAdding: (Boolean) -> Unit, onClose: () -> Unit) {
    setAdding(true)
    model.subscribe(address) { ok ->
        setAdding(false)
        if (ok) onClose()
    }
}

private fun pluralStringResource(resources: android.content.res.Resources, id: Int, count: Int): String =
    resources.getQuantityString(id, count, count)

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
