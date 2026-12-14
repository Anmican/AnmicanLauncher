/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import java.io.File
import java.security.MessageDigest
import org.anmican.launcher.R
import org.anmican.launcher.appString

/**
 * 哈希算法。
 *
 * 同一份数据在不同来源里的哈希不是同一种：Mojang 的清单全是 SHA-1，
 * Android 运行时的发布页是 SHA-256。调用方必须显式说出按哪一种校验。
 */
enum class HashAlgorithm(val jcaName: String, val hexLength: Int) {
    SHA1("SHA-1", 40),
    SHA256("SHA-256", 64),
    SHA512("SHA-512", 128);

    fun hexOf(bytes: ByteArray): String {
        val md = MessageDigest.getInstance(jcaName)
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun ofFile(file: File, checkActive: () -> Unit = {}, onBytes: (Long) -> Unit = {}): String {
        val md = MessageDigest.getInstance(jcaName)
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                checkActive()
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
                onBytes(n.toLong())
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun matches(file: File, expected: String): Boolean =
        file.isFile && ofFile(file).equals(expected, ignoreCase = true)
}

/** 「期望哈希」= 算法 + 十六进制值。 */
data class ExpectedHash(val algorithm: HashAlgorithm, val hex: String) {
    init {
        require(hex.length == algorithm.hexLength && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            appString(R.string.must_contain_hexadecimal_digits, algorithm.jcaName, algorithm.hexLength)
        }
    }

    companion object {
        fun sha1(hex: String) = ExpectedHash(HashAlgorithm.SHA1, hex)
        fun sha256(hex: String) = ExpectedHash(HashAlgorithm.SHA256, hex)
    }
}

/** SHA-1 工具。Mojang 的清单全部用 SHA-1 标识文件。 */
object Sha1 {
    fun hex(bytes: ByteArray): String = HashAlgorithm.SHA1.hexOf(bytes)

    fun ofFile(file: File): String = HashAlgorithm.SHA1.ofFile(file)

    fun matches(file: File, expected: String): Boolean = HashAlgorithm.SHA1.matches(file, expected)
}
