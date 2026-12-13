/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.loader

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.Adler32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.tukaani.xz.LZMAInputStream

/** Client subset of NFPATCHBUNDLE001. Stream entries to avoid holding the Minecraft jar in RAM. */
internal object NeoForgePatches {
    private const val LIMIT = 16 * 1024 * 1024
    private val signature = Regex("META-INF/[^/]+[.](SF|RSA|DSA|EC)")

    fun apply(client: Path, patches: InputStream, destination: Path, checkActive: () -> Unit) {
        ZipFile(client.toFile()).use { source ->
            ZipOutputStream(Files.newOutputStream(destination).buffered()).use { output ->
                output.setLevel(1)
                val directories = HashSet<String>()
                fun begin(name: String) {
                    val slash = name.lastIndexOf('/')
                    if (slash >= 0) {
                        val directory = name.substring(0, slash + 1)
                        if (directories.add(directory)) {
                            output.putNextEntry(ZipEntry(directory).apply { time = 0L })
                            output.closeEntry()
                        }
                    }
                    output.putNextEntry(ZipEntry(name).apply { time = 0L })
                }

                val changed = HashSet<String>()
                DataInputStream(
                    LZMAInputStream(
                        patches.buffered(),
                        32768
                    ).buffered()
                ).use { input ->
                    require(
                        String(
                            input.bytes(16),
                            Charsets.US_ASCII
                        ) == "NFPATCHBUNDLE001"
                    ) { appString(R.string.unsupported_neoforge_patch_format) }
                    val count = input.readInt()
                    require(count in 1..100000 && input.readUnsignedByte() and 1 != 0)
                    var total = 0L
                    repeat(count) {
                        checkActive()
                        val flags = input.readUnsignedByte()
                        val op = flags and 24
                        require(flags < 32 && op != 24)
                        val path = input.readUTF()
                        require(!path.startsWith('/') && ".." !in path.split('/') && '\\' !in path)
                        val checksum = if (op == 8) input.readInt() else 0
                        val data = input.bytes(input.readInt())
                        total += data.size
                        require(total <= 128L * 1024 * 1024)
                        if (flags and 1 == 0) return@repeat
                        if (!changed.add(path))
                            throw InvalidInput(R.string.duplicate_client_patch, path)
                        val entry = source.getEntry(path)
                        if ((op == 0) != (entry == null))
                            throw InvalidInput(R.string.incompatible_client_and_patch, path)
                        if (op == 16) return@repeat
                        val result = if (entry == null) data else {
                            require(entry.size in 0..LIMIT.toLong())
                            val base = source.getInputStream(entry).use { it.readBytes() }
                            if (Adler32().apply { update(base) }.value.toInt() != checksum)
                                throw InvalidInput(R.string.patch_source_verification_failed, path)
                            gdiff(base, data)
                        }
                        begin(path)
                        output.write(result)
                        output.closeEntry()
                    }
                    require(changed.isNotEmpty() && input.read() == -1)
                }
                val buffer = ByteArray(16384)
                for (entry in source.entries()) {
                    checkActive()
                    if (entry.isDirectory || entry.name in changed || signature.matches(entry.name)) continue
                    begin(entry.name)
                    source.getInputStream(entry).use { input ->
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                    output.closeEntry()
                }
            }
        }
    }

    private fun DataInputStream.bytes(size: Int): ByteArray {
        require(size in 0..LIMIT)
        return ByteArray(size).also { readFully(it) }
    }

    /** GDIFF v4 literal and copy commands. */
    internal fun gdiff(base: ByteArray, patch: ByteArray): ByteArray {
        val input = DataInputStream(patch.inputStream())
        require(input.readInt() == 0xd1ffd1ff.toInt() && input.readUnsignedByte() == 4)
        val output = ByteArrayOutputStream(base.size)
        while (true) {
            val command = input.readUnsignedByte()
            if (command == 0) break
            val offset = when (command) {
                in 249..251 -> input.readUnsignedShort().toLong()
                in 252..254 -> input.readInt().toLong()
                255 -> input.readLong()
                else -> 0L
            }
            val length = when (command) {
                249, 252 -> input.readUnsignedByte()
                247, 250, 253 -> input.readUnsignedShort()
                248, 251, 254, 255 -> input.readInt()
                else -> command
            }
            require(length in 0..(LIMIT - output.size()))
            if (command < 249) output.write(input.bytes(length))
            else {
                require(offset >= 0 && offset <= base.size - length)
                output.write(base, offset.toInt(), length)
            }
        }
        require(input.read() == -1)
        return output.toByteArray()
    }
}
