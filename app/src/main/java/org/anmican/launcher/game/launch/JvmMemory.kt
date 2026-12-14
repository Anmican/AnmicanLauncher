/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.game.MemoryPolicy
import org.anmican.launcher.utils.DeviceMemory

/** JVM heap sizes in MiB. */
object JvmMemory {
    const val MINIMUM_MB = 256
    const val MANUAL_MINIMUM_MB = 1024
    const val FALLBACK_XMX_MB = 2048
    const val DEFAULT_MAXIMUM_MB = 4096
    const val MANUAL_STEP_MB = 256
    private const val BYTES_PER_MB = 1024L * 1024L
    private val HEAP_SIZE_OPTIONS = setOf(
        "-XX:InitialHeapSize", "-XX:MinHeapSize", "-XX:MaxHeapSize",
        "-XX:ErgoHeapSizeLimit", "-XX:MaxRAMPercentage",
    )

    internal data class Heap(
        val maximumMb: Int?,
        val deviceMb: Int?,
        val thresholdMb: Int,
        val budgetMb: Int?,
    )

    internal fun resolve(policy: MemoryPolicy, ram: DeviceMemory.Ram, readSwap: () -> Int): Heap {
        val limit = manualLimitMb(ram.totalMb, ram.lowMemoryThresholdMb)
        val maximum = (policy as? MemoryPolicy.Fixed)?.let { normalizeManual(it.mib, limit) }
        val budget = if (maximum == null) heapBudget(ram, readSwap()).totalMb else null
        return Heap(maximum, ram.totalMb, ram.lowMemoryThresholdMb, budget)
    }

    internal fun withoutHeapOptions(arguments: List<String>): List<String> =
        arguments.filterNot { option ->
            option.startsWith("-Xms") || option.startsWith("-Xmx") ||
                    option.substringBefore('=') in HEAP_SIZE_OPTIONS
        }

    internal fun withHeapSizes(arguments: List<String>, heap: Heap): List<String> {
        val limit = heap.deviceMb ?: Int.MAX_VALUE
        val configuredInitialHeap = configuredInitialHeapMb(arguments)
        val minimumXmx = maxOf(MINIMUM_MB, configuredInitialHeap)
        val initialHeap = if (configuredInitialHeap > 0) configuredInitialHeap else MINIMUM_MB
        val manualXmxMb = heap.maximumMb
        val jvmXmx = if (manualXmxMb != null) {
            val manualLimit = manualLimitMb(limit, heap.thresholdMb)
            require(normalizeManual(manualXmxMb, manualLimit) == manualXmxMb) {
                appString(R.string.heap_range_hint, manualLimit)
            }
            require(manualXmxMb >= minimumXmx) {
                appString(R.string.heap_minimum_hint, minimumXmx)
            }
            manualXmxMb
        } else {
            if (minimumXmx > limit)
                throw InvalidInput(R.string.heap_exceeds_device_memory, minimumXmx)
            heap.budgetMb?.let { recommend(minOf(it, limit), minimumXmx) }
                ?: FALLBACK_XMX_MB.coerceIn(minimumXmx, limit)
        }
        return withoutHeapOptions(arguments) + listOf("-Xms${initialHeap}M", "-Xmx${jvmXmx}M")
    }

    internal data class HeapBudget(val ramMb: Int, val swapMb: Int) {
        val totalMb: Int get() = ramMb + swapMb
    }

    internal fun heapBudget(memory: DeviceMemory.Ram, swapFreeMb: Int): HeapBudget {
        val ram =
            if (memory.lowMemory) 0 else (memory.availableMb - memory.lowMemoryThresholdMb).coerceAtLeast(
                0
            )
        // zram uses physical memory. Credit only part of its free space.
        val swap = minOf(swapFreeMb / 2, ram, memory.totalMb - memory.availableMb)
        return HeapBudget(ram, swap)
    }

    fun manualLimitMb(totalMb: Int, thresholdMb: Int = 0): Int =
        (totalMb - thresholdMb).coerceAtLeast(0) / MANUAL_STEP_MB * MANUAL_STEP_MB

    fun normalizeManual(value: Int, deviceMb: Int): Int? {
        val limit = manualLimitMb(deviceMb)
        if (limit < MANUAL_MINIMUM_MB) return null
        val bounded = value.coerceIn(MANUAL_MINIMUM_MB, limit)
        return (bounded + MANUAL_STEP_MB / 2) / MANUAL_STEP_MB * MANUAL_STEP_MB
    }

    fun minimumXmxMb(versionJvmArgs: List<String>): Int =
        maxOf(MINIMUM_MB, configuredInitialHeapMb(versionJvmArgs))

    private fun configuredInitialHeapMb(versionJvmArgs: List<String>): Int {
        var initialHeap = 0
        var minimumHeap = 0
        for (option in versionJvmArgs) {
            when {
                option.startsWith("-Xms") -> {
                    initialHeap = heapSizeMb(option, "-Xms")
                    minimumHeap = initialHeap
                }

                option.startsWith("-XX:InitialHeapSize=") -> initialHeap =
                    heapSizeMb(option, "-XX:InitialHeapSize=")

                option.startsWith("-XX:MinHeapSize=") -> minimumHeap =
                    heapSizeMb(option, "-XX:MinHeapSize=")
            }
        }
        return maxOf(initialHeap, minimumHeap)
    }

    // PCL's vanilla allocation bands, applied after reserving space for Android and native code.
    fun recommend(budgetMb: Int, minimumMb: Int): Int {
        require(budgetMb >= minimumMb) {
            appString(R.string.insufficient_heap_memory, budgetMb, minimumMb)
        }
        var remaining = budgetMb.toDouble()
        var allocation = 0.0
        for ((width, fraction) in listOf(1536 to 1.0, 1024 to 0.7, 1536 to 0.4, 4096 to 0.15)) {
            val assigned = minOf(width.toDouble(), remaining * fraction)
            allocation += assigned
            remaining = (remaining - assigned / fraction).coerceAtLeast(0.0)
        }
        return allocation.toInt().coerceAtLeast(minimumMb)
    }

    private fun heapSizeMb(option: String, prefix: String): Int {
        val size = option.removePrefix(prefix)
        val multiplier = when (size.lastOrNull()?.lowercaseChar()) {
            'k' -> 1024L
            'm' -> BYTES_PER_MB
            'g' -> 1024 * BYTES_PER_MB
            't' -> 1024 * 1024 * BYTES_PER_MB
            else -> 1L
        }
        val digits = if (multiplier == 1L) size else size.dropLast(1)
        val value = digits.toLongOrNull()
        require(value != null && value in 0..(Int.MAX_VALUE * BYTES_PER_MB / multiplier)) {
            appString(R.string.invalid_heap_argument, option)
        }
        return ((value * multiplier + BYTES_PER_MB - 1) / BYTES_PER_MB).toInt()
    }
}
