/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.vulkan

import android.content.Context
import org.anmican.launcher.linkernsbypass.LinkerNamespace

/** Opens the platform Vulkan loader or a loader configured by AdrenoTools. */
object VulkanRuntime {
    private const val ABI_DIR = "lib/arm64-v8a"
    private val nativeLibrary by lazy { System.loadLibrary("anmican-vulkan") }

    /**
     * Returns a loader handle valid for the lifetime of this process.
     * If supplied, the namespace is used to resolve the platform loader.
     */
    fun openDriver(
        context: Context,
        driver: VulkanDriver = VulkanDriver.System,
        namespace: LinkerNamespace? = null,
    ): Long {
        nativeLibrary
        return when (driver) {
            VulkanDriver.System -> nativeOpenDriver(namespace?.handle ?: 0L, null, null, null)
            is VulkanDriver.Custom -> openCustomDriver(context, driver)
        }
    }

    private fun openCustomDriver(context: Context, driver: VulkanDriver.Custom): Long {
        val directory = driver.path.substringBeforeLast('/', missingDelimiterValue = "")
        val name = driver.path.substringAfterLast('/')
        val appInfo = context.applicationInfo
        val hookSearchPath = (listOf(appInfo.sourceDir) + appInfo.splitSourceDirs.orEmpty())
            .joinToString(":") { "$it!/$ABI_DIR" }
        return nativeOpenDriver(0L, hookSearchPath, directory, name)
    }

    private external fun nativeOpenDriver(
        namespace: Long,
        hookSearchPath: String?,
        driverDir: String?,
        driverName: String?,
    ): Long
}
