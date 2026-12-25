/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.natives

import android.app.Application
import android.os.Build
import java.io.InputStream
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.ComponentReadiness
import org.anmican.launcher.components.bundled.BundledNativeAsset
import org.anmican.launcher.components.bundled.BundledSync
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.metadata.NativeRequirements

internal data class NativeComponentState(
    val records: List<RuntimeNativePackages.InstalledLibrary> = emptyList(),
    val initializing: Boolean = true,
    val progress: String? = null,
    val initializationProblem: String? = null,
) {
    val busy get() = initializing || progress != null

    fun launchReadiness(
        requirements: NativeRequirements?,
        loadingRequirements: Boolean,
        requirementsError: String?,
    ): ComponentReadiness {
        initializationProblem?.let {
            return ComponentReadiness.Unavailable(appString(R.string.component_initialization_failed), it, isError = true)
        }
        return RuntimeNativePackages.launchReadiness(
            progress != null, records.takeUnless { initializing }, requirements, loadingRequirements, requirementsError,
        )
    }
}

internal class NativeComponentManager(
    private val storage: RuntimeNativePackages,
    private val cacheDir: Path,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val bundledRoot: Path? = null,
    private val bundledAssets: List<BundledNativeAsset> = emptyList(),
    private val openBundledAsset: (String) -> InputStream = { error(it) },
    private val deviceApi: Int = Build.VERSION.SDK_INT,
) {
    sealed interface Event {
        data class Notice(val text: String) : Event
        data class Replacements(val items: List<RuntimeNativePackages.ReplacementSuggestion>) : Event
    }

    private val mutable = MutableStateFlow(NativeComponentState())
    val state = mutable.asStateFlow()
    private val notifications = Channel<Event>(Channel.UNLIMITED)
    val events = notifications.receiveAsFlow()
    private val mutex = Mutex()
    private val initialization = scope.launch { initialize() }

    private fun initialize() {
        mutable.value = try {
            if (bundledRoot != null) {
                val expected = bundledAssets.associate { it.id to it.sha256 }
                BundledSync.syncEntries(
                    stagingRoot = bundledRoot,
                    expected = expected,
                    isHealthy = { id -> storage.isBundledHealthy(bundledRoot.resolve(id)) },
                    unpack = { id, target ->
                        val asset = bundledAssets.first { it.id == id }
                        mutable.value = mutable.value.copy(progress = appString(R.string.syncing_bundled_resources))
                        openBundledAsset(asset.asset).use { input ->
                            RuntimeNativePackages(target, deviceApi).importArchive(input)
                        }
                    },
                )
            }
            NativeComponentState(storage.installed(), initializing = false)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutable.value.copy(
                initializing = false,
                progress = null,
                initializationProblem = error.message ?: appString(R.string.component_initialization_failed),
            )
        }
    }

    private fun refresh() {
        mutable.value = try {
            NativeComponentState(storage.installed(), initializing = false)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutable.value.copy(
                initializing = false,
                progress = null,
                initializationProblem = error.message ?: appString(R.string.component_initialization_failed),
            )
        }
    }

    // Publish the refreshed list and clear busy together, even after a partial group removal.
    private suspend fun <T> mutate(label: String, action: suspend () -> T): T = withContext(Dispatchers.IO) {
        initialization.join()
        mutex.withLock {
            mutable.value = state.value.copy(progress = label)
            try {
                action()
            } finally {
                refresh()
            }
        }
    }

    suspend fun prepareForLaunch(requirements: NativeRequirements): RuntimeNativePackages.Selection {
        initialization.join()
        return mutex.withLock {
            val snapshot = state.value
            snapshot.initializationProblem?.let { error(it) }
            storage.select(requirements, snapshot.records)
        }
    }

    suspend fun importArchive(open: () -> InputStream) = mutate(appString(R.string.importing)) {
        open().use(storage::importArchive)
    }

    suspend fun remove(ids: List<String>) = mutate(appString(R.string.deleting)) {
        ids.distinct().forEach(storage::remove)
    }

    // Settings operations outlive their composable. Shared imports await the same mutations directly.
    fun importFromSettings(open: () -> InputStream) = runOperation {
        val result = importArchive(open)
        if (result.replacements.isNotEmpty()) notifications.send(Event.Replacements(result.replacements))
    }

    fun removeFromSettings(ids: List<String>) = runOperation { remove(ids) }

    fun downloadJna(version: String) = runOperation {
        mutate(appString(R.string.jna_download_progress, version)) {
            JnaMavenCentral.install(version, storage, DownloadSession(cacheDir))
        }
        notifications.send(Event.Notice(appString(R.string.jna_library_ready, version)))
    }

    private fun runOperation(action: suspend () -> Unit) = scope.launch {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            notifications.send(Event.Notice(error.message ?: appString(R.string.native_library_operation_failed)))
        }
    }

    companion object {
        fun get(app: Application) = (app as AnmicanApplication).nativeComponents
    }
}
