/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.io.DataInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import java.util.jar.Manifest
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.anmican.launcher.download.HashAlgorithm

internal data class LocalModMetadata(
    val modId: String? = null,
    val name: String? = null,
    val version: String? = null,
    val description: String? = null,
    val iconPath: String? = null,
)

internal data class InstalledMod(
    val file: LocalMod,
    val metadata: LocalModMetadata,
) {
    val filename: String get() = file.filename
    val jarName: String get() = file.jarName
    val enabled: Boolean get() = file.enabled
    val displayName: String get() = metadata.name?.takeIf { it.isNotBlank() } ?: jarName
    val groupKey: String
        get() = metadata.modId?.takeIf { it.isNotBlank() }?.lowercase()
            ?: "file:${jarName.lowercase()}"
}

internal data class ModGroup(
    val key: String,
    val modId: String?,
    val displayName: String,
    val mods: List<InstalledMod>,
) {
    val enabledMods: List<InstalledMod> get() = mods.filter { it.enabled }
    val primary: InstalledMod get() = enabledMods.firstOrNull() ?: mods.first()
    val hasConflict: Boolean get() = enabledMods.size > 1
}

internal fun groupInstalledMods(mods: List<InstalledMod>): List<ModGroup> =
    mods.groupBy { it.groupKey }
        .map { (key, entries) ->
            val sorted = entries.sortedWith(
                compareByDescending<InstalledMod> { it.metadata.version.orEmpty() }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.jarName }
            )
            val representative = sorted.firstOrNull { it.enabled } ?: sorted.first()
            val modId = sorted.firstNotNullOfOrNull { it.metadata.modId?.takeIf(String::isNotBlank) }
            ModGroup(
                key = key,
                modId = modId,
                displayName = representative.displayName,
                mods = sorted,
            )
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName })

internal fun readLocalModMetadata(file: File): LocalModMetadata = runCatching {
    ZipFile(file).use { jar ->
        fun readEntry(name: String, limit: Int = 128 * 1024): ByteArray? {
            val entry = jar.getEntry(name) ?: return null
            if (entry.size !in 1L..limit.toLong()) return null
            return jar.getInputStream(entry).use { stream ->
                ByteArray(entry.size.toInt()).also { DataInputStream(stream).readFully(it) }
            }
        }

        readEntry("fabric.mod.json")?.let { bytes ->
            parseFabricMetadata(bytes.decodeToString())
        }?.let { return@use it }

        val tomlBytes = readEntry("META-INF/neoforge.mods.toml")
            ?: readEntry("META-INF/mods.toml")
        if (tomlBytes != null) {
            val manifestVersion = readEntry("META-INF/MANIFEST.MF", 64 * 1024)?.let { bytes ->
                runCatching {
                    Manifest(bytes.inputStream()).mainAttributes.getValue("Implementation-Version")
                }.getOrNull()?.takeIf { it.isNotBlank() }
            }
            return@use parseModsTomlMetadata(tomlBytes.decodeToString(), manifestVersion)
        }

        LocalModMetadata()
    }
}.getOrElse { LocalModMetadata() }

internal fun parseFabricMetadata(text: String): LocalModMetadata = runCatching {
    val obj = Json.parseToJsonElement(text).jsonObject
    fun str(key: String): String? =
        (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

    val icon = when (val iconElement = obj["icon"]) {
        is JsonPrimitive -> iconElement.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
        is JsonObject -> iconElement.entries.minByOrNull {
            abs((it.key.toIntOrNull() ?: 4096) - 128)
        }?.value?.let { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
        else -> null
    }
    LocalModMetadata(
        modId = str("id"),
        name = str("name"),
        version = str("version"),
        description = str("description"),
        iconPath = icon,
    )
}.getOrElse { LocalModMetadata() }

private val tomlSectionHeader = Regex("""(?m)^\s*\[\[?([^\]]+)\]?\]\s*$""")

internal fun parseModsTomlMetadata(
    text: String,
    manifestVersion: String? = null,
): LocalModMetadata {
    val firstModSection = extractFirstModsSection(text)
    fun singleLine(source: String, key: String): String? {
        val pattern = Regex("""(?m)^\s*$key\s*=\s*(?:"([^"\\]*(?:\\.[^"\\]*)*)"|'([^']*)')""")
        val match = pattern.find(source) ?: return null
        val value = if (match.groups[1] != null) match.groupValues[1] else match.groupValues[2]
        return value.trim().takeIf { it.isNotEmpty() }
    }

    fun multilineOrSingle(source: String, key: String): String? {
        val multiTripleDouble = Regex("""(?ms)^\s*$key\s*=\s*\"\"\"(.*?)\"\"\"""").find(source)
        if (multiTripleDouble != null) {
            return multiTripleDouble.groupValues[1].trim().takeIf { it.isNotEmpty() }
        }
        val multiTripleSingle = Regex("""(?ms)^\s*$key\s*=\s*'''(.*?)'''""").find(source)
        if (multiTripleSingle != null) {
            return multiTripleSingle.groupValues[1].trim().takeIf { it.isNotEmpty() }
        }
        return singleLine(source, key)
    }

    val rawVersion = singleLine(firstModSection, "version")
    val resolvedVersion = if (rawVersion == "\${file.jarVersion}") manifestVersion else rawVersion
    return LocalModMetadata(
        modId = singleLine(firstModSection, "modId"),
        name = singleLine(firstModSection, "displayName"),
        version = resolvedVersion,
        description = multilineOrSingle(firstModSection, "description"),
        iconPath = singleLine(firstModSection, "logoFile") ?: singleLine(text, "logoFile"),
    )
}

private fun extractFirstModsSection(text: String): String {
    val headers = tomlSectionHeader.findAll(text).toList()
    val modsIndex = headers.indexOfFirst { it.groupValues[1].trim() == "mods" }
    if (modsIndex < 0) return text
    val start = headers[modsIndex].range.last + 1
    val end = headers.getOrNull(modsIndex + 1)?.range?.first ?: text.length
    return if (start < end) text.substring(start, end) else ""
}

internal object ModFileCache {
    private const val MAX_ENTRIES = 2048

    private data class FileKey(val path: String, val size: Long, val mtimeMs: Long)

    private val metadataCache = ConcurrentHashMap<FileKey, LocalModMetadata>()
    private val sha1Cache = ConcurrentHashMap<FileKey, String>()

    fun metadata(path: Path): LocalModMetadata {
        val key = fileKey(path) ?: return LocalModMetadata()
        metadataCache[key]?.let { return it }
        val loaded = readLocalModMetadata(path.toFile())
        if (metadataCache.size >= MAX_ENTRIES) metadataCache.clear()
        metadataCache[key] = loaded
        return loaded
    }

    fun sha1(path: Path, checkActive: () -> Unit = {}): String {
        val key = fileKey(path)
        if (key != null) {
            sha1Cache[key]?.let { return it }
        }
        val computed = HashAlgorithm.SHA1.ofFile(path.toFile(), checkActive = checkActive)
        if (key != null) {
            if (sha1Cache.size >= MAX_ENTRIES) sha1Cache.clear()
            sha1Cache[key] = computed
        }
        return computed
    }

    private fun fileKey(path: Path): FileKey? = runCatching {
        val attrs = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        if (!attrs.isRegularFile) return@runCatching null
        FileKey(
            path = path.toAbsolutePath().normalize().toString(),
            size = attrs.size(),
            mtimeMs = attrs.lastModifiedTime().toMillis(),
        )
    }.getOrNull()
}
