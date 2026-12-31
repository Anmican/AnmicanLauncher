/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components

import java.io.InputStream
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.components.layout.ControlLayoutStorage
import org.anmican.launcher.components.layout.MAX_JSON_BYTES
import org.anmican.launcher.components.layout.MAX_ZIP_BYTES
import org.anmican.launcher.jre.JreArchive
import org.anmican.vulkan.DriverBinary

internal class ComponentImportDetector(
    private val layouts: ControlLayoutStorage,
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
        val bytes = input.readPrefix(MAX_ZIP_BYTES + 1)
        if (bytes.size > MAX_ZIP_BYTES) throw InvalidInput(R.string.zip_exceeds_size_limit)
        return if (matchesLayout(bytes)) listOf(ComponentImportKind.LAYOUT) else emptyList()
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
}
