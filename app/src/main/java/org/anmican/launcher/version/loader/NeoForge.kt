/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.loader

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadItem
import org.anmican.launcher.download.DownloadTask
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.InstallPhase
import org.anmican.launcher.version.files.ResourceCategory
import org.anmican.launcher.version.files.ResourceProblemKind
import org.anmican.launcher.version.files.ResourceVerificationException
import org.anmican.launcher.version.files.ResourceVerificationIssue
import org.anmican.launcher.version.files.VersionFileResolver
import org.anmican.launcher.version.files.VersionFiles
import org.anmican.launcher.version.files.VersionResources
import org.anmican.launcher.version.metadata.MinecraftJson
import org.anmican.launcher.version.metadata.VersionJson

/** Modern NeoForge client profile. Never execute downloaded installer processors. */
object NeoForge : ModLoaderProvider {
    override val id = "neoforge"
    override val displayName = "NeoForge"
    private const val MAVEN = "https://maven.neoforged.net/releases/net/neoforged/neoforge"
    private const val MAIN = "net.neoforged.fml.startup.Client"
    private val release = Regex("""([0-9]+[.][0-9]+[.][0-9]+)[.]([0-9]+)(-beta|-alpha)?""")

    override fun matches(version: VersionJson) = version.mainClass == MAIN
    override fun version(version: VersionJson): String? =
        version.id?.removePrefix("neoforge-")?.takeIf { matches(version) && release.matches(it) }

    private fun prefix(game: String) = if (game.count { it == '.' } == 1) "$game.0" else game

    internal fun catalogue(game: String, xml: String): List<LoaderBuild> {
        if ("<versions>" !in xml || "</versions>" !in xml)
            throw InvalidInput(R.string.invalid_neoforge_manifest)
        return Regex("<version>([^<]+)</version>").findAll(xml)
            .mapNotNull { release.matchEntire(it.groupValues[1]) }
            .filter { it.groupValues[1] == prefix(game) }
            .sortedByDescending { it.groupValues[2].toInt() }
            .map { LoaderBuild(it.value, it.groupValues[3].isEmpty()) }.distinct().toList()
    }

    override suspend fun builds(
        gameVersion: String,
        operation: DownloadSession,
        refresh: Boolean,
        onUpdate: (suspend (List<LoaderBuild>) -> Unit)?,
    ) = catalogue(
        gameVersion,
        operation.metadata(
            url = "$MAVEN/maven-metadata.xml",
            refresh = refresh,
            validate = { bytes ->
                runCatching {
                    catalogue(gameVersion, bytes.decodeToString(throwOnInvalidSequence = true))
                    true
                }.getOrDefault(false)
            },
            onUpdate = onUpdate?.let { callback ->
                { updatedText -> callback(catalogue(gameVersion, updatedText)) }
            },
        ),
    )

    // BMCLAPI mirrors Gradle module metadata but may omit the standalone .jar.sha1.
    internal fun installerMetadata(build: String, text: String): Pair<ExpectedHash, Long> {
        val module = MinecraftJson.parseToJsonElement(text).jsonObject
        val component = module.getValue("component").jsonObject
        require(
            component.string("group") == "net.neoforged" && component.string("module") == "neoforge" &&
                    component.string("version") == build
        ) { appString(R.string.neoforge_release_does_not_match_selection) }
        val name = "neoforge-$build-installer.jar"
        val file = module.getValue("variants").jsonArray
            .flatMap { it.jsonObject["files"]?.jsonArray.orEmpty() }
            .map { it.jsonObject }
            .filter { it.string("name") == name && it.string("url") == name }
            .distinct().singleOrNull() ?: throw InvalidState(R.string.invalid_installer_checksum)
        val size = file.getValue("size").jsonPrimitive.long
        if (size <= 0) throw InvalidInput(R.string.invalid_neoforge_installer_size)
        return ExpectedHash.sha256(file.string("sha256")) to size
    }

    private suspend fun installer(build: String, operation: DownloadSession): Path {
        require(release.matches(build))
        val url = "$MAVEN/$build/neoforge-$build-installer.jar"
        val path = operation.cacheDir.resolve("neoforge/$build.jar")
        val module = "$MAVEN/$build/neoforge-$build.module"
        // Existing installations may have only the original checksum cached for offline repair.
        val legacy = operation.metadataPath("$url.sha1")
        val item =
            if (!Files.isRegularFile(operation.metadataPath(module)) && Files.isRegularFile(legacy)) {
                DownloadItem(url, path, ExpectedHash.sha1(legacy.toFile().readText().trim()))
            } else {
                val (hash, size) = installerMetadata(
                    build,
                    operation.metadata(module, refresh = false)
                )
                DownloadItem(url, path, hash, expectedSize = size)
            }
        val result = operation.download(DownloadTask(listOf(item)))
        operation.checkActive()
        check(result.ok) {
            result.items.firstNotNullOfOrNull { it.error } ?: appString(R.string.neoforge_installer_download_failed)
        }
        return path
    }

    override suspend fun resolveProfile(
        gameVersion: String,
        loaderVersion: String,
        operation: DownloadSession
    ): ByteArray {
        operation.onPhase(InstallPhase.LOADER_METADATA)
        return withContext(Dispatchers.IO) {
            ZipFile(installer(loaderVersion, operation).toFile()).use { zip ->
                profile(zip, gameVersion, loaderVersion).toString().encodeToByteArray()
            }
        }
    }

    internal fun additionalLibraries(raw: JsonObject): List<VersionJson.Library> =
        raw["additionalLibraries"]?.let {
            MinecraftJson.decodeFromJsonElement(
                ListSerializer(VersionJson.Library.serializer()),
                it
            )
        }.orEmpty()

    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content
    private fun ZipFile.json(name: String): JsonObject {
        val entry = requireNotNull(getEntry(name))
        require(entry.size in 1..4_194_304L)
        return getInputStream(entry).bufferedReader()
            .use { MinecraftJson.parseToJsonElement(it.readText()).jsonObject }
    }

    internal fun profile(zip: ZipFile, game: String, build: String): JsonObject {
        val profile = zip.json("install_profile.json")
        val version = zip.json("version.json")
        require(
            release.matchEntire(build)?.groupValues?.get(1) == prefix(game) &&
                    profile.string("minecraft") == game && version.string("inheritsFrom") == game &&
                    version.string("id") == "neoforge-$build" && profile.string("version") == version.string(
                "id"
            ) &&
                    version.string("mainClass") == MAIN
        ) { appString(R.string.neoforge_installer_version_mismatch) }
        val processors = profile.getValue("processors").jsonArray.map { it.jsonObject }.filter {
            it["sides"]?.jsonArray?.contains(JsonPrimitive("client")) != false
        }
        val args =
            processors.singleOrNull()?.get("args")?.jsonArray?.map { it.jsonPrimitive.content }
        val data = profile.getValue("data").jsonObject
        require(
            args == listOf(
                "--task",
                "PROCESS_MINECRAFT_JAR",
                "--no-mod-manifest",
                "--input",
                "{MINECRAFT_JAR}",
                "--output",
                "{PATCHED}",
                "--extract-libraries-to",
                "{ROOT}/libraries/",
                "--apply-patches",
                "{BINPATCH}"
            ) &&
                    data.getValue("PATCHED").jsonObject.string("client") == "[net.neoforged:minecraft-client-patched:$build]" &&
                    data.getValue("BINPATCH").jsonObject.string("client") == "/data/client.lzma" &&
                    zip.getEntry("data/client.lzma") != null
        ) { appString(R.string.unsupported_neoforge_client_installation_format) }
        val universal = profile.getValue("libraries").jsonArray.single {
            it.jsonObject.string("name") == "net.neoforged:neoforge:$build:universal"
        }
        // FML locates the universal jar in libraryDirectory, outside the JVM classpath.
        return JsonObject(version + ("additionalLibraries" to JsonArray(listOf(universal))))
    }

    private fun patched(files: VersionFiles): Path {
        val build = version(files.version) ?: throw InvalidInput(R.string.invalid_neoforge_instance_version)
        return files.root.resolve("libraries/net/neoforged/minecraft-client-patched/$build/minecraft-client-patched-$build.jar")
    }

    // The Android activity already owns the SDL surface. Avoid FML's early OpenGL window.
    private fun configureWindow(files: VersionFiles) {
        val config = files.root.resolve(files.clientPath).parent.resolve("config/fml.toml")
        Files.createDirectories(config.parent)
        try {
            Files.write(
                config,
                "earlyWindowControl = false\n".toByteArray(),
                java.nio.file.StandardOpenOption.CREATE_NEW
            )
        } catch (_: java.nio.file.FileAlreadyExistsException) {
            // Preserve the player's choice on repair.
        }
    }

    private fun stamp(path: Path) = path.resolveSibling("${path.fileName}.stamp")
    private fun fingerprint(files: VersionFiles, path: Path, checkActive: () -> Unit): String =
        "${files.version.downloads!!.client!!.sha1}:${
            HashAlgorithm.SHA1.ofFile(
                path.toFile(),
                checkActive
            )
        }"

    private fun valid(files: VersionFiles, path: Path, checkActive: () -> Unit): Boolean = try {
        Files.isRegularFile(path) && Files.isRegularFile(stamp(path)) && Files.size(stamp(path)) == 81L &&
                stamp(path).toFile().readText() == fingerprint(files, path, checkActive)
    } catch (_: IOException) {
        false
    }

    override suspend fun verifyFiles(files: VersionFiles) {
        val context = currentCoroutineContext()
        val issues = mutableListOf<ResourceVerificationIssue>()
        for (library in additionalLibraries(files.raw)) {
            val file = VersionFileResolver.libraryFile(library)
            val displayName = file.destination.fileName?.toString() ?: file.destination.toString()
            VersionResources.verifyFile(
                files.root,
                file,
                ResourceCategory.MOD_LOADER,
                displayName,
            ) { context.ensureActive() }?.let { issues += it }
        }
        val path = patched(files)
        if (!valid(files, path) { context.ensureActive() }) {
            val relativePath =
                if (path.startsWith(files.root)) files.root.relativize(path) else path
            val missing = !Files.isRegularFile(path)
            issues += ResourceVerificationIssue(
                category = ResourceCategory.MOD_LOADER,
                kind = if (missing) ResourceProblemKind.MISSING else ResourceProblemKind.CORRUPTED,
                path = relativePath,
                displayName = appString(R.string.neoforge_client_patch),
                reason = if (missing) appString(R.string.missing_neoforge_client_patch) else appString(R.string.neoforge_patch_verification_failed),
            )
        }
        if (issues.isNotEmpty()) throw ResourceVerificationException(issues)
    }

    override suspend fun prepareFiles(files: VersionFiles, operation: DownloadSession) {
        operation.onPhase(InstallPhase.LOADER_FILES)
        val extraFiles = additionalLibraries(files.raw).map(VersionFileResolver::libraryFile)
        if (extraFiles.isNotEmpty()) {
            val download = VersionResources.prepareFiles(
                files.root,
                extraFiles,
                InstallPhase.LOADER_FILES,
                operation,
            )
            operation.checkActive()
            check(download.ok) {
                download.items.firstNotNullOfOrNull { it.error } ?: appString(R.string.neoforge_dependency_download_failed)
            }
        }
        val context = currentCoroutineContext()
        val active = { context.ensureActive(); operation.checkActive() }
        val path = patched(files)
        if (valid(files, path, active)) {
            configureWindow(files)
            return
        }
        val build = checkNotNull(version(files.version))
        withContext(Dispatchers.IO) {
            ZipFile(installer(build, operation).toFile()).use { zip ->
                profile(zip, checkNotNull(files.version.minecraftVersion), build)
                Files.createDirectories(path.parent)
                val temp = Files.createTempFile(path.parent, "patch-", ".tmp")
                try {
                    zip.getInputStream(zip.getEntry("data/client.lzma")).use {
                        NeoForgePatches.apply(
                            files.root.resolve(files.clientPath),
                            it,
                            temp,
                            active
                        )
                    }
                    stamp(temp).toFile().writeText(fingerprint(files, temp, active))
                    active()
                    Files.move(temp, path, ATOMIC_MOVE, REPLACE_EXISTING)
                    Files.move(stamp(temp), stamp(path), ATOMIC_MOVE, REPLACE_EXISTING)
                    configureWindow(files)
                } finally {
                    Files.deleteIfExists(temp)
                    Files.deleteIfExists(stamp(temp))
                }
            }
        }
    }
}
