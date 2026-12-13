/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.utils

import android.app.ActivityManager
import android.content.Context
import java.io.File
import java.io.IOException
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R

/** Android RAM and Linux swap readings in MiB. */
object DeviceMemory {
    data class Ram(
        val totalMb: Int,
        val availableMb: Int,
        val lowMemoryThresholdMb: Int,
        val lowMemory: Boolean,
    )

    fun readRam(context: Context): Ram {
        val manager = checkNotNull(context.getSystemService(ActivityManager::class.java))
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val total = toMiB(info.totalMem)
        if (total <= 0) throw InvalidInput(R.string.cannot_determine_total_device_memory)
        return Ram(
            total,
            toMiB(info.availMem).coerceAtMost(total),
            toMiB(info.threshold),
            info.lowMemory
        )
    }

    fun readSwapFreeMb(): Int = try {
        File("/proc/meminfo").useLines(block = ::parseSwapFreeMb)
    } catch (_: IOException) {
        0
    } catch (_: SecurityException) {
        0
    }

    internal fun parseSwapFreeMb(lines: Sequence<String>): Int {
        val swapFree = lines.firstOrNull { it.startsWith("SwapFree:") } ?: return 0
        val kib = SWAP_FREE.matchEntire(swapFree)?.groupValues?.get(1)?.toLongOrNull() ?: return 0
        return (kib / 1024).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private val SWAP_FREE = Regex("""SwapFree:\s+(\d+)\s+kB\s*""")

    internal fun toMiB(bytes: Long): Int =
        (bytes / (1024L * 1024L)).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
}
