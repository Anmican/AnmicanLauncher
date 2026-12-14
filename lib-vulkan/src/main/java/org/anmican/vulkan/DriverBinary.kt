/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.vulkan

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Validates, copies, and hashes Vulkan driver binaries. */
object DriverBinary {
    class InvalidDriver(val reason: Int) : IllegalArgumentException()

    private const val ELF_HEADER_BYTES = 64
    private const val MAX_BYTES = 128L * 1024 * 1024

    fun matchesHeader(header: ByteArray): Boolean =
        header.size >= ELF_HEADER_BYTES &&
            header.take(6) == listOf<Byte>(0x7f, 0x45, 0x4c, 0x46, 2, 1) &&
            header[16] == 3.toByte() && header[17] == 0.toByte() &&
            header[18] == 0xb7.toByte() && header[19] == 0.toByte()

    fun sha256(file: File): String = file.inputStream().use(::sha256)

    fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Checks the ELF header and size, then copies and hashes the bytes using caller-owned streams. */
    fun validateAndCopy(input: InputStream, output: OutputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val header = ByteArray(ELF_HEADER_BYTES)
        var read = 0
        while (read < header.size) {
            val count = input.read(header, read, header.size - read)
            if (count <= 0) throw InvalidDriver(R.string.driver_incomplete_file)
            read += count
        }
        if (!matchesHeader(header)) throw InvalidDriver(R.string.driver_format_hint)
        output.write(header)
        digest.update(header)
        var total = header.size.toLong()
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > MAX_BYTES) throw InvalidDriver(R.string.driver_exceeds_128_mib)
            output.write(buffer, 0, count)
            digest.update(buffer, 0, count)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
