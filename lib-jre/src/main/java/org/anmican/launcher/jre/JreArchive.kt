/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.jre

import com.github.luben.zstd.ZstdInputStreamNoFinalizer
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdUtils
import org.tukaani.xz.XZInputStream

/** 解包到调用方创建的目录。导入失败时由调用方清理。 */
object JreArchive {
    fun matchesCompressionHeader(header: ByteArray): Boolean =
        XZCompressorInputStream.matches(header, header.size) || ZstdUtils.matches(header, header.size)

    fun hasTarHeader(input: InputStream): Boolean = try {
        decompress(input)?.use { tar ->
            val header = ByteArray(512)
            java.io.DataInputStream(tar).readFully(header)
            header[0] != 0.toByte() &&
                org.apache.commons.compress.archivers.tar.TarUtils.verifyCheckSum(header)
        } ?: false
    } catch (_: IOException) {
        false
    }

    private const val MAX_BYTES = 1024L * 1024 * 1024
    private const val MAX_FILES = 20_000
    fun unpackInto(
        input: InputStream,
        home: Path,
        resolve: (Int, Array<out Any?>) -> String,
        progress: (String) -> Unit = {},
    ): RuntimeReport {
        val image = JreImage(home, resolve)
        check(Files.isDirectory(home)) { image.getString(R.string.jre_extraction_directory_missing) }
        return run {
            val unpack = Files.createDirectory(home.resolve(".unpack"))
            image.extract(input, unpack, progress)
            val root = if (Files.isRegularFile(unpack.resolve("release"))) unpack else {
                val roots = Files.list(unpack).use { paths ->
                    paths.filter {
                        Files.isDirectory(it) && Files.isRegularFile(it.resolve("release"))
                    }.toList()
                }
                check(roots.size == 1) { image.getString(R.string.jre_invalid_jre_root) }
                roots.single()
            }
            val report = JreImage(root, resolve).requireValid()
            Files.list(root).use { paths ->
                paths.forEach { source ->
                    check(source.fileName.toString() != ".unpack") { image.getString(R.string.jre_conflicting_archive_paths) }
                    Files.move(source, home.resolve(source.fileName))
                }
            }
            Files.walk(unpack).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
            }
            report.copy(home = home)
        }
    }

    private fun JreImage.extract(input: InputStream, root: Path, progress: (String) -> Unit) {
        val files = hashSetOf<String>()
        val links = mutableListOf<Pair<Path, Path>>()
        var total = 0L
        var entries = 0
        (decompress(input) ?: throw IOException(getString(R.string.jre_unsupported_jre_archive))).use { decoded ->
            val tar = TarArchiveInputStream(decoded)
            while (true) {
                val entry = tar.nextEntry ?: break
                check(++entries <= MAX_FILES) { getString(R.string.jre_too_many_files_in_jre_archive) }
                var name = entry.name.removeSuffix("/")
                while (name.startsWith("./")) name = name.removePrefix("./")
                if (name.isEmpty() || name == ".") {
                    check(entry.isDirectory); continue
                }
                safeName(name)
                val target = root.resolve(name).normalize()
                check(target.startsWith(root)) { getString(R.string.jre_archive_path_outside_destination) }
                when {
                    entry.isDirectory -> Files.createDirectories(target)
                    entry.isSymbolicLink || entry.isLink -> {
                        check(files.add(name)) { getString(R.string.jre_duplicate_archive_file, name) }
                        val link = entry.linkName
                        check(
                            !link.startsWith('/') && ':' !in link && '\\' !in link && link.none(
                                Char::isISOControl
                            )
                        ) { getString(R.string.jre_archive_link_outside_destination) }
                        val source =
                            (if (entry.isSymbolicLink) target.parent else root).resolve(link)
                                .normalize()
                        check(source.startsWith(root) && source != target) { getString(R.string.jre_archive_link_outside_destination) }
                        links += target to source
                    }

                    entry.isFile -> {
                        check(files.add(name)) { getString(R.string.jre_duplicate_archive_file, name) }
                        progress(getString(R.string.jre_extracting, name))
                        Files.createDirectories(target.parent)
                        Files.newOutputStream(target, CREATE_NEW).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = tar.read(buffer)
                                if (count < 0) break
                                total += count
                                check(total <= MAX_BYTES) { getString(R.string.jre_extracted_jre_exceeds_size_limit) }
                                output.write(buffer, 0, count)
                            }
                        }
                    }

                    else -> error(getString(R.string.jre_unsupported_archive_entry, name))
                }
            }
            // 读到压缩流末尾，让解码器完成尾部校验。
            val buffer = ByteArray(8192)
            while (true) {
                val count = decoded.read(buffer)
                if (count < 0) break
                total += count
                check(total <= MAX_BYTES) { getString(R.string.jre_extracted_jre_exceeds_size_limit) }
            }
        }
        // 普通文件解包后再复制链接目标，使指向后续条目的链接也能展开。
        while (links.isNotEmpty()) {
            val ready = links.filter { Files.isRegularFile(it.second) }
            check(ready.isNotEmpty()) { getString(R.string.jre_unresolved_links_in_jre_archive) }
            for ((target, source) in ready) {
                total += Files.size(source)
                check(total <= MAX_BYTES) { getString(R.string.jre_extracted_jre_exceeds_size_limit) }
                Files.createDirectories(target.parent)
                Files.copy(source, target)
            }
            links.removeAll(ready.toSet())
        }
    }

    private fun decompress(input: InputStream): InputStream? {
        val source = input.buffered()
        val header = ByteArray(6)
        source.mark(header.size)
        var length = 0
        while (length < header.size) {
            val byte = source.read()
            if (byte < 0) break
            header[length++] = byte.toByte()
        }
        source.reset()
        return when {
            XZCompressorInputStream.matches(header, length) -> XZInputStream(source, 256 * 1024)
            ZstdUtils.matches(header, length) -> ZstdInputStreamNoFinalizer(source).setLongMax(27)
            else -> null
        }
    }

    private fun JreImage.safeName(name: String) {
        check(
            !name.startsWith('/') && '\\' !in name && ':' !in name && name.none(Char::isISOControl) &&
                    name.split('/')
                        .none { it.isEmpty() || it == "." || it == ".." }) { getString(R.string.jre_invalid_archive_path) }
    }

}
