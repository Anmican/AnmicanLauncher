/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.layout

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.anmican.launcher.R
import org.anmican.launcher.settings.RuntimeGameSettings

internal data class ControlLayoutUiState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val selectedId: String? = null,
    val layouts: List<StoredControlLayout> = emptyList(),
    val message: String? = null,
)

internal class ControlLayoutManager private constructor(
    private val app: Application,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val storage = ControlLayoutStorage.forContext(app)
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(ControlLayoutUiState())
    val state = mutableState.asStateFlow()

    init {
        scope.launch {
            RuntimeGameSettings.data
                .map { it.selectedControlLayoutId }
                .distinctUntilChanged()
                .collect { selected ->
                    mutableState.update { it.copy(selectedId = selected) }
                }
        }
        refresh()
    }

    fun refresh() {
        runOperation(clearMessage = false) {
            val items = withContext(Dispatchers.IO) { storage.listAll() }
            mutableState.update { it.copy(loaded = true, layouts = items) }
        }
    }

    fun select(id: String) {
        val next = if (id == BUILTIN_LAYOUT_ID) null else id
        scope.launch {
            RuntimeGameSettings.updateData { it.copy(selectedControlLayoutId = next) }
            mutableState.update { it.copy(message = null) }
        }
    }

    fun import(uri: Uri) = runOperation(clearMessage = true) {
        val (imported, refreshed) = withContext(Dispatchers.IO) {
            val suggestedName = queryDisplayName(uri)?.substringBeforeLast('.')
            val bytes = readBoundedBytes(uri)
            val result = storage.importPackage(bytes, suggestedName = suggestedName)
            val items = storage.listAll()
            result to items
        }
        mutableState.update {
            it.copy(
                loaded = true,
                layouts = refreshed,
                message = app.getString(R.string.imported_layout, imported.displayName),
            )
        }
    }

    fun rename(id: String, newName: String) = runOperation(clearMessage = true) {
        val selectedBefore = mutableState.value.selectedId
        val (updated, refreshed) = withContext(Dispatchers.IO) {
            val item = storage.rename(id, newName)
            val items = storage.listAll()
            item to items
        }
        if (selectedBefore == id && updated.id != id) {
            RuntimeGameSettings.updateData { it.copy(selectedControlLayoutId = updated.id) }
        }
        mutableState.update {
            it.copy(
                loaded = true,
                layouts = refreshed,
                message = app.getString(R.string.renamed_to, updated.displayName),
            )
        }
    }

    fun delete(id: String) = runOperation(clearMessage = true) {
        val selectedBefore = mutableState.value.selectedId
        val refreshed = withContext(Dispatchers.IO) {
            storage.delete(id)
            storage.listAll()
        }
        if (selectedBefore == id) {
            RuntimeGameSettings.updateData { it.copy(selectedControlLayoutId = null) }
        }
        mutableState.update {
            it.copy(
                loaded = true,
                layouts = refreshed,
                message = app.getString(R.string.layout_deleted),
            )
        }
    }

    fun inspectExport(id: String): ExportSpec = storage.inspectExport(id)

    fun export(id: String, uri: Uri, format: ExportFormat) = runOperation(clearMessage = true) {
        withContext(Dispatchers.IO) {
            val stream = app.contentResolver.openOutputStream(uri)
                ?: error(app.getString(R.string.cannot_write_to_selected_location))
            stream.use { storage.exportTo(id, it) }
        }
        val label = if (format == ExportFormat.ZIP) app.getString(R.string.layout_zip_exported) else app.getString(R.string.layout_json_exported)
        mutableState.update { it.copy(message = label) }
    }

    private fun runOperation(
        clearMessage: Boolean,
        block: suspend () -> Unit,
    ) = scope.async {
        mutex.withLock {
            mutableState.update {
                it.copy(
                    busy = true,
                    message = if (clearMessage) null else it.message,
                )
            }
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(message = error.message ?: app.getString(R.string.operation_failed))
                }
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
            mutableState.value.message
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun readBoundedBytes(uri: Uri): ByteArray {
        val stream = app.contentResolver.openInputStream(uri)
            ?: error(app.getString(R.string.cannot_read_selected_file))
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_ZIP_BYTES) {
                    throw IllegalArgumentException(app.getString(R.string.file_exceeds_16_mib))
                }
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    companion object {
        @Volatile
        private var instance: ControlLayoutManager? = null

        fun get(app: Application): ControlLayoutManager = instance ?: synchronized(this) {
            instance ?: ControlLayoutManager(app).also { instance = it }
        }
    }
}
