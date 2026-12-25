/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import android.app.Application
import android.net.Uri
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.components.bundled.BundledJreAsset
import org.anmican.launcher.components.bundled.BundledSync
import org.anmican.launcher.components.probe.ComponentProbeClient
import org.anmican.launcher.components.probe.ProbeState
import org.anmican.launcher.components.probe.toProbeState
import org.anmican.launcher.utils.osFingerprint

internal class JreComponentManager private constructor(
    private val app: AnmicanApplication,
) {
    private val storage = app.jreStorage
    private val repository = JreRepository(storage)
    private val probeCache = app.probeCache
    private val manifest = app.bundledManifest
    private val osFp = osFingerprint()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val opMutex = Mutex()

    private val mutable = MutableStateFlow(JreState())
    val state = mutable.asStateFlow()

    @Volatile
    private var bundledItems: List<BundledMeta> = emptyList()

    @Volatile
    private var importedRecords: List<ImportedJreRecord> = emptyList()

    @Volatile
    private var healthProblems: Map<String, String> = emptyMap()

    private data class BundledMeta(
        val asset: BundledJreAsset,
        val version: String?,
        val majorVersion: Int?,
        val sizeBytes: Long,
        val fileProblem: String?,
    )

    private val startupJob: Job

    init {
        scope.launch {
            probeCache.entries.collect {
                publishItems()
            }
        }
        startupJob = scope.launch { initializeAndProbe() }
    }

    private suspend fun initializeAndProbe() {
        try {
            // 1. Load user-imported JRE metadata immediately so UI renders without waiting on bundled sync.
            val user = repository.load()
            importedRecords = user
            healthProblems = user.mapNotNull { record ->
                repository.inspectHealth(record)?.let { record.id to it }
            }.toMap()
            mutable.update { it.copy(loaded = true, error = null) }
            publishItems()

            // 2. Incrementally sync bundled JREs from bundled-manifest.json (zero I/O when unchanged).
            val expected = manifest.jre.associate { it.id to it.sha256 }
            BundledSync.syncEntries(
                stagingRoot = storage.bundledRoot,
                expected = expected,
                isHealthy = storage::isBundledHealthy,
                unpack = { id, target ->
                    val asset = manifest.jre.first { it.id == id }
                    mutable.update { it.copy(progress = app.getString(R.string.syncing_bundled_resources)) }
                    app.assets.open(asset.asset).use { input ->
                        storage.unpackInto(target, input)
                    }
                },
            )
            bundledItems = manifest.jre.map { asset -> inspectBundled(asset) }
            mutable.update { it.copy(syncing = false, progress = null) }
            publishItems()

            // 3. Prune obsolete probe cache entries for JREs.
            val validKeys = currentItems().mapTo(mutableSetOf()) { probeKey(it.id) }
            probeCache.retainKeysWithPrefix(PROBE_PREFIX, validKeys)

            // 4. Probe all Pending items asynchronously and persist results.
            probePendingItems()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutable.update {
                it.copy(
                    loaded = true,
                    syncing = false,
                    progress = null,
                    error = error.message ?: app.getString(R.string.component_initialization_failed),
                )
            }
            publishItems()
        }
    }

    private fun inspectBundled(asset: BundledJreAsset): BundledMeta = try {
        val image = storage.bundledImage(asset.id)
        val report = image.requireValid()
        val size = Files.walk(image.home).use { paths ->
            paths.filter { Files.isRegularFile(it) }.mapToLong { Files.size(it) }.sum()
        }
        BundledMeta(asset, report.info?.javaVersion, report.info?.majorVersion, size, null)
    } catch (error: Exception) {
        BundledMeta(asset, null, null, 0L, error.message ?: app.getString(R.string.cannot_read_component))
    }

    private suspend fun probePendingItems() {
        val pending = currentItems().filter { it.probeState is ProbeState.Pending }
        for (item in pending) {
            runProbe(item.id, item.probeFingerprint)
        }
    }

    private suspend fun runProbe(id: String, fingerprint: String) {
        mutable.update { it.copy(probingId = id, progress = app.getString(R.string.checking)) }
        try {
            val payload = ComponentProbeClient.run(app, JreProbeRequest(id))
            probeCache.putPassed(probeKey(id), fingerprint, payload)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message?.takeIf { it.isNotBlank() } ?: app.getString(R.string.probe_failure)
            probeCache.putFailed(probeKey(id), fingerprint, reason)
        } finally {
            mutable.update { current ->
                if (current.probingId == id) current.copy(probingId = null, progress = null) else current
            }
            publishItems()
        }
    }

    suspend fun prepareForLaunch(minimumJavaVersion: Int, preferredId: String? = null): String {
        startupJob.join()
        opMutex.withLock {
            val id = state.value.requireForLaunch(minimumJavaVersion, preferredId).id
            storage.checkForLaunch(id, minimumJavaVersion)
            return id
        }
    }

    fun test(id: String): Job = scope.launch {
        opMutex.withLock {
            val item = currentItems().firstOrNull { it.id == id } ?: return@withLock
            if (item.probeState is ProbeState.Missing) return@withLock
            runProbe(item.id, item.probeFingerprint)
        }
    }

    fun rename(id: String, name: String): Job = scope.launch {
        runOperation(app.getString(R.string.renaming)) {
            importedRecords = repository.rename(id, name)
            publishItems()
            app.getString(R.string.done)
        }
    }

    fun remove(id: String): Job = scope.launch {
        runOperation(app.getString(R.string.deleting)) {
            val target = importedRecords.firstOrNull { it.id == id } ?: return@runOperation ""
            importedRecords = repository.remove(target.id)
            healthProblems = healthProblems - target.id
            probeCache.remove(probeKey(target.id))
            publishItems()
            app.getString(R.string.done)
        }
    }

    fun importArchive(uri: Uri, name: String): Job = scope.launch {
        runOperation(app.getString(R.string.importing)) {
            require(uri.scheme == "content") { app.getString(R.string.choose_jre_package) }
            val record = app.contentResolver.openInputStream(uri)?.use { input ->
                repository.importArchive(input, name) { step ->
                    mutable.update { it.copy(progress = step) }
                }
            } ?: error(app.getString(R.string.cannot_read_jre_package))
            importedRecords = importedRecords + record
            publishItems()
            runProbe(record.id, importedFingerprint(record))
            app.getString(R.string.done)
        }
    }

    private suspend fun runOperation(label: String, action: suspend () -> String) {
        opMutex.withLock {
            mutable.update { it.copy(operating = true, progress = label, operationMessage = null) }
            try {
                val message = withContext(Dispatchers.IO) { action() }
                mutable.update { it.copy(operationMessage = message.takeIf { s -> s.isNotBlank() }) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = error.message ?: app.getString(R.string.operation_failed)
                mutable.update { it.copy(operationMessage = app.getString(R.string.operation_failed_with_reason, message)) }
            } finally {
                mutable.update { it.copy(operating = false, progress = null) }
            }
        }
    }

    private fun currentItems(): List<JreItem> {
        val entries = probeCache.entries.value
        val bundled = bundledItems.map { meta ->
            val id = JreStorage.bundledId(meta.asset.id)
            val fp = bundledFingerprint(meta.asset)
            JreItem(
                id = id,
                name = meta.asset.name,
                source = JreSource.BUNDLED,
                version = meta.version,
                majorVersion = meta.majorVersion,
                sizeBytes = meta.sizeBytes,
                probeFingerprint = fp,
                probeState = entries[probeKey(id)].toProbeState(fp, meta.fileProblem),
            )
        }
        val imported = importedRecords.map { record ->
            val fp = importedFingerprint(record)
            JreItem(
                id = record.id,
                name = record.name,
                source = JreSource.IMPORTED,
                version = record.version,
                majorVersion = record.majorVersion,
                sizeBytes = record.sizeBytes,
                probeFingerprint = fp,
                probeState = entries[probeKey(record.id)].toProbeState(fp, healthProblems[record.id]),
            )
        }
        return bundled + imported
    }

    private fun publishItems() {
        mutable.update { it.copy(items = currentItems()) }
    }

    private fun bundledFingerprint(asset: BundledJreAsset): String = "$osFp:bundled:${asset.sha256}"
    private fun importedFingerprint(record: ImportedJreRecord): String = "$osFp:imported:${record.sha256}"
    private fun probeKey(id: String): String = "$PROBE_PREFIX$id"

    companion object {
        private const val PROBE_PREFIX = "jre:"

        @Volatile
        private var instance: JreComponentManager? = null

        fun get(app: Application): JreComponentManager = instance ?: synchronized(this) {
            instance ?: JreComponentManager(app as AnmicanApplication).also { instance = it }
        }
    }
}
