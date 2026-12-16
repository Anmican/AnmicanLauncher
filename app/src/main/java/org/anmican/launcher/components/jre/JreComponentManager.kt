/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import android.app.Application
import android.net.Uri
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.operation.ComponentController
import org.anmican.launcher.components.common.operation.ComponentOperations
import org.anmican.launcher.components.common.operation.ComponentReadiness
import org.anmican.launcher.components.common.probe.ComponentProbeClient
import org.anmican.launcher.components.common.readFiles
import org.anmican.launcher.utils.environmentFingerprint

internal class JreComponentManager private constructor(
    private val app: AnmicanApplication,
) {
    private val storage = app.jreStorage
    private val environment = environmentFingerprint(app)
    private val store = app.componentSettings.jre
    private val operations = ComponentOperations(store)
    private val controller = ComponentController(store, environment)
    val state = controller.state
    val bundledNames by lazy { storage.bundledNames(app.assets) }

    init {
        controller.load(::recoverOperations)
    }

    private suspend fun recoverOperations() {
        operations.recoverPending({ storage.remove(it.id) }) { record, error ->
            controller.initializationProblem(app.getString(R.string.cannot_clean_up_pending_jre_operation, record.name, error.message.orEmpty()))
        }
    }

    suspend fun prepareForLaunch(minimumJavaVersion: Int, preferredId: String? = null): String {
        val id = store.read().requireForLaunch(environment, minimumJavaVersion, preferredId).id
        storage.checkForLaunch(id, minimumJavaVersion)
        return id
    }

    fun test(id: String) = controller.run(app.getString(R.string.checking), probeId = id) {
        storage.acquireUse(storage.image(id)).use {
            val checked = snapshot(store.record(id))
            operations.check(checked, environment) {
                ComponentProbeClient.run(app, JreProbeRequest(checked.id))
            }
        }
        app.getString(R.string.done)
    }

    fun rename(id: String, name: String) = controller.run(app.getString(R.string.renaming)) {
        store.rename(id, name)
        app.getString(R.string.done)
    }

    fun remove(id: String) = controller.run(app.getString(R.string.deleting)) {
        operations.delete(store.record(id)) { storage.remove(id) }
        app.getString(R.string.done)
    }

    fun importArchive(uri: Uri, name: String) = install(name) { id, progress ->
        require(uri.scheme == "content") { app.getString(R.string.choose_jre_package) }
        app.contentResolver.openInputStream(uri)?.use { input ->
            storage.importArchive(input, id, progress)
        } ?: error(app.getString(R.string.cannot_read_jre_package))
    }

    fun installBundled(name: String) = install(name) { id, progress ->
        storage.installBundled(app.assets, name, id, progress)
    }

    private fun install(name: String, write: (String, (String) -> Unit) -> Unit) =
        controller.run(app.getString(R.string.importing)) { progress ->
            require(name.isNotBlank() && name.length <= 160) { app.getString(R.string.component_name_hint) }
            val record = JreRecord(UUID.randomUUID().toString(), name.trim(), JreDetails())
            operations.install(record, removeFiles = { storage.remove(record.id) }) {
                write(record.id, progress)
                snapshot(record)
            }
            app.getString(R.string.import_check_required)
        }

    private fun snapshot(record: JreRecord): JreRecord = record.readFiles {
        val image = storage.image(record.id)
        storage.acquireUse(image).use {
            val home = image.home
            check(Files.isDirectory(home) && !Files.exists(home.resolve(".importing"))) { app.getString(R.string.jre_files_missing_or_import_incomplete) }
            val report = image.requireValid()
            val size = Files.walk(home).use { paths ->
                paths.filter { Files.isRegularFile(it) }.mapToLong { Files.size(it) }.sum()
            }
            record.copy(
                sha256 = treeDigest(home),
                details = JreDetails(report.info?.javaVersion, report.info?.majorVersion),
                sizeBytes = size,
            )
        }
    }

    private fun treeDigest(root: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.walk(root).use { stream ->
            stream.filter { Files.isRegularFile(it) }.sorted().forEach { file ->
                digest.update(
                    root.relativize(file).toString().toByteArray()
                ); digest.update(0.toByte())
                Files.newInputStream(file).use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n)
                    }
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        @Volatile
        private var instance: JreComponentManager? = null
        fun get(app: Application): JreComponentManager = instance ?: synchronized(this) {
            instance ?: JreComponentManager(app as AnmicanApplication).also { instance = it }
        }
    }
}

internal fun JreState.launchReadiness(
    minimumJavaMajor: Int?,
    preferredId: String? = null,
): ComponentReadiness = launchReadiness(
    initializingSummary = appString(R.string.blocker_jre_initializing),
    initFailedSummary = appString(R.string.blocker_jre_init_failed),
    probingSummary = appString(R.string.blocker_jre_probing),
    operatingSummary = appString(R.string.blocker_jre_operating),
) {
    when (val resolved = catalog.resolveForLaunch(environment, minimumJavaMajor, preferredId)) {
        is JreResolution.Matched -> ComponentReadiness.Ready(
            if (resolved.automatic) appString(R.string.auto_selected_component, resolved.record.name)
            else resolved.record.name
        )

        is JreResolution.Failed -> ComponentReadiness.Unavailable(resolved.summary, resolved.detail)
    }
}
