/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.layout

import android.content.Context
import android.content.res.AssetManager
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
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.SerializationException
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.overlay.io.LayoutResourcePath
import org.anmican.overlay.model.ControlLayout
import org.anmican.overlay.model.ControlLayoutSerializer
import org.anmican.overlay.model.DefaultOverlayLayout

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
    val layout: ControlLayout,
    val directory: File?,
    val builtIn: Boolean,
)

internal data class StoredControlLayout(
    val id: String,
    val displayName: String,
    val internalName: String = displayName,
    val author: String,
    val versionName: String,
    val description: String,
    val layerCount: Int,
    val buttonCount: Int,
    val textBoxCount: Int,
    val joystickCount: Int,
    val resourceFileCount: Int = 0,
    val builtIn: Boolean = false,
    val valid: Boolean = true,
    val errorMessage: String? = null,
)

internal class ControlLayoutStorage(
    private val rootDir: File,
    private val assetManager: AssetManager? = null,
) {
    fun listAll(locale: Locale = Locale.getDefault()): List<StoredControlLayout> {
        val result = mutableListOf(buildBuiltInEntry(locale))
        if (!Files.isDirectory(rootDir.toPath(), LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(rootDir.toPath())) {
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
            result += inspectDirectory(dir, locale)
        }
        return result
    }

    fun importPackage(
        rawBytes: ByteArray,
        suggestedName: String? = null,
        locale: Locale = Locale.getDefault(),
    ): StoredControlLayout {
        if (isZipArchive(rawBytes)) {
            return importZip(rawBytes, suggestedName, locale)
        }
        return importSingleJson(rawBytes, suggestedName, locale)
    }

    fun inspectPackage(rawBytes: ByteArray): ControlLayout =
        if (isZipArchive(rawBytes)) readZip(rawBytes).first else readJson(rawBytes)

    private fun readJson(rawBytes: ByteArray): ControlLayout {
        if (rawBytes.size > MAX_JSON_BYTES) throw InvalidInput(R.string.json_exceeds_4_mib)
        return decodeLayoutOrThrow(rawBytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
    }

    private fun importSingleJson(
        rawBytes: ByteArray,
        suggestedName: String?,
        locale: Locale,
    ): StoredControlLayout {
        val layout = readJson(rawBytes)

        val folderName = pickUniqueFolderName(layout.info.name.resolve(locale), suggestedName)
        ensureRootDir()
        val stagingDir = File(rootDir, ".staging-${UUID.randomUUID()}")
        try {
            if (!stagingDir.mkdirs())
                throw InvalidState(R.string.cannot_create_temporary_layout_directory)
            File(stagingDir, "layout.json").writeBytes(rawBytes)
            val targetDir = File(rootDir, folderName)
            moveDirectory(stagingDir.toPath(), targetDir.toPath())
            return inspectDirectory(targetDir, locale)
        } catch (error: Throwable) {
            deleteTreeNoFollow(stagingDir.toPath())
            throw error
        }
    }

    private fun readZip(rawBytes: ByteArray): Pair<ControlLayout, Map<List<String>, ByteArray>> {
        if (rawBytes.size > MAX_ZIP_BYTES) throw InvalidInput(R.string.zip_exceeds_16_mib)
        val rawEntries = LinkedHashMap<List<String>, ByteArray>()
        var totalUncompressed = 0L
        var entryCount = 0

        ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
            val buffer = ByteArray(8192)
            while (true) {
                val entry: ZipEntry = zis.nextEntry ?: break
                if (++entryCount > MAX_ZIP_ENTRIES)
                    throw InvalidInput(R.string.archive_exceeds_entries, MAX_ZIP_ENTRIES)
                val rawEntryName = entry.name
                val segments = if (entry.isDirectory) null else
                    LayoutResourcePath.normalizeRelativePath(rawEntryName)
                        ?: throw InvalidInput(R.string.invalid_archive_path, rawEntryName)
                val out = if (segments != null && !isIgnoredArchiveMetadata(segments)) ByteArrayOutputStream() else null
                while (true) {
                    val read = zis.read(buffer)
                    if (read < 0) break
                    totalUncompressed += read
                    if (totalUncompressed > MAX_UNZIPPED_BYTES)
                        throw InvalidInput(R.string.unpacked_size_exceeds_32_mib)
                    out?.write(buffer, 0, read)
                }
                zis.closeEntry()
                if (segments != null && out != null) {
                    if (rawEntries.containsKey(segments))
                        throw InvalidInput(R.string.duplicate_archive_path, rawEntryName)
                    rawEntries[segments] = out.toByteArray()
                }
            }
        }

        if (rawEntries.isEmpty()) throw InvalidInput(R.string.empty_archive)
        val unwrapped = unwrapSingleRootFolder(rawEntries)
        val mainEntry = findRootMainJsonEntry(unwrapped.keys)
            ?: throw InvalidInput(R.string.layout_root_invalid)
        val mainBytes = unwrapped.getValue(mainEntry)
        if (mainBytes.size > MAX_JSON_BYTES)
            throw InvalidInput(R.string.main_layout_json_exceeds_4_mib)
        return readJson(mainBytes) to unwrapped
    }

    private fun importZip(
        rawBytes: ByteArray,
        suggestedName: String?,
        locale: Locale,
    ): StoredControlLayout {
        val (layout, unwrapped) = readZip(rawBytes)
        val folderName = pickUniqueFolderName(layout.info.name.resolve(locale), suggestedName)
        ensureRootDir()
        val stagingDir = File(rootDir, ".staging-${UUID.randomUUID()}")
        try {
            if (!stagingDir.mkdirs())
                throw InvalidState(R.string.cannot_create_temporary_layout_directory)
            for ((segments, content) in unwrapped) {
                var target = stagingDir.toPath()
                for (segment in segments) {
                    target = target.resolve(segment)
                }
                target.parent?.let { Files.createDirectories(it) }
                Files.write(target, content)
            }
            val targetDir = File(rootDir, folderName)
            moveDirectory(stagingDir.toPath(), targetDir.toPath())
            return inspectDirectory(targetDir, locale)
        } catch (error: Throwable) {
            deleteTreeNoFollow(stagingDir.toPath())
            throw error
        }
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
            return inspectDirectory(currentDir, locale)
        }
        val targetDir = File(rootDir, sanitized)
        require(!Files.exists(targetDir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            appString(R.string.layout_already_exists, sanitized)
        }
        moveDirectory(currentDir.toPath(), targetDir.toPath())
        return inspectDirectory(targetDir, locale)
    }

    fun delete(id: String): Boolean {
        if (!isValidImportedId(id)) return false
        val dir = File(rootDir, id)
        val path = dir.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path)) {
            return false
        }
        return deleteTreeNoFollow(path)
    }

    fun inspectExport(id: String, locale: Locale = Locale.getDefault()): ExportSpec {
        if (id == BUILTIN_LAYOUT_ID) {
            val baseName = sanitizeFolderName(buildBuiltInEntry(locale).displayName) ?: "Bedrock_Minimal"
            return ExportSpec(
                format = ExportFormat.ZIP,
                suggestedFileName = "$baseName.zip",
                mimeType = "application/zip",
            )
        }
        val dir = requireImportedDir(id)
        val (mainJson, files) = collectDirectoryFilesNoFollow(dir)
        if (mainJson == null) throw InvalidInput(R.string.no_valid_json_in_layout_directory)
        val isSingleJsonOnly = files.size == 1 && files[0].second.toPath() == mainJson.toPath()
        return if (isSingleJsonOnly) {
            ExportSpec(
                format = ExportFormat.JSON,
                suggestedFileName = "$id.json",
                mimeType = "application/json",
            )
        } else {
            ExportSpec(
                format = ExportFormat.ZIP,
                suggestedFileName = "$id.zip",
                mimeType = "application/zip",
            )
        }
    }

    fun exportTo(id: String, output: OutputStream) {
        if (id == BUILTIN_LAYOUT_ID) {
            exportBuiltInZip(output)
            return
        }
        val dir = requireImportedDir(id)
        val (mainJson, files) = collectDirectoryFilesNoFollow(dir)
        if (mainJson == null) throw InvalidInput(R.string.no_valid_json_in_layout_directory)

        val isSingleJsonOnly = files.size == 1 && files[0].second.toPath() == mainJson.toPath()
        if (isSingleJsonOnly) {
            LayoutResourcePath.openNoFollow(mainJson.toPath()).use { input ->
                input.copyTo(output)
            }
        } else {
            ZipOutputStream(output).use { zos ->
                for ((relativePath, file) in files) {
                    zos.putNextEntry(ZipEntry(relativePath))
                    LayoutResourcePath.openNoFollow(file.toPath()).use { input ->
                        input.copyTo(zos)
                    }
                    zos.closeEntry()
                }
            }
        }
    }

    fun loadResolved(selectedId: String?): ResolvedControlLayout {
        if (selectedId.isNullOrBlank() || selectedId == BUILTIN_LAYOUT_ID || !isValidImportedId(selectedId)) {
            return ResolvedControlLayout(loadBuiltInLayout(), directory = null, builtIn = true)
        }
        val dir = File(rootDir, selectedId)
        val path = dir.toPath()
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path)) {
            return ResolvedControlLayout(loadBuiltInLayout(), directory = null, builtIn = true)
        }
        val mainJson = findRootMainJsonFile(dir) ?: return ResolvedControlLayout(
            loadBuiltInLayout(),
            directory = null,
            builtIn = true,
        )
        return runCatching {
            val raw = LayoutResourcePath.openNoFollow(mainJson.toPath()).use {
                it.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
            }
            ResolvedControlLayout(
                layout = ControlLayoutSerializer.decode(raw),
                directory = dir,
                builtIn = false,
            )
        }.getOrElse {
            ResolvedControlLayout(loadBuiltInLayout(), directory = null, builtIn = true)
        }
    }

    private fun buildBuiltInEntry(locale: Locale): StoredControlLayout {
        val layout = loadBuiltInLayout()
        return toStored(
            id = BUILTIN_LAYOUT_ID,
            displayName = layout.info.name.resolve(locale).ifBlank { appString(R.string.built_in_default_layout) },
            layout = layout,
            resourceFileCount = DefaultOverlayLayout.DEFAULT_SVG_ICONS.size,
            builtIn = true,
            locale = locale,
        )
    }

    private fun loadBuiltInLayout(): ControlLayout {
        val assets = assetManager ?: return DefaultOverlayLayout.create()
        return runCatching {
            assets.open("${DefaultOverlayLayout.DEFAULT_ASSET_DIR}/layout.json").use { input ->
                val raw = input.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
                ControlLayoutSerializer.decode(raw)
            }
        }.getOrElse {
            DefaultOverlayLayout.create()
        }
    }

    private fun exportBuiltInZip(output: OutputStream) {
        ZipOutputStream(output).use { zos ->
            val layoutBytes = readBuiltInAssetOrNull("layout.json")
                ?: ControlLayoutSerializer.encode(DefaultOverlayLayout.create()).toByteArray(Charsets.UTF_8)
            zos.putNextEntry(ZipEntry("layout.json"))
            zos.write(layoutBytes)
            zos.closeEntry()

            for ((relPath, fallbackSvg) in DefaultOverlayLayout.DEFAULT_SVG_ICONS) {
                val iconBytes = readBuiltInAssetOrNull(relPath) ?: fallbackSvg.toByteArray(Charsets.UTF_8)
                zos.putNextEntry(ZipEntry(relPath))
                zos.write(iconBytes)
                zos.closeEntry()
            }
        }
    }

    private fun readBuiltInAssetOrNull(relativePath: String): ByteArray? {
        val assets = assetManager ?: return null
        return runCatching {
            assets.open("${DefaultOverlayLayout.DEFAULT_ASSET_DIR}/$relativePath").use { it.readBytes() }
        }.getOrNull()
    }

    private fun inspectDirectory(dir: File, locale: Locale): StoredControlLayout {
        val id = dir.name
        val (mainJson, allFiles) = collectDirectoryFilesNoFollow(dir)
        if (mainJson == null) {
            return StoredControlLayout(
                id = id,
                displayName = id,
                internalName = "",
                author = "",
                versionName = "",
                description = "",
                layerCount = 0,
                buttonCount = 0,
                textBoxCount = 0,
                joystickCount = 0,
                resourceFileCount = allFiles.size,
                builtIn = false,
                valid = false,
                errorMessage = appString(R.string.no_valid_layout_json_found),
            )
        }
        val extraCount = (allFiles.size - 1).coerceAtLeast(0)
        return runCatching {
            val raw = LayoutResourcePath.openNoFollow(mainJson.toPath()).use {
                it.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
            }
            val layout = ControlLayoutSerializer.decode(raw)
            toStored(
                id = id,
                displayName = id,
                layout = layout,
                resourceFileCount = extraCount,
                builtIn = false,
                locale = locale,
            )
        }.getOrElse { error ->
            StoredControlLayout(
                id = id,
                displayName = id,
                internalName = "",
                author = "",
                versionName = "",
                description = "",
                layerCount = 0,
                buttonCount = 0,
                textBoxCount = 0,
                joystickCount = 0,
                resourceFileCount = extraCount,
                builtIn = false,
                valid = false,
                errorMessage = friendlyParseError(error),
            )
        }
    }

    private fun collectDirectoryFilesNoFollow(dir: File): Pair<File?, List<Pair<String, File>>> {
        val mainJson = findRootMainJsonFile(dir)
        val collected = mutableListOf<Pair<String, File>>()

        fun walk(currentDir: File, prefix: String) {
            val children = currentDir.listFiles()?.sortedBy { it.name } ?: return
            for (child in children) {
                val p = child.toPath()
                if (Files.isSymbolicLink(p)) continue
                val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                    walk(child, rel)
                } else if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
                    collected += rel to child
                }
            }
        }

        walk(dir, "")
        return mainJson to collected
    }

    private fun findRootMainJsonFile(dir: File): File? {
        val jsonFiles = dir.listFiles { child ->
            val p = child.toPath()
            Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS) &&
                !Files.isSymbolicLink(p) &&
                child.extension.equals("json", ignoreCase = true)
        } ?: return null
        jsonFiles.firstOrNull { it.name.equals("layout.json", ignoreCase = true) }?.let { return it }
        return jsonFiles.singleOrNull()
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
        rootJsonKeys.firstOrNull { it[0].equals("layout.json", ignoreCase = true) }?.let { return it }
        return rootJsonKeys.singleOrNull()
    }

    private fun isIgnoredArchiveMetadata(segments: List<String>): Boolean =
        segments.first() == "__MACOSX" || segments.last() == ".DS_Store"

    private fun isZipArchive(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes[0] != 0x50.toByte() || bytes[1] != 0x4B.toByte()) return false
        return (bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) ||
            (bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte())
    }

    private fun decodeLayoutOrThrow(text: String): ControlLayout = try {
        ControlLayoutSerializer.decode(text)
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
            if (!rootDir.mkdirs() && !rootDir.isDirectory)
                throw InvalidState(R.string.cannot_create_control_layout_directory)
        }
    }

    private fun moveDirectory(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target)
        }
    }

    private fun deleteTreeNoFollow(path: Path): Boolean {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return false
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(path)) {
            path.toFile().listFiles()?.forEach { child ->
                deleteTreeNoFollow(child.toPath())
            }
        }
        return Files.deleteIfExists(path)
    }

    private fun toStored(
        id: String,
        displayName: String,
        layout: ControlLayout,
        resourceFileCount: Int,
        builtIn: Boolean,
        locale: Locale,
    ): StoredControlLayout {
        val internal = layout.info.name.resolve(locale).trim().ifEmpty { displayName }
        return StoredControlLayout(
            id = id,
            displayName = displayName,
            internalName = internal,
            author = layout.info.author.resolve(locale).trim(),
            versionName = layout.info.versionName.trim(),
            description = layout.info.description.resolve(locale).trim(),
            layerCount = layout.layers.size,
            buttonCount = layout.layers.sumOf { it.normalButtons.size },
            textBoxCount = layout.layers.sumOf { it.textBoxes.size },
            joystickCount = layout.layers.sumOf { it.joystickButtons.size },
            resourceFileCount = resourceFileCount,
            builtIn = builtIn,
            valid = true,
            errorMessage = null,
        )
    }

    private fun friendlyParseError(error: Throwable): String {
        val msg = error.message.orEmpty()
        return when {
            msg.contains("editorVersion", ignoreCase = true) -> appString(R.string.unsupported_layout_version)
            error is SerializationException -> appString(R.string.invalid_v12_control_layout_json)
            else -> msg.ifBlank { appString(R.string.invalid_v12_control_layout_json) }
        }
    }

    companion object {
        fun forContext(context: Context): ControlLayoutStorage {
            val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
            return ControlLayoutStorage(
                rootDir = File(baseDir, "control-layouts"),
                assetManager = context.assets,
            )
        }
    }
}
