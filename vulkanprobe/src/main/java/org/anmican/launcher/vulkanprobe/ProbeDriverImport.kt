/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.vulkanprobe

import java.io.File
import java.io.InputStream
import org.anmican.vulkan.DriverBinary

/** 单个驱动 SO；依赖额外私有库的驱动包需要另行适配，不能假定所有厂商共用一份驱动。 */
object ProbeDriverImport {
    class DestinationExists : IllegalArgumentException()
    private const val MAX_BYTES = 128L * 1024 * 1024

    /**
     * 只接受单个 ELF64、小端、ET_DYN、AArch64 文件，最多 128 MiB，不解 ZIP。
     * 默认写入 .part 后替换候选文件；direct 用于已登记导入操作的新目录，失败时删除未完成文件。
     * 两种模式均流式计算 SHA-256。
     * 格式检查不代表依赖齐全或设备兼容；实际加载仍交给独立 probe 进程。
     */
    fun copy(input: InputStream, destination: File, direct: Boolean = false): String {
        if (direct && destination.exists()) throw DestinationExists()
        java.nio.file.Files.createDirectories(destination.parentFile!!.toPath())
        val part =
            if (direct) destination else File(destination.parentFile, destination.name + ".part")
        var complete = false
        try {
            var hash: String? = null
            (if (direct) java.nio.file.Files.newOutputStream(
                part.toPath(),
                java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE
            )
            else part.outputStream()).use { output ->
                hash = DriverBinary.validateAndCopy(input, output)
            }
            if (!direct) java.nio.file.Files.move(
                part.toPath(),
                destination.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
            complete = true
            return requireNotNull(hash)
        } finally {
            if (!direct || !complete) part.delete()
        }
    }
}
