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
import androidx.compose.material3.AlertDialog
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
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.Messages
import org.anmican.launcher.components.ComponentImport
import org.anmican.launcher.components.ComponentImportKind
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.ui.settings.NativeReplacementDialog
import org.anmican.vulkan.KnownVulkanDrivers

internal class SharedComponentImport(
    private val app: Application,
    private val scope: CoroutineScope,
    private val approveDriver: suspend (KnownVulkanDrivers.Identity) -> Boolean,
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

    fun receive(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND || current.value is State.Working) return
        val uri = runCatching {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
        }.getOrNull()
        if (uri == null) {
            current.value = State.Outcome(Messages.noReadableFilesShared)
            return
        }
        work(Messages.identifyingSharedFile) { State.Confirm(importer.inspect(uri)) }
    }

    fun confirm(request: State.Confirm, kind: ComponentImportKind, name: String) {
        if (current.value !== request) return
        work(Messages.importingComponent(kind.label)) {
            when (val result = importer.install(request.candidate, kind, name, approveDriver)) {
                ComponentImport.Result.Started -> null
                is ComponentImport.Result.Layout -> State.Outcome(result.message ?: Messages.layoutImportFinished)
                is ComponentImport.Result.Natives ->
                    State.Outcome(Messages.nativeLibrariesImported, result.imported.replacements)
            }
        }
    }

    fun removeObsolete(outcome: State.Outcome) {
        if (current.value !== outcome) return
        work(Messages.removingOlderLibraries) {
            withContext(Dispatchers.IO) {
                val packages = app.runtimeNativePackages()
                outcome.replacements.map { it.obsolete.id }.distinct().forEach(packages::remove)
            }
            State.Outcome(Messages.olderLibrariesRemoved)
        }
    }

    fun dismiss() {
        if (current.value !is State.Working) current.value = null
    }

    private fun work(message: String, action: suspend () -> State?) {
        current.value = State.Working(message)
        scope.launch {
            current.value = try {
                action()
            } catch (cancelled: CancellationException) {
                current.value = null
                throw cancelled
            } catch (error: Exception) {
                State.Outcome(error.message ?: Messages.importFailed)
            }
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
            title = { Text(Messages.importComponent) },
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
                title = { Text(if (candidate.kinds.size == 1) Messages.importComponentTitle(kind.label) else Messages.chooseImportType) },
                text = {
                    Column {
                        candidate.displayName?.takeIf { it.isNotBlank() }?.let { Text(it) }
                        if (candidate.kinds.size > 1) {
                            candidate.kinds.forEach { option ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = kind == option, onClick = { kind = option })
                                    Text(option.label)
                                }
                            }
                        }
                        when (kind) {
                            ComponentImportKind.JRE -> OutlinedTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = { Text(Messages.jreName) },
                                singleLine = true,
                            )
                            ComponentImportKind.VULKAN -> Text(Messages.driverImportHint)
                            ComponentImportKind.NATIVES -> Text(Messages.nativeLibraryWarning)
                            ComponentImportKind.LAYOUT -> Unit
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = kind != ComponentImportKind.JRE || (name.isNotBlank() && name.length <= 160),
                        onClick = { share.confirm(request, kind, name) },
                    ) { Text(Messages.importLabel) }
                },
                dismissButton = { TextButton(onClick = share::dismiss) { Text(Messages.cancel) } },
            )
        }
        is SharedComponentImport.State.Outcome -> {
            if (request.replacements.isEmpty()) {
                AlertDialog(
                    onDismissRequest = share::dismiss,
                    text = { Text(request.message) },
                    confirmButton = { TextButton(onClick = share::dismiss) { Text(Messages.ok) } },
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
