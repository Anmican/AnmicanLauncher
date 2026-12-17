/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components

import androidx.annotation.StringRes
import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.anmican.launcher.R
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.layout.ControlLayoutManager
import org.anmican.launcher.components.layout.ControlLayoutStorage
import org.anmican.launcher.components.natives.NativeComponentManager
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.vulkan.KnownVulkanDrivers

internal enum class ComponentImportKind(@StringRes val labelRes: Int) {
    LAYOUT(R.string.control_layouts),
    JRE(R.string.jre),
    VULKAN(R.string.vulkan_drivers),
    NATIVES(R.string.native_libraries),
}

internal class ComponentImport(private val app: Application) {
    data class Candidate(
        val uri: Uri,
        val displayName: String?,
        val kinds: List<ComponentImportKind>
    )

    sealed interface Result {
        data object ReportedByManager : Result
        data class Layout(val message: String?) : Result
        data class Natives(val imported: RuntimeNativePackages.ImportResult) : Result
    }

    suspend fun inspect(uri: Uri): Candidate = withContext(Dispatchers.IO) {
        require(uri.scheme == "content") { app.getString(R.string.no_readable_file_uri_provided) }
        val detector = ComponentImportDetector(
            app.cacheDir.toPath(),
            ControlLayoutStorage.forContext(app),
            app.runtimeNativePackages(),
        )
        val kinds = detector.detect(open(uri))
        require(kinds.isNotEmpty()) { app.getString(R.string.unsupported_shared_file) }
        Candidate(uri, displayName(uri), kinds)
    }

    suspend fun install(
        candidate: Candidate,
        kind: ComponentImportKind,
        jreName: String,
        approveDriver: suspend (KnownVulkanDrivers.Identity) -> Boolean,
    ): Result {
        require(kind in candidate.kinds)
        val uri = candidate.uri
        return when (kind) {
            ComponentImportKind.LAYOUT -> {
                val layouts = ControlLayoutManager.get(app)
                Result.Layout(layouts.import(uri).await())
            }

            ComponentImportKind.JRE -> {
                val jre = JreComponentManager.get(app)
                val state = jre.state.first { !it.initializing }
                check(state.idle) { state.initializationProblem ?: app.getString(R.string.jre_busy) }
                awaitImport(jre.importArchive(uri, jreName), R.string.jre_busy)
            }

            ComponentImportKind.VULKAN -> {
                val drivers = VulkanComponentManager.get(app)
                val state = drivers.state.first { !it.initializing }
                check(state.idle) { state.initializationProblem ?: app.getString(R.string.vulkan_busy) }
                awaitImport(drivers.importDriver(uri, approveDriver), R.string.vulkan_busy)
            }

            ComponentImportKind.NATIVES -> {
                Result.Natives(NativeComponentManager.get(app).importArchive { open(uri) })
            }
        }
    }

    private suspend fun awaitImport(job: Job?, @StringRes busyMessage: Int): Result {
        checkNotNull(job) { app.getString(busyMessage) }
        try {
            job.join()
        } catch (cancelled: CancellationException) {
            job.cancel()
            throw cancelled
        }
        return Result.ReportedByManager
    }

    private fun open(uri: Uri): InputStream =
        app.contentResolver.openInputStream(uri) ?: error(app.getString(R.string.cannot_read_shared_file))

    private fun displayName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use {
                if (it.moveToFirst()) it.getString(0)?.take(160) else null
            }
    }.getOrNull()
}
