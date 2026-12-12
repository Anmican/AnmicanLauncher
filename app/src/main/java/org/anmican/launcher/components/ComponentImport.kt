/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.layout.ControlLayoutManager
import org.anmican.launcher.components.layout.ControlLayoutStorage
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.vulkan.KnownVulkanDrivers
import java.io.InputStream

internal enum class ComponentImportKind(val label: String) {
    LAYOUT("控制布局"),
    JRE("JRE"),
    VULKAN("Vulkan 驱动"),
    NATIVES("游戏原生库"),
}

internal class ComponentImport(private val app: Application) {
    data class Candidate(
        val uri: Uri,
        val displayName: String?,
        val kinds: List<ComponentImportKind>
    )

    sealed interface Result {
        data object Started : Result
        data class Layout(val message: String?) : Result
        data class Natives(val imported: RuntimeNativePackages.ImportResult) : Result
    }

    suspend fun inspect(uri: Uri): Candidate = withContext(Dispatchers.IO) {
        require(uri.scheme == "content") { "分享内容没有提供可读取的文件 URI" }
        val detector = ComponentImportDetector(
            app.cacheDir.toPath(),
            ControlLayoutStorage.forContext(app),
            app.runtimeNativePackages(),
        )
        val kinds = detector.detect(open(uri))
        require(kinds.isNotEmpty()) { "无法识别分享的文件。请选择有效的控制布局、JRE、Vulkan 驱动或游戏原生库包。" }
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
                check(state.idle) { state.initializationProblem ?: "JRE 管理正在处理另一项操作" }
                jre.importArchive(uri, jreName)
                Result.Started
            }

            ComponentImportKind.VULKAN -> {
                val drivers = VulkanComponentManager.get(app)
                val state = drivers.state.first { !it.initializing }
                check(state.idle) { state.initializationProblem ?: "Vulkan 管理正在处理另一项操作" }
                drivers.importDriver(uri, approveDriver)
                Result.Started
            }

            ComponentImportKind.NATIVES -> withContext(Dispatchers.IO) {
                Result.Natives(open(uri).use(app.runtimeNativePackages()::importArchive))
            }
        }
    }

    private fun open(uri: Uri): InputStream =
        app.contentResolver.openInputStream(uri) ?: error("无法读取分享的文件")

    private fun displayName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use {
                if (it.moveToFirst()) it.getString(0)?.take(160) else null
            }
    }.getOrNull()
}
