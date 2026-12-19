/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.layout

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.SerializationException
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.storage.deleteTree
import org.anmican.launcher.components.common.storage.withStagingDirectory
import org.anmican.overlay.io.AssetControlPackSource
import org.anmican.overlay.io.ControlPackSource
import org.anmican.overlay.io.DEFAULT_CONTROL_LAYOUT_ASSET_DIR
import org.anmican.overlay.io.DirectoryControlPackSource
import org.anmican.overlay.io.LayoutResourcePath
import org.anmican.overlay.model.AclControlLayout
import org.anmican.overlay.model.AclLayoutInfo
import org.anmican.overlay.model.AclLayoutSerializer
import org.anmican.overlay.model.AclParseException
import org.anmican.overlay.model.AclText

internal const val BUILTIN_LAYOUT_ID = "builtin-default"
internal const val MAX_JSON_BYTES = 4 * 1024 * 1024
internal const val MAX_ZIP_BYTES = 16 * 1024 * 1024
internal const val MAX_UNZIPPED_BYTES = 32 * 1024 * 1024
internal const val MAX_ZIP_ENTRIES = 512

internal enum class ExportFormat {
    JSON,
    ZIP,
}

internal data class ExportSpec(
    val format: ExportFormat,
    val suggestedFileName: String,
    val mimeType: String,
)

internal data class ResolvedControlLayout(
    val id: String,
    val layout: AclControlLayout,
    val source: ControlPackSource,
    val builtIn: Boolean,
)

internal data class StoredControlLayout(
    val id: String,
    val displayName: String,
    val internalName: String = displayName,
    val author: String,
    val versionName: String,
    val description: String,
    val resourceFileCount: Int = 0,
    val builtIn: Boolean = false,
    val valid: Boolean = true,
    val errorMessage: String? = null,
)

internal class ControlLayoutStorage(
    private val rootDir: File,
    private val builtInSource: ControlPackSource,
) {
    fun listAll(locale: Locale = Locale.getDefault()): List<StoredControlLayout> {
        val result = mutableListOf(
            inspectSource(BUILTIN_LAYOUT_ID, builtInSource, builtIn = true, locale = locale),
        )
        val rootPath = rootDir.toPath()
        if (!Files.isDirectory(rootPath, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(rootPath)) {
            return result
        }

        val dirs = rootDir.listFiles { file ->
            val p = file.toPath()
            Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) &&
                !Files.isSymbolicLink(p) &&
                !file.name.startsWith('.') &&
                file.name != BUILTIN_LAYOUT_ID
        }?.sortedWith(
            compareByDescending<File> { it.lastModified() }.thenBy { it.name },
        ) ?: emptyList()

        for (dir in dirs) {
            result += inspectSource(dir.name, DirectoryControlPackSource(dir), builtIn = false, locale = locale)
        }
        return result
    }

    fun importPackage(
        rawBytes: ByteArray,
        suggestedName: String? = null,
        locale: Locale = Locale.getDefault(),
    ): StoredControlLayout {
        val [layout, files] = if (isZipArchive(rawBytes)) readZip(rawBytes)
        else readJson(rawBytes) to mapOf(listOf("layout.json") to rawBytes)
        val folderName = pickUniqueFolderName(layout.info.name.resolve(locale), suggestedName)
        ensureRootDir()
        val target = File(rootDir, folderName)
        withStagingDirectory(rootDir.toPath()) { staging ->
            for ([segments, content] in files) {
                val file = segments.fold(staging) { path, segment -> path.resolve(segment) }
                Files.createDirectories(file.parent)
                Files.write(file, content)
            }
            moveDirectory(staging, target.toPath())
        }
        return inspectSource(target.name, DirectoryControlPackSource(target), builtIn = false, locale = locale)
    }

    fun inspectPackage(rawBytes: ByteArray): AclControlLayout =
        if (isZipArchive(rawBytes)) readZip(rawBytes).first else readJson(rawBytes)

    private fun readJson(rawBytes: ByteArray): AclControlLayout {
        if (rawBytes.size > MAX_JSON_BYTES) throw InvalidInput(R.string.json_exceeds_4_mib)
        return decodeLayoutOrThrow(rawBytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
    }

    private fun readZip(rawBytes: ByteArray): Pair<AclControlLayout, Map<List<String>, ByteArray>> {
        if (rawBytes.size > MAX_ZIP_BYTES) throw InvalidInput(R.string.zip_exceeds_16_mib)
        val rawEntries = LinkedHashMap<List<String>, ByteArray>()
        var totalUncompressed = 0L
        var entryCount = 0

        ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
            val buffer = ByteArray(8192)
            while (true) {
                val entry: ZipEntry = zis.nextEntry ?: break
                if (++entryCount > MAX_ZIP_ENTRIES) {
                    throw InvalidInput(R.string.archive_exceeds_entries, MAX_ZIP_ENTRIES)
                }
                val rawEntryName = entry.name
                val segments = if (entry.isDirectory) null else {
                    LayoutResourcePath.normalizeRelativePath(rawEntryName)
                        ?: throw InvalidInput(R.string.invalid_archive_path, rawEntryName)
                }
                val out = if (segments != null && !isIgnoredArchiveMetadata(segments)) ByteArrayOutputStream() else null
                while (true) {
                    val read = zis.read(buffer)
                    if (read < 0) break
                    totalUncompressed += read
                    if (totalUncompressed > MAX_UNZIPPED_BYTES) {
                        throw InvalidInput(R.string.unpacked_size_exceeds_32_mib)
                    }
                    out?.write(buffer, 0, read)
                }
                zis.closeEntry()
                if (segments != null && out != null) {
                    if (rawEntries.containsKey(segments)) {
                        throw InvalidInput(R.string.duplicate_archive_path, rawEntryName)
                    }
                    rawEntries[segments] = out.toByteArray()
                }
            }
        }

        if (rawEntries.isEmpty()) throw InvalidInput(R.string.empty_archive)
        val unwrapped = unwrapSingleRootFolder(rawEntries)
        val mainEntry = findRootMainJsonEntry(unwrapped.keys)
            ?: throw InvalidInput(R.string.layout_root_invalid)
        val mainBytes = unwrapped.getValue(mainEntry)
        if (mainBytes.size > MAX_JSON_BYTES) {
            throw InvalidInput(R.string.main_layout_json_exceeds_4_mib)
        }
        return readJson(mainBytes) to unwrapped
    }

    fun rename(
        id: String,
        newName: String,
        locale: Locale = Locale.getDefault(),
    ): StoredControlLayout {
        val currentDir = requireImportedDir(id)
        val sanitized = sanitizeFolderName(newName)
            ?: throw InvalidInput(R.string.empty_or_invalid_layout_name)
        if (sanitized == id) {
            return inspectSource(currentDir.name, DirectoryControlPackSource(currentDir), builtIn = false, locale = locale)
        }
        val targetDir = File(rootDir, sanitized)
        require(!Files.exists(targetDir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            appString(R.string.layout_already_exists, sanitized)
        }
        moveDirectory(currentDir.toPath(), targetDir.toPath())
        return inspectSource(targetDir.name, DirectoryControlPackSource(targetDir), builtIn = false, locale = locale)
    }

    fun delete(id: String): Boolean {
        if (!isValidImportedId(id)) return false
        val path = File(rootDir, id).toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path)) {
            return false
        }
        return deleteTree(path)
    }

    fun inspectExport(id: String, locale: Locale = Locale.getDefault()): ExportSpec {
        val source = sourceForId(id)
        val files = source.listFiles()
        val mainJson = findRootMainJsonPath(files)
            ?: throw InvalidInput(R.string.no_valid_json_in_layout_directory)
        val baseName = if (id == BUILTIN_LAYOUT_ID) {
            val builtInName = inspectSource(BUILTIN_LAYOUT_ID, source, builtIn = true, locale = locale).displayName
            sanitizeFolderName(builtInName) ?: "Bedrock_Minimal"
        } else {
            id
        }
        val isSingleJsonOnly = files.size == 1 && files[0] == mainJson
        return if (isSingleJsonOnly) {
            ExportSpec(
                format = ExportFormat.JSON,
                suggestedFileName = "$baseName.json",
                mimeType = "application/json",
            )
        } else {
            ExportSpec(
                format = ExportFormat.ZIP,
                suggestedFileName = "$baseName.zip",
                mimeType = "application/zip",
            )
        }
    }

    fun exportTo(id: String, output: OutputStream) {
        val source = sourceForId(id)
        val files = source.listFiles()
        val mainJson = findRootMainJsonPath(files)
            ?: throw InvalidInput(R.string.no_valid_json_in_layout_directory)

        val isSingleJsonOnly = files.size == 1 && files[0] == mainJson
        if (isSingleJsonOnly) {
            val stream = source.open(mainJson)
                ?: throw InvalidInput(R.string.no_valid_json_in_layout_directory)
            stream.use { it.copyTo(output) }
        } else {
            ZipOutputStream(output).use { zos ->
                for (relativePath in files) {
                    val stream = source.open(relativePath) ?: continue
                    zos.putNextEntry(ZipEntry(relativePath))
                    stream.use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
    }

    fun loadResolved(selectedId: String?): ResolvedControlLayout {
        if (!selectedId.isNullOrBlank() && selectedId != BUILTIN_LAYOUT_ID && isValidImportedId(selectedId)) {
            val source = DirectoryControlPackSource(File(rootDir, selectedId))
            val imported = runCatching { loadFromSource(source) }.getOrNull()
            if (imported != null) {
                return ResolvedControlLayout(id = selectedId, layout = imported, source = source, builtIn = false)
            }
        }
        val builtIn = runCatching { loadFromSource(builtInSource) }.getOrNull()
            ?: AclControlLayout(
                info = AclLayoutInfo(name = AclText.Plain(appString(R.string.built_in_default_layout))),
            )
        return ResolvedControlLayout(id = BUILTIN_LAYOUT_ID, layout = builtIn, source = builtInSource, builtIn = true)
    }

    private fun sourceForId(id: String): ControlPackSource =
        if (id == BUILTIN_LAYOUT_ID) builtInSource else DirectoryControlPackSource(requireImportedDir(id))

    private fun loadFromSource(source: ControlPackSource): AclControlLayout? {
        val mainJson = findRootMainJsonPath(source.listFiles()) ?: return null
        val raw = source.open(mainJson, MAX_JSON_BYTES.toLong())?.use {
            it.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
        } ?: return null
        return AclLayoutSerializer.decode(raw)
    }

    private fun inspectSource(
        id: String,
        source: ControlPackSource,
        builtIn: Boolean,
        locale: Locale,
    ): StoredControlLayout {
        val files = source.listFiles()
        val mainJson = findRootMainJsonPath(files)
        if (mainJson == null) {
            return StoredControlLayout(
                id = id,
                displayName = if (builtIn) appString(R.string.built_in_default_layout) else id,
                internalName = "",
                author = "",
                versionName = "",
                description = "",
                resourceFileCount = files.size,
                builtIn = builtIn,
                valid = false,
                errorMessage = appString(R.string.no_valid_layout_json_found),
            )
        }
        val extraCount = (files.size - 1).coerceAtLeast(0)
        return runCatching {
            val raw = source.open(mainJson, MAX_JSON_BYTES.toLong())?.use {
                it.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
            } ?: error(appString(R.string.no_valid_layout_json_found))
            val layout = AclLayoutSerializer.decode(raw)
            val displayName = if (builtIn) {
                layout.info.name.resolve(locale).ifBlank { appString(R.string.built_in_default_layout) }
            } else {
                id
            }
            toStored(
                id = id,
                displayName = displayName,
                layout = layout,
                resourceFileCount = extraCount,
                builtIn = builtIn,
                locale = locale,
            )
        }.getOrElse { error ->
            StoredControlLayout(
                id = id,
                displayName = if (builtIn) appString(R.string.built_in_default_layout) else id,
                internalName = "",
                author = "",
                versionName = "",
                description = "",
                resourceFileCount = extraCount,
                builtIn = builtIn,
                valid = false,
                errorMessage = friendlyParseError(error),
            )
        }
    }

    private fun findRootMainJsonPath(relativePaths: List<String>): String? {
        val rootJsonPaths = relativePaths.filter {
            '/' !in it && it.endsWith(".json", ignoreCase = true)
        }
        rootJsonPaths.firstOrNull { it.equals("layout.json", ignoreCase = true) }
            ?.let { return it }
        return rootJsonPaths.singleOrNull()
    }

    private fun unwrapSingleRootFolder(
        entries: Map<List<String>, ByteArray>,
    ): Map<List<String>, ByteArray> {
        val allHaveNested = entries.keys.all { it.size >= 2 }
        if (!allHaveNested) return entries
        val firstTop = entries.keys.first().first()
        if (entries.keys.all { it.first() == firstTop }) {
            return entries.mapKeys { (segments, _) -> segments.drop(1) }
        }
        return entries
    }

    private fun findRootMainJsonEntry(keys: Set<List<String>>): List<String>? {
        val rootJsonKeys = keys.filter {
            it.size == 1 && it[0].endsWith(".json", ignoreCase = true)
        }
        rootJsonKeys.firstOrNull { it[0].equals("layout.json", ignoreCase = true) }
            ?.let { return it }
        return rootJsonKeys.singleOrNull()
    }

    private fun isIgnoredArchiveMetadata(segments: List<String>): Boolean =
        segments.first() == "__MACOSX" || segments.last() == ".DS_Store"

    private fun isZipArchive(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes[0] != 0x50.toByte() || bytes[1] != 0x4B.toByte()) return false
        return (bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) ||
            (bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte())
    }

    private fun decodeLayoutOrThrow(text: String): AclControlLayout = try {
        AclLayoutSerializer.decode(text)
    } catch (error: Exception) {
        throw IllegalArgumentException(friendlyParseError(error), error)
    }

    private fun pickUniqueFolderName(primary: String, secondary: String?): String {
        val base = sanitizeFolderName(primary)
            ?: secondary?.let(::sanitizeFolderName)
            ?: "layout"
        if (!File(rootDir, base).exists()) return base
        var suffix = 2
        while (true) {
            val candidate = "$base ($suffix)"
            if (!File(rootDir, candidate).exists()) return candidate
            suffix++
        }
    }

    private fun sanitizeFolderName(raw: String): String? {
        val replaced = buildString {
            for (ch in raw.trim()) {
                when {
                    ch.code < 0x20 || ch in "\\/:*?\"<>|" -> append('_')
                    else -> append(ch)
                }
            }
        }.trim(' ', '.').take(64).trim(' ', '.')
        if (replaced.isEmpty() || replaced == "." || replaced == "..") return null
        if (replaced.startsWith('.') || replaced == BUILTIN_LAYOUT_ID) return null
        return replaced
    }

    private fun isValidImportedId(id: String): Boolean {
        if (id.isBlank() || id == "." || id == ".." || id == BUILTIN_LAYOUT_ID || id.startsWith('.')) {
            return false
        }
        return id.indexOf('/') < 0 && id.indexOf('\\') < 0 && id.indexOf('\u0000') < 0
    }

    private fun requireImportedDir(id: String): File {
        if (!isValidImportedId(id)) throw InvalidInput(R.string.invalid_layout_id)
        val dir = File(rootDir, id)
        val p = dir.toPath()
        require(Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(p)) {
            appString(R.string.layout_directory_missing)
        }
        return dir
    }

    private fun ensureRootDir() {
        val rootPath = rootDir.toPath()
        if (Files.isSymbolicLink(rootPath)) throw InvalidInput(R.string.layout_root_is_symlink)
        if (!rootDir.exists()) {
            if (!rootDir.mkdirs() && !rootDir.isDirectory) {
                throw InvalidState(R.string.cannot_create_control_layout_directory)
            }
        }
    }

    private fun moveDirectory(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target)
        }
    }

    private fun toStored(
        id: String,
        displayName: String,
        layout: AclControlLayout,
        resourceFileCount: Int,
        builtIn: Boolean,
        locale: Locale,
    ): StoredControlLayout {
        val internal = layout.info.name.resolve(locale).trim().ifEmpty { displayName }
        return StoredControlLayout(
            id = id,
            displayName = displayName,
            internalName = internal,
            author = layout.info.author?.resolve(locale)?.trim().orEmpty(),
            versionName = layout.info.version?.trim().orEmpty(),
            description = layout.info.description?.resolve(locale)?.trim().orEmpty(),
            resourceFileCount = resourceFileCount,
            builtIn = builtIn,
            valid = true,
            errorMessage = null,
        )
    }

    private fun friendlyParseError(error: Throwable): String {
        val msg = error.message.orEmpty()
        return when {
            msg.contains("formatVersion", ignoreCase = true) -> appString(R.string.unsupported_layout_version)
            error is AclParseException -> msg.ifBlank { appString(R.string.invalid_acl_control_layout_json) }
            error is SerializationException -> appString(R.string.invalid_acl_control_layout_json)
            else -> msg.ifBlank { appString(R.string.invalid_acl_control_layout_json) }
        }
    }

    companion object {
        fun forContext(context: Context): ControlLayoutStorage {
            val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
            return ControlLayoutStorage(
                rootDir = File(baseDir, "control-layouts"),
                builtInSource = AssetControlPackSource(context.assets, DEFAULT_CONTROL_LAYOUT_ASSET_DIR),
            )
        }
    }
}
