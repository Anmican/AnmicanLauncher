/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.vulkan

import android.content.Context

/** Queries the caller's resolved Vulkan entry and reports the capability baseline. */
object VulkanProbe {
    data class Requirement(
        val name: String,
        val kind: String,
        val required: Boolean,
        val supported: Boolean,
    )

    data class Caps(
        val ok: Boolean,
        val deviceName: String,
        val apiVersion: String,
        val driverId: String,
        val error: String,
        val requirements: List<Requirement>,
    ) {
        // Called by JNI.
        private constructor(
            ok: Boolean,
            deviceName: String,
            apiVersion: String,
            driverId: String,
            error: String,
            requirements: Array<Requirement>,
        ) : this(ok, deviceName, apiVersion, driverId, error, requirements.toList())

        val missingRequired: List<Requirement>
            get() = requirements.filter { it.required && !it.supported }

        fun summary(): String {
            val device = if (deviceName.isEmpty()) "Vulkan" else "$deviceName / Vulkan $apiVersion"
            return when {
                error.isNotEmpty() -> "$device：$error"
                !ok -> "$device：硬性要求缺 ${missingRequired.size} 项"
                else -> "$device：能力基线通过"
            }
        }

        fun report() = buildString {
            append(summary())
            missingRequired.forEach { append("\n缺少 ${it.kind}：${it.name}") }
        }

        fun requirePassed() {
            check(ok) { report() }
        }
    }

    fun inspect(loaderHandle: Long): Caps = nativeInspect(loaderHandle)

    /** Open and inspect the loader in a disposable probe process. */
    fun inspect(context: Context, driver: VulkanDriver = VulkanDriver.System): Caps =
        inspect(VulkanRuntime.openDriver(context, driver))

    private external fun nativeInspect(entry: Long): Caps
}
