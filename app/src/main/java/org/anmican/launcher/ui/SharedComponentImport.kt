/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import org.anmican.launcher.ui.SceneAlertDialog as AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.anmican.launcher.R
import org.anmican.launcher.components.ComponentImport
import org.anmican.launcher.components.ComponentImportKind
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.natives.NativeComponentManager
import org.anmican.launcher.ui.settings.NativeReplacementDialog
import org.anmican.vulkan.KnownVulkanDrivers

internal class SharedComponentImport(
    private val app: Application,
    private val scope: CoroutineScope,
    private val approveDriver: suspend (KnownVulkanDrivers.Identity) -> Boolean,
    private val isGameActive: () -> Boolean = { false },
) {
    sealed interface State {
        data class Working(val message: String) : State
        data class Confirm(val candidate: ComponentImport.Candidate) : State
        data class Outcome(
            val message: String,
            val replacements: List<RuntimeNativePackages.ReplacementSuggestion> = emptyList(),
        ) : State
    }

    private val importer = ComponentImport(app)
    private val current = MutableStateFlow<State?>(null)
    val state = current.asStateFlow()
    private val pending = ArrayDeque<Uri>()

    fun receive(intent: Intent) {
        val allowMultiple = when (intent.action) {
            Intent.ACTION_SEND -> false
            Intent.ACTION_SEND_MULTIPLE -> true
            else -> return
        }
        val streams = runCatching {
            if (allowMultiple) {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    .orEmpty().filterIsInstance<Uri>()
            } else {
                listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            }
        }.getOrDefault(emptyList())
        val uris = streams.ifEmpty {
            intent.clipData?.let { clip ->
                val count = if (allowMultiple) clip.itemCount else minOf(clip.itemCount, 1)
                (0 until count).mapNotNull { clip.getItemAt(it).uri }
            }.orEmpty()
        }
        if (uris.isEmpty()) {
            if (current.value == null) current.value = State.Outcome(app.getString(R.string.no_readable_files_shared))
            return
        }
        pending.addAll(uris.distinct())
        if (current.value == null) next()
    }

    fun confirm(request: State.Confirm, kind: ComponentImportKind, name: String) {
        if (current.value !== request) return
        if (kind != ComponentImportKind.LAYOUT && isGameActive()) {
            current.value = State.Outcome(app.getString(R.string.game_running_import_blocked))
            return
        }
        work(app.getString(R.string.importing_component, app.getString(kind.labelRes))) {
            when (val result = importer.install(request.candidate, kind, name, approveDriver)) {
                ComponentImport.Result.ReportedByManager -> null
                is ComponentImport.Result.Layout -> State.Outcome(result.message ?: app.getString(R.string.layout_import_finished))
                is ComponentImport.Result.Natives ->
                    State.Outcome(app.getString(R.string.native_libraries_imported), result.imported.replacements)
            }
        }
    }

    fun removeObsolete(outcome: State.Outcome) {
        if (current.value !== outcome) return
        work(app.getString(R.string.removing_older_libraries)) {
            NativeComponentManager.get(app).remove(outcome.replacements.map { it.obsolete.id })
            State.Outcome(app.getString(R.string.older_libraries_removed))
        }
    }

    fun dismiss() {
        if (current.value !is State.Working) next()
    }

    private fun next() {
        val uri = pending.removeFirstOrNull()
        if (uri == null) {
            current.value = null
        } else {
            work(app.getString(R.string.identifying_shared_file)) {
                val candidate = importer.inspect(uri)
                if (isGameActive()) {
                    if (ComponentImportKind.LAYOUT in candidate.kinds) {
                        State.Confirm(candidate.copy(kinds = listOf(ComponentImportKind.LAYOUT)))
                    } else {
                        State.Outcome(app.getString(R.string.game_running_import_blocked))
                    }
                } else {
                    State.Confirm(candidate)
                }
            }
        }
    }

    private fun work(message: String, action: suspend () -> State?) {
        current.value = State.Working(message)
        scope.launch {
            val result = try {
                action()
            } catch (cancelled: CancellationException) {
                current.value = null
                throw cancelled
            } catch (error: Exception) {
                State.Outcome(error.message ?: app.getString(R.string.import_failed))
            }
            if (result == null) next() else current.value = result
        }
    }
}

@Composable
internal fun SharedComponentImportDialog(share: SharedComponentImport) {
    val state by share.state.collectAsState()
    when (val request = state) {
        null -> Unit
        is SharedComponentImport.State.Working -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.import_component)) },
            text = { Text(request.message) },
            confirmButton = {},
        )
        is SharedComponentImport.State.Confirm -> {
            val candidate = request.candidate
            var kind by rememberSaveable(candidate.uri.toString(), candidate.kinds) {
                mutableStateOf(candidate.kinds.first())
            }
            var name by rememberSaveable(candidate.uri.toString()) { mutableStateOf("JRE") }
            AlertDialog(
                onDismissRequest = share::dismiss,
                title = { Text(if (candidate.kinds.size == 1) stringResource(R.string.import_component_title, stringResource(kind.labelRes)) else stringResource(R.string.choose_import_type)) },
                text = {
                    Column {
                        candidate.displayName?.takeIf { it.isNotBlank() }?.let { Text(it) }
                        if (candidate.kinds.size > 1) {
                            candidate.kinds.forEach { option ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = kind == option, onClick = { kind = option })
                                    Text(stringResource(option.labelRes))
                                }
                            }
                        }
                        when (kind) {
                            ComponentImportKind.JRE -> OutlinedTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = { Text(stringResource(R.string.jre_name)) },
                                singleLine = true,
                            )
                            ComponentImportKind.VULKAN -> Text(stringResource(R.string.driver_import_hint))
                            ComponentImportKind.NATIVES -> Text(stringResource(R.string.native_library_warning))
                            ComponentImportKind.LAYOUT -> Unit
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = kind != ComponentImportKind.JRE || (name.isNotBlank() && name.length <= 160),
                        onClick = { share.confirm(request, kind, name) },
                    ) { Text(stringResource(R.string.import_label)) }
                },
                dismissButton = { TextButton(onClick = share::dismiss) { Text(stringResource(R.string.skip_shared_file)) } },
            )
        }
        is SharedComponentImport.State.Outcome -> {
            if (request.replacements.isEmpty()) {
                AlertDialog(
                    onDismissRequest = share::dismiss,
                    text = { Text(request.message) },
                    confirmButton = { TextButton(onClick = share::dismiss) { Text(stringResource(R.string.ok)) } },
                )
            } else {
                NativeReplacementDialog(
                    request.replacements,
                    onDismiss = share::dismiss,
                    onRemove = { share.removeObsolete(request) },
                )
            }
        }
    }
}
