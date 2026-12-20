/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.json.JsonObject
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.utils.writeAtomically
import org.anmican.launcher.version.files.VersionFiles
import org.anmican.launcher.version.loader.ModLoader
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.version.loader.ModLoaders
import org.anmican.launcher.version.metadata.SupportedVersions
import org.anmican.launcher.version.metadata.VersionJson

/** Owns instance identity, paths and the loaded metadata; JSON never receives an instance ID. */
class GameInstance internal constructor(
    val root: Path,
    val id: String,
    val directory: Path
) {
    enum class NameIssue { BLANK, OUTER_WHITESPACE, TRAILING_DOT, INVALID_CHARACTER, TOO_LONG }

    class InvalidNameException(val issue: NameIssue) : IllegalArgumentException()

    companion object {
        // The directory name is also used with suffixes such as ".jar.part".
        private const val MAX_NAME_BYTES = 240
        internal const val VANILLA_JSON = "vanilla.json"
        internal const val CLIENT_JAR = "client.jar"

        internal fun hasAmbiguousVanillaName(id: String) = id.equals("vanilla", ignoreCase = true)

        fun validateName(name: String): NameIssue? = when {
            name.isBlank() -> NameIssue.BLANK
            name != name.trim() -> NameIssue.OUTER_WHITESPACE
            name.endsWith('.') -> NameIssue.TRAILING_DOT
            name.any { it.isISOControl() || it in "<>:\"/\\|?*" } -> NameIssue.INVALID_CHARACTER
            name.toByteArray(Charsets.UTF_8).size > MAX_NAME_BYTES -> NameIssue.TOO_LONG
            else -> null
        }

        internal fun parseMetadata(bytes: ByteArray): JsonObject =
            VersionJson.parseRaw(bytes.decodeToString(throwOnInvalidSequence = true))
    }

    private val vanillaPath = directory.resolve(VANILLA_JSON)
    private val legacyJson = directory.resolve("$id.json")
    private val legacyJar = directory.resolve("$id.jar")
    private val fixedJar = directory.resolve(CLIENT_JAR)

    internal val isSplit: Boolean get() = Files.exists(vanillaPath) &&
        (!hasAmbiguousVanillaName(id) || Files.isRegularFile(fixedJar))

    val jsonPath: Path get() = if (isSplit) vanillaPath else legacyJson
    val clientPath: Path
        get() {
            val jar = if (isSplit || (!Files.exists(legacyJar) && Files.isRegularFile(fixedJar))) {
                fixedJar
            } else legacyJar
            return if (jar.startsWith(root)) root.relativize(jar) else jar
        }

    internal val settings = InstanceSettings(directory)
    @Volatile private var closed = false

    internal suspend fun close() {
        closed = true
        settings.close()
    }

    private fun ensureOpen() = check(!closed) { "Instance has been closed" }

    var minecraftVersion: MinecraftVersion? = null
        private set
    var loader: ModLoader? = null
        private set
    val loaderName get() = loader?.displayName
    var configurationError: String? = null
        private set
    var unsupportedReason: String? = null
        private set
    val launchable get() = configurationError == null && minecraftVersion != null && unsupportedReason == null

    internal fun load() {
        ensureOpen()
        minecraftVersion = null
        loader = null
        unsupportedReason = null
        configurationError = validateName(id)?.let { appString(it.messageRes()) } ?: try {
            val version = VersionJson.fromJsonObject(readVersionJson())
            version.validate()
            minecraftVersion = MinecraftVersion.parse(version.minecraftVersion)
            loader = ModLoaders.detect(version)?.let { ModLoader(it, it.version(version)) }
            unsupportedReason = SupportedVersions.unsupportedReason(version)
            null
        } catch (error: Exception) {
            error.message ?: appString(R.string.cannot_read_version_json)
        }
    }

    fun readVersionJson(): JsonObject = readVersionJson(null)

    private fun readVersionJson(replacementVanilla: ByteArray?): JsonObject {
        ensureOpen()
        val split = isSplit
        val path = if (split) vanillaPath else legacyJson
        if (!Files.exists(path)) throw InvalidState(R.string.missing_version_json)
        val base = parseMetadata(replacementVanilla ?: Files.readAllBytes(path))
        if (!split) return base
        VersionJson.fromJsonObject(base).validate()
        val loaders = ModLoaders.adapters.filter { Files.exists(directory.resolve(it.configFileName)) }
        if (loaders.size > 1) throw InvalidInput(R.string.multiple_loader_configs)
        val adapter = loaders.singleOrNull() ?: return base
        return adapter.parseProfile(base, Files.readAllBytes(directory.resolve(adapter.configFileName)))
    }

    internal fun readVanilla(): ByteArray? {
        ensureOpen()
        return if (isSplit) Files.readAllBytes(vanillaPath) else null
    }

    fun vanillaSha1(): String? = readVanilla()?.let(Sha1::hex)

    internal fun validateVanillaReplacement(bytes: ByteArray) {
        check(isSplit)
        VersionJson.fromJsonObject(readVersionJson(bytes)).validate()
    }

    // Kept for callers creating a single-file instance, such as importers.
    fun save(text: String) {
        ensureOpen()
        if (isSplit) throw InvalidState(R.string.separate_configs_required)
        val raw = VersionJson.parseRaw(text)
        VersionJson.fromJsonObject(raw).validate()
        legacyJson.writeAtomically(text.encodeToByteArray())
        load()
    }

    fun save(json: JsonObject) = save(json.toString())

    fun files(): VersionFiles {
        val raw = readVersionJson()
        return VersionFiles(checkedVersion(raw), root, clientPath, raw)
    }

    fun requireVersion(): VersionJson = checkedVersion(readVersionJson())

    private fun checkedVersion(raw: JsonObject): VersionJson =
        VersionJson.fromJsonObject(raw).also {
            it.validate()
            SupportedVersions.unsupportedReason(it)?.let { reason -> error(reason) }
        }
}
