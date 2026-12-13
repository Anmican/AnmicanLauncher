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
import org.anmican.launcher.version.loader.ModLoaders
import org.anmican.launcher.version.loader.VersionJsonMerge
import org.anmican.launcher.version.metadata.SupportedVersions
import org.anmican.launcher.version.metadata.VersionJson

/** Owns instance identity, paths and the loaded metadata; JSON never receives an instance ID. */
class GameInstance internal constructor(
    val root: Path,
    val instanceId: String,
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

        internal fun mergeProfile(vanilla: JsonObject, profile: JsonObject, loader: ModLoader): JsonObject {
            val base = VersionJson.fromJsonObject(vanilla)
            val overlay = VersionJson.fromJsonObject(profile)
            if (base.id == null || overlay.inheritsFrom != base.id)
                throw InvalidInput(R.string.loader_version_mismatch)
            if (!loader.matches(overlay)) throw InvalidInput(R.string.loader_file_name_mismatch)
            val merged = VersionJsonMerge.merge(vanilla, profile)
            val vanillaClient = (vanilla["downloads"] as? JsonObject)?.get("client")
            require((merged["downloads"] as? JsonObject)?.get("client") == vanillaClient) {
                appString(R.string.vanilla_client_override)
            }
            return merged
        }

        internal fun parseMetadata(bytes: ByteArray): JsonObject =
            VersionJson.parseRaw(bytes.decodeToString(throwOnInvalidSequence = true))
    }

    private val vanillaPath = directory.resolve(VANILLA_JSON)
    private val legacyJson = directory.resolve("$instanceId.json")
    private val legacyJar = directory.resolve("$instanceId.jar")
    private val fixedJar = directory.resolve(CLIENT_JAR)

    internal val isSplit: Boolean get() = Files.exists(vanillaPath) &&
        (!hasAmbiguousVanillaName(instanceId) || Files.isRegularFile(fixedJar))

    val jsonPath: Path get() = if (isSplit) vanillaPath else legacyJson
    val clientPath: Path
        get() {
            val jar = if (isSplit || (!Files.exists(legacyJar) && Files.isRegularFile(fixedJar))) {
                fixedJar
            } else legacyJar
            return if (jar.startsWith(root)) root.relativize(jar) else jar
        }

    private data class Metadata(val raw: JsonObject, val version: VersionJson, val loader: ModLoader?)
    private var loaded = runCatching { readMetadata() }
    val rawJson: JsonObject? get() = loaded.getOrNull()?.raw
    val versionJson: VersionJson? get() = loaded.getOrNull()?.version
    val minecraftVersion: String? get() = versionJson?.minecraftVersion
    val modLoader: ModLoader? get() = loaded.getOrNull()?.loader
    val loaderVersion: String? get() = versionJson?.let { modLoader?.version(it) }
    internal val metadataError: Throwable? get() = loaded.exceptionOrNull()

    private fun readMetadata(replacementVanilla: ByteArray? = null): Metadata? {
        val split = isSplit
        val path = if (split) vanillaPath else legacyJson
        if (!Files.exists(path)) return null
        val base = parseMetadata(replacementVanilla ?: Files.readAllBytes(path))
        if (!split) {
            val version = VersionJson.fromJsonObject(base)
            return Metadata(base, version, ModLoaders.detect(version))
        }
        val loaders = ModLoaders.adapters.filter { Files.exists(directory.resolve(it.configFileName)) }
        if (loaders.size > 1) throw InvalidInput(R.string.multiple_loader_configs)
        val loader = loaders.singleOrNull()
        val raw = if (loader == null) base else {
            val profile = parseMetadata(Files.readAllBytes(directory.resolve(loader.configFileName)))
            mergeProfile(base, profile, loader)
        }
        return Metadata(raw, VersionJson.fromJsonObject(raw), loader)
    }

    internal fun readVanilla(): ByteArray? =
        if (isSplit) Files.readAllBytes(vanillaPath) else null

    fun vanillaSha1(): String? = readVanilla()?.let(Sha1::hex)

    internal fun validateVanillaReplacement(bytes: ByteArray) {
        check(isSplit)
        checkNotNull(readMetadata(bytes)).version.validate()
    }

    internal fun reloadMetadata() {
        loaded = runCatching { readMetadata() }
    }

    // Kept for callers creating a single-file instance, such as importers.
    fun save(text: String) {
        if (isSplit) throw InvalidState(R.string.separate_configs_required)
        val raw = VersionJson.parseRaw(text)
        VersionJson.fromJsonObject(raw).validate()
        legacyJson.writeAtomically(text.encodeToByteArray())
        reloadMetadata()
    }

    fun save(json: JsonObject) = save(json.toString())

    fun files(version: VersionJson = requireVersion()) =
        VersionFiles(version, root, clientPath, rawJson ?: JsonObject(emptyMap()))

    fun requireVersion(): VersionJson =
        checkNotNull(loaded.getOrThrow()?.version) { appString(R.string.repair_version_json) }.also {
            it.validate()
            SupportedVersions.unsupportedReason(it)?.let { reason -> error(reason) }
        }

    fun requireRawJson(): JsonObject {
        requireVersion()
        return checkNotNull(rawJson)
    }
}
