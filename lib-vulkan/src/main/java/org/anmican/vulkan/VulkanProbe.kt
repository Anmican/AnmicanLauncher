/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.vulkan

import android.content.Context
import kotlinx.serialization.Serializable

/** Reads the capabilities advertised by the Vulkan loader and its physical devices. */
object VulkanProbe {
    @Serializable
    data class Failure(val operation: String, val vkResult: Int? = null) {
        fun message(context: Context): String = if (vkResult == null) {
            context.getString(R.string.vulkan_probe_missing_entry, operation)
        } else {
            context.getString(R.string.vulkan_probe_call_failed, operation, vkResult)
        }
    }

    @Serializable
    data class Device(
        val name: String,
        val apiVersion: Int,
        val driverId: Int,
        val graphicsComputeQueue: Boolean,
        val extensions: List<String>,
        val features: List<String>,
        // Text from reports saved before native errors became structured.
        val error: String = "",
        val failure: Failure? = null,
    ) {
        // Called by JNI.
        private constructor(
            name: String, apiVersion: Int, driverId: Int, graphicsComputeQueue: Boolean,
            extensions: Array<String>, features: Array<String>, failedOperation: String?, vkResult: Int,
        ) : this(
            name, apiVersion, driverId, graphicsComputeQueue, extensions.toList(), features.toList(),
            failure = nativeFailure(failedOperation, vkResult),
        )

        val hasError get() = failure != null || error.isNotEmpty()
    }

    @Serializable
    data class Caps(
        val loaderApiVersion: Int,
        val instanceExtensions: List<String>,
        val devices: List<Device>,
        // Text from reports saved before native errors became structured.
        val error: String = "",
        val failure: Failure? = null,
    ) {
        // Called by JNI.
        private constructor(
            loaderApiVersion: Int, instanceExtensions: Array<String>, devices: Array<Device>,
            failedOperation: String?, vkResult: Int,
        ) : this(
            loaderApiVersion, instanceExtensions.toList(), devices.toList(),
            failure = nativeFailure(failedOperation, vkResult),
        )

        val collected get() = failure == null && error.isEmpty() && devices.any { !it.hasError }

        fun summary(context: Context): String = failure?.message(context) ?: error.ifEmpty {
            context.getString(when {
                devices.isEmpty() -> R.string.vulkan_probe_no_devices
                !collected -> R.string.vulkan_probe_no_device_caps
                else -> R.string.vulkan_probe_collected
            })
        }

        /** Formats the captured capabilities using the locale of the supplied context. */
        fun report(context: Context): String = buildString {
            appendLine(summary(context))
            if (loaderApiVersion != 0) {
                appendLine(context.getString(R.string.vulkan_probe_loader_api, formatVersion(loaderApiVersion)))
            }
            if (instanceExtensions.isNotEmpty()) {
                appendLine(context.getString(R.string.vulkan_probe_instance_extensions))
                instanceExtensions.sorted().forEach { appendLine("  $it") }
            }
            for ([index, device] in devices.withIndex()) {
                val name = device.name.ifEmpty {
                    context.getString(R.string.vulkan_probe_unnamed_device, index + 1)
                }
                appendLine(context.getString(
                    R.string.vulkan_probe_device, name, formatVersion(device.apiVersion), device.driverId,
                ))
                val errorMessage = device.failure?.message(context) ?: device.error
                if (errorMessage.isNotEmpty()) appendLine("  $errorMessage")
                if (!device.hasError) {
                    val queue = if (device.graphicsComputeQueue) R.string.vulkan_probe_queue_supported
                        else R.string.vulkan_probe_queue_unsupported
                    appendLine("  " + context.getString(queue))
                }
                if (device.extensions.isNotEmpty()) {
                    appendLine(context.getString(R.string.vulkan_probe_device_extensions))
                    device.extensions.sorted().forEach { appendLine("  $it") }
                }
                if (device.features.isNotEmpty()) {
                    appendLine(context.getString(R.string.vulkan_probe_features))
                    device.features.sorted().forEach { appendLine("  $it") }
                }
            }
        }.trimEnd()
    }

    // VK_SUCCESS is used by JNI when an entry point is missing and no call was made.
    private fun nativeFailure(operation: String?, vkResult: Int): Failure? =
        operation?.let { Failure(it, vkResult.takeUnless { result -> result == 0 }) }

    private fun formatVersion(version: Int): String {
        val major = (version ushr 22) and 0x7f
        val minor = (version ushr 12) and 0x3ff
        val patch = version and 0xfff
        return "$major.$minor.$patch"
    }

    fun inspect(loaderHandle: Long): Caps = nativeInspect(loaderHandle)

    /** Open and inspect the loader in a disposable probe process. */
    fun inspect(context: Context, driver: VulkanDriver = VulkanDriver.System): Caps =
        inspect(VulkanRuntime.openDriver(context, driver))

    private external fun nativeInspect(entry: Long): Caps
}
