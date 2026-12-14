/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components

import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.components.layout.ControlLayoutStorage
import org.anmican.launcher.components.layout.MAX_JSON_BYTES
import org.anmican.launcher.components.layout.MAX_ZIP_BYTES
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.jre.JreArchive
import org.anmican.vulkan.DriverBinary

internal class ComponentImportDetector(
    private val cacheDirectory: Path,
    private val layouts: ControlLayoutStorage,
    private val natives: RuntimeNativePackages,
) {
    fun detect(source: InputStream): List<ComponentImportKind> = source.buffered().use { input ->
        input.mark(64)
        val header = input.readPrefix(64)
        input.reset()
        when {
            isZip(header) -> inspectZip(input)
            DriverBinary.matchesHeader(header) -> listOf(ComponentImportKind.VULKAN)
            JreArchive.matchesCompressionHeader(header) ->
                if (JreArchive.hasTarHeader(input)) listOf(ComponentImportKind.JRE) else emptyList()

            else -> inspectJson(input)
        }
    }

    private fun inspectJson(input: InputStream): List<ComponentImportKind> {
        val bytes = input.readPrefix(MAX_JSON_BYTES + 1)
        if (bytes.size <= MAX_JSON_BYTES && matchesLayout(bytes)) return listOf(ComponentImportKind.LAYOUT)
        return emptyList()
    }

    private fun inspectZip(input: InputStream): List<ComponentImportKind> {
        val temporary = Files.createTempFile(cacheDirectory, "component-share-", ".zip")
        try {
            val maximum = RuntimeNativePackages.MAX_ARCHIVE
            val size = Files.newOutputStream(temporary).use { output ->
                input.copyBoundedTo(output, maximum)
            }
            return buildList {
                if (size <= MAX_ZIP_BYTES && matchesLayout(Files.readAllBytes(temporary))) {
                    add(ComponentImportKind.LAYOUT)
                }
                val matchesNatives = runCatching {
                    ZipFile(temporary.toFile()).use { zip ->
                        val manifest = natives.inspectArchive(zip)
                        manifest.libraries.all { zip.getEntry(it.path)?.size == it.size }
                    }
                }.getOrDefault(false)
                if (matchesNatives) add(ComponentImportKind.NATIVES)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun matchesLayout(bytes: ByteArray): Boolean = runCatching {
        layouts.inspectPackage(bytes)
    }.isSuccess

    private fun isZip(header: ByteArray): Boolean =
        header.take(4) == listOf<Byte>(0x50, 0x4b, 3, 4) ||
                header.take(4) == listOf<Byte>(0x50, 0x4b, 5, 6)

    private fun InputStream.readPrefix(maximum: Int): ByteArray {
        val bytes = ByteArray(maximum)
        var size = 0
        while (size < maximum) {
            val count = read(bytes, size, maximum - size)
            if (count < 0) return bytes.copyOf(size)
            size += count
        }
        return bytes
    }

    private fun InputStream.copyBoundedTo(output: OutputStream, maximum: Long): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) return total
            total += read
            if (total > maximum) throw InvalidInput(R.string.zip_exceeds_size_limit)
            output.write(buffer, 0, read)
        }
    }
}
