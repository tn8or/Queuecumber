// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dk.queuecumber.app.R
import dk.queuecumber.app.sync.QrCode
import dk.queuecumber.app.sync.SyncProblem
import dk.queuecumber.app.sync.SyncSetup
import dk.queuecumber.core.sync.SyncSecret
import kotlinx.coroutines.launch

private enum class SyncDialog { Connect, Leave, Remove }

/** Sync with the user's other devices, on Profile: starting it, connecting devices, and turning it off. */
@Composable
internal fun SyncSection(model: AppModel) {
    val state = model.sync
    val step = model.syncStep
    var dialog by rememberSaveable { mutableStateOf<SyncDialog?>(null) }

    SyncStatus(state)
    when {
        state.enabled -> {
            SwitchRow(stringResource(R.string.sync_share_queue), model.snapshot.sharesQueue, "setting:syncShareQueue", model::shareQueueInSync)
            ActionRow(stringResource(R.string.sync_connect), "syncConnect") { dialog = SyncDialog.Connect }
            ActionRow(stringResource(R.string.sync_leave), "syncLeave") { dialog = SyncDialog.Leave }
            ActionRow(stringResource(R.string.sync_remove), "syncRemove", MaterialTheme.colorScheme.error) { dialog = SyncDialog.Remove }
        }
        step == SyncStep.Working -> ListItem(headlineContent = { Text(stringResource(R.string.sync_connecting)) })
        else -> {
            ActionRow(stringResource(R.string.sync_start), "syncStart", onClick = model::startSync)
            ActionRow(stringResource(R.string.sync_join), "syncJoin", onClick = model::askForSyncCode)
        }
    }
    Footnote(stringResource(R.string.sync_footer))

    if (step is SyncStep.Join) JoinDialog(step, model::joinSync, model::cancelSyncSetup)
    when (dialog) {
        SyncDialog.Connect -> {
            val secret by produceState<SyncSecret?>(null) { value = model.syncSecret() }
            ConnectDialog(secret, model::letIntoSync) { dialog = null }
        }
        SyncDialog.Leave -> ConfirmDialog(
            stringResource(R.string.sync_leave_title), stringResource(R.string.sync_leave_text), stringResource(R.string.sync_leave_confirm),
            "syncLeaveConfirm", onConfirm = model::leaveSync,
        ) { dialog = null }
        SyncDialog.Remove -> ConfirmDialog(
            stringResource(R.string.sync_remove_title), stringResource(R.string.sync_remove_text), stringResource(R.string.sync_remove),
            "syncRemoveConfirm", onConfirm = model::removeSyncData,
        ) { dialog = null }
        null -> Unit
    }
}

@Composable
private fun SyncStatus(state: SyncState) {
    val status = when (state.problem) {
        SyncProblem.Disconnected -> stringResource(R.string.sync_problem_disconnected)
        SyncProblem.Removed -> stringResource(R.string.sync_problem_removed)
        SyncProblem.Full -> stringResource(R.string.sync_problem_full)
        SyncProblem.Offline -> stringResource(R.string.sync_problem_offline)
        SyncProblem.Failed -> stringResource(R.string.sync_problem_failed)
        null -> when {
            !state.enabled -> return
            state.lastSync == null -> stringResource(R.string.sync_not_synced)
            else -> stringResource(R.string.sync_last, Format.ago(state.lastSync))
        }
    }
    val serious = state.problem != null && state.problem != SyncProblem.Offline
    Text(
        status,
        style = MaterialTheme.typography.bodyMedium,
        color = if (serious) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("syncStatus"),
    )
}

/** Shows this group's secret, for another device to scan or type. */
@Composable
private fun ConnectDialog(secret: SyncSecret?, letIn: suspend (String) -> Boolean, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var scanning by rememberSaveable { mutableStateOf(false) }
    var noCamera by rememberSaveable { mutableStateOf(false) }
    // Whether the last Apple TV scanned was let in; null before one is.
    var tvConnected by rememberSaveable { mutableStateOf<Boolean?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.sync_connect)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.sync_connect_text))
                if (secret != null) {
                    QrCodeImage(secret.qrText, Modifier.padding(vertical = 16.dp).fillMaxWidth().aspectRatio(1f))
                    SelectionContainer {
                        Text(
                            secret.code,
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.testTag("syncSecret"),
                        )
                    }
                }
                // The other way round, as an Apple TV has no camera.
                Text(stringResource(R.string.sync_tv_text), modifier = Modifier.padding(top = 24.dp))
                if (noCamera) {
                    Text(stringResource(R.string.sync_tv_no_camera), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
                } else {
                    TextButton(onClick = { tvConnected = null; scanning = true }, modifier = Modifier.testTag("syncScanTv")) {
                        Text(stringResource(R.string.sync_tv_scan))
                    }
                }
                when (tvConnected) {
                    true -> Text(stringResource(R.string.sync_tv_connected))
                    false -> Text(stringResource(R.string.sync_tv_failed), color = MaterialTheme.colorScheme.error)
                    null -> Unit
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
    if (scanning) {
        CodeScanner(
            onCode = {
                scanning = false
                scope.launch { tvConnected = letIn(it) }
            },
            onNoCamera = {
                scanning = false
                noCamera = true
            },
            onClose = { scanning = false },
        )
    }
}

/** Black on white in the dark theme too: not every reader takes it the other way round. */
@Composable
private fun QrCodeImage(text: String, modifier: Modifier) {
    val code = remember(text) { QrCode.draw(text) }
    val description = stringResource(R.string.sync_qr)
    Canvas(modifier.background(Color.White).semantics { contentDescription = description }) {
        val module = size.minDimension / (code.size + 2 * QUIET_MODULES)
        for (y in 0 until code.size) {
            for (x in 0 until code.size) {
                if (!code.isDark(x, y)) continue
                // A hair bigger, so no light lines show between the modules.
                drawRect(Color.Black, Offset((x + QUIET_MODULES) * module, (y + QUIET_MODULES) * module), Size(module + 0.5f, module + 0.5f))
            }
        }
    }
}

/** The light edge a QR code needs, in modules. */
private const val QUIET_MODULES = 4

/** Asks for the code shown on another device: scanned with the camera, or typed. */
@Composable
private fun JoinDialog(step: SyncStep.Join, onCode: (String) -> Unit, onCancel: () -> Unit) {
    var code by rememberSaveable { mutableStateOf(SyncSecret.ungrouped(step.code)) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var noCamera by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.sync_join)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.sync_join_text))
                if (noCamera) {
                    Text(stringResource(R.string.sync_no_camera), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
                } else {
                    TextButton(onClick = { scanning = true }, modifier = Modifier.testTag("syncScan")) { Text(stringResource(R.string.sync_scan)) }
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = SyncSecret.ungrouped(it) },
                    visualTransformation = CodeInGroups,
                    label = { Text(stringResource(R.string.sync_code_field)) },
                    isError = step.error != null,
                    supportingText = when (step.error) {
                        SyncSetup.BadCode -> ({ Text(stringResource(R.string.sync_code_bad)) })
                        SyncSetup.NoGroup -> ({ Text(stringResource(R.string.sync_code_no_group)) })
                        SyncSetup.Failed -> ({ Text(stringResource(R.string.sync_setup_failed)) })
                        else -> null
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                    modifier = Modifier.padding(top = 12.dp).testTag("syncCode"),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCode(code) }, enabled = code.isNotBlank(), modifier = Modifier.testTag("syncCodeOk")) {
                Text(stringResource(R.string.sync_use_code))
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
    if (scanning) {
        CodeScanner(
            onCode = {
                scanning = false
                onCode(it)
            },
            onNoCamera = {
                scanning = false
                noCamera = true
            },
            onClose = { scanning = false },
        )
    }
}

/** Shows a code with its dashes while it's typed. They're only shown, not in the text, so the keyboard isn't disturbed. */
internal object CodeInGroups : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val shown = SyncSecret.grouped(text.text)
        return TransformedText(AnnotatedString(shown), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = SyncSecret.grouped(text.text.take(offset)).length
            override fun transformedToOriginal(offset: Int) = SyncSecret.ungrouped(shown.take(offset)).length
        })
    }
}

@Composable
private fun ConfirmDialog(title: String, text: String, action: String, tag: String, onConfirm: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    onClose()
                    onConfirm()
                },
                modifier = Modifier.testTag(tag),
            ) { Text(action, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ActionRow(label: String, tag: String, color: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.testTag(tag).clickableRow(onClick),
        headlineContent = { Text(label, color = color) },
    )
}
