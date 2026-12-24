/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadItem
import org.anmican.launcher.download.DownloadItemStatus
import org.anmican.launcher.download.DownloadTask
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.InstallPhase
import org.anmican.launcher.version.files.InstallSummary
import org.anmican.launcher.version.loader.ModLoaders
import org.anmican.launcher.version.mods.ModDownload
import org.anmican.launcher.version.mods.ModFileCache
import org.anmican.launcher.version.mods.Modrinth
import org.anmican.launcher.version.mods.ModrinthFileMatch

internal sealed interface PackSource {
    data class Local(val uri: Uri) : PackSource
    data class Online(val file: ModDownload) : PackSource
}

internal data class MrpackFile(
    val path: String,
    val downloads: List<String>,
    val fileSize: Long,
    val sha1: String?,
    val sha512: String?,
    val clientEnv: String,
) {
    val preferredHash: ExpectedHash
        get() = sha512?.let { ExpectedHash(HashAlgorithm.SHA512, it) }
            ?: ExpectedHash.sha1(checkNotNull(sha1))

    fun shouldInclude(includeOptional: Boolean): Boolean = when (clientEnv) {
        "unsupported" -> false
        "optional" -> includeOptional
        else -> true
    }
}

internal data class MrpackIndex(
    val name: String,
    val versionId: String?,
    val minecraftVersion: String,
    val loaderId: String?,
    val loaderVersion: String?,
    val files: List<MrpackFile>,
)

private val packContentFolders = setOf(
    "mods",
    "resourcepacks",
    "config",
    "defaultconfigs",
    "shaderpacks",
    "kubejs",
    "scripts",
    "datapacks",
    "patchouli_books",
    "global_packs",
    "fancymenu",
)
private val packRootFiles = setOf("options.txt", "servers.dat")
private val allowedPackHosts = setOf(
    "cdn.modrinth.com",
    "github.com",
    "raw.githubusercontent.com",
    "gitlab.com",
    "mediafilez.forgecdn.net",
    "edge.forgecdn.net",
)
private val packJson = Json { ignoreUnknownKeys = true }

private const val MAX_PACK = 4L * 1024 * 1024 * 1024
private const val MAX_JSON = 8L * 1024 * 1024
private const val MAX_ENTRIES = 50_000
private const val IDENTIFY_TIMEOUT_MS = 20_000L

internal fun packPath(root: Path, path: String): Path {
    require(path.isNotBlank() && path.length <= 1024 && '\\' !in path && ':' !in path)
    require(path.split('/').none { it.isEmpty() || it == "." || it == ".." })
    return root.resolve(path).normalize().also { require(it.startsWith(root)) }
}

internal fun isAllowedPackUrl(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    return parsed.isHttps && parsed.port == 443 && parsed.host in allowedPackHosts
}

private fun isAllowedPackEntry(relative: String): Boolean =
    relative.substringBefore('/') in packContentFolders || relative in packRootFiles

private fun InputStream.copyLimited(out: OutputStream, limit: Long, check: () -> Unit): Long {
    var total = 0L
    val buffer = ByteArray(65536)
    while (true) {
        check()
        val n = read(buffer)
        if (n < 0) return total
        total += n
        require(total <= limit) { appString(R.string.pack_invalid) }
        out.write(buffer, 0, n)
    }
}

internal fun parseMrpackIndex(text: String): MrpackIndex {
    val root = try {
        packJson.parseToJsonElement(text).jsonObject
    } catch (_: Exception) {
        throw InvalidState(R.string.pack_invalid)
    }
    val formatVersion = root["formatVersion"]?.jsonPrimitive?.intOrNull
    val game = root["game"]?.jsonPrimitive?.contentOrNull
    if (formatVersion != 1 || game != "minecraft") {
        throw InvalidState(R.string.pack_invalid)
    }
    val deps = root["dependencies"]?.jsonObject ?: throw InvalidState(R.string.pack_invalid)
    val minecraftVersion = deps["minecraft"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: throw InvalidState(R.string.pack_invalid)
    val otherKeys = deps.keys - "minecraft"
    if (otherKeys.size > 1) throw InvalidState(R.string.pack_invalid)
    val loaderKey = otherKeys.singleOrNull()
    val loaderId = when (loaderKey) {
        null -> null
        "fabric-loader" -> "fabric"
        "neoforge" -> "neoforge"
        else -> throw InvalidState(R.string.pack_unsupported_loader, loaderKey)
    }
    val loaderVersion = loaderKey?.let { key ->
        deps[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw InvalidState(R.string.pack_invalid)
    }

    val rawFiles = root["files"]?.jsonArray ?: throw InvalidState(R.string.pack_invalid)
    if (rawFiles.size > MAX_ENTRIES) throw InvalidState(R.string.pack_invalid)
    val files = rawFiles.map { element ->
        val obj = element.jsonObject
        val path = obj["path"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw InvalidState(R.string.pack_invalid)
        val size = obj["fileSize"]?.jsonPrimitive?.longOrNull
            ?: throw InvalidState(R.string.pack_invalid)
        if (size !in 0..MAX_PACK) throw InvalidState(R.string.pack_invalid)
        val hashes = obj["hashes"]?.jsonObject ?: throw InvalidState(R.string.pack_invalid)
        val sha1 = hashes["sha1"]?.jsonPrimitive?.contentOrNull?.lowercase()?.takeIf { it.isValidHex(40) }
        val sha512 = hashes["sha512"]?.jsonPrimitive?.contentOrNull?.lowercase()?.takeIf { it.isValidHex(128) }
        if (sha1 == null && sha512 == null) throw InvalidState(R.string.pack_invalid)
        val downloads = obj["downloads"]?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank) }
            .orEmpty()
        if (downloads.isEmpty()) throw InvalidState(R.string.pack_invalid)
        val clientEnv = obj["env"]?.jsonObject?.get("client")?.jsonPrimitive?.contentOrNull ?: "required"
        MrpackFile(
            path = path,
            downloads = downloads,
            fileSize = size,
            sha1 = sha1,
            sha512 = sha512,
            clientEnv = clientEnv,
        )
    }

    val name = root["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    val versionId = root["versionId"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    return MrpackIndex(
        name = name,
        versionId = versionId,
        minecraftVersion = minecraftVersion,
        loaderId = loaderId,
        loaderVersion = loaderVersion,
        files = files,
    )
}

internal fun buildMrpackIndexJson(
    name: String,
    versionId: String,
    dependencies: Map<String, String>,
    files: List<MrpackFile>,
): String = buildJsonObject {
    put("formatVersion", 1)
    put("game", "minecraft")
    put("versionId", versionId)
    put("name", name)
    put("files", buildJsonArray {
        for (file in files) {
            add(buildJsonObject {
                put("path", file.path)
                put("hashes", buildJsonObject {
                    file.sha1?.let { put("sha1", it) }
                    file.sha512?.let { put("sha512", it) }
                })
                put("env", buildJsonObject {
                    put("client", file.clientEnv)
                    put("server", "unsupported")
                })
                put("downloads", buildJsonArray {
                    for (url in file.downloads) add(kotlinx.serialization.json.JsonPrimitive(url))
                })
                put("fileSize", file.fileSize)
            })
        }
    })
    put("dependencies", buildJsonObject {
        for ((key, value) in dependencies) put(key, value)
    })
}.toString()

internal suspend fun installMrpack(
    app: AnmicanApplication,
    installer: InstanceInstaller,
    name: String,
    source: PackSource,
    includeOptional: Boolean,
    op: DownloadSession,
): InstallSummary {
    val temp = Files.createTempFile(app.cacheDir.toPath(), "modpack-", ".mrpack")
    try {
        op.onPhase(InstallPhase.PACK_ARCHIVE)
        when (source) {
            is PackSource.Local -> {
                require(source.uri.scheme == "content") { appString(R.string.pack_invalid) }
                val stream = requireNotNull(app.contentResolver.openInputStream(source.uri)) {
                    appString(R.string.pack_invalid)
                }
                stream.use { input ->
                    Files.newOutputStream(temp).use { input.copyLimited(it, MAX_PACK, op::checkActive) }
                }
            }
            is PackSource.Online -> {
                val file = source.file
                val allowed = isAllowedPackUrl(file.url)
                require(allowed && file.size in 0..MAX_PACK) { appString(R.string.pack_invalid) }
                val hash = file.hashes["sha512"]?.takeIf { it.isValidHex(128) }
                    ?.let { ExpectedHash(HashAlgorithm.SHA512, it) }
                    ?: file.hashes["sha1"]?.takeIf { it.isValidHex(40) }
                        ?.let(ExpectedHash::sha1)
                    ?: throw InvalidState(R.string.pack_invalid)
                val result = op.download(DownloadTask(listOf(DownloadItem(file.url, temp, hash, file.size)), op.concurrency))
                op.checkActive()
                check(result.ok) { result.items.firstNotNullOfOrNull { it.error } ?: appString(R.string.pack_invalid) }
            }
        }
        ZipFile(temp.toFile()).use { zip ->
            if (zip.size() !in 1..MAX_ENTRIES) throw InvalidState(R.string.pack_invalid)
            val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
            if (entries.distinctBy { it.name }.size != entries.size) throw InvalidState(R.string.pack_invalid)
            val indexEntry = zip.getEntry("modrinth.index.json") ?: throw InvalidState(R.string.pack_invalid)
            val indexBytes = ByteArrayOutputStream()
            zip.getInputStream(indexEntry).use { it.copyLimited(indexBytes, MAX_JSON, op::checkActive) }
            val index = parseMrpackIndex(indexBytes.toString("UTF-8"))
            val loader = index.loaderId?.let { id ->
                ModLoaders.adapters.firstOrNull { it.id == id }
                    ?: throw InvalidState(R.string.pack_unsupported_loader, id)
            }
            app.manifestStore.loadCache()
            val cachedTarget = app.manifestStore.manifest.firstOrNull()
                ?.versions?.firstOrNull { it.id == index.minecraftVersion }
            val target = cachedTarget ?: run {
                app.manifestStore.refresh()
                app.manifestStore.manifest.first().findVersion(index.minecraftVersion)
            }

            return installer.install(target, name, loader, index.loaderVersion, op) { instance ->
                var remaining = MAX_PACK
                val selected = index.files.filter { it.shouldInclude(includeOptional) }
                val destinations = mutableListOf<Pair<MrpackFile, Path>>()
                val seenPaths = mutableSetOf<Path>()
                for (file in selected) {
                    require(file.path.substringBefore('/') in packContentFolders) { appString(R.string.pack_invalid) }
                    require(file.fileSize in 0..remaining) { appString(R.string.pack_invalid) }
                    remaining -= file.fileSize
                    val dest = packPath(instance.directory, file.path)
                    if (!seenPaths.add(dest)) throw InvalidState(R.string.pack_invalid)
                    destinations += file to dest
                }

                if (destinations.isNotEmpty()) {
                    op.onPhase(InstallPhase.PACK_FILES)
                    downloadWithFallbacks(op, destinations)
                }

                val overrideEntries = entries.filter { entry ->
                    entry.name.startsWith("overrides/") || entry.name.startsWith("client-overrides/")
                }
                if (overrideEntries.isNotEmpty()) {
                    op.onPhase(InstallPhase.PACK_OVERRIDES)
                    for (prefix in listOf("overrides/", "client-overrides/")) {
                        for (entry in overrideEntries) {
                            if (!entry.name.startsWith(prefix)) continue
                            val relative = entry.name.removePrefix(prefix)
                            if (!isAllowedPackEntry(relative)) continue
                            val dest = packPath(instance.directory, relative)
                            dest.parent?.let(Files::createDirectories)
                            Files.deleteIfExists(dest)
                            zip.getInputStream(entry).use { input ->
                                Files.newOutputStream(dest, StandardOpenOption.CREATE_NEW).use { out ->
                                    remaining -= input.copyLimited(out, remaining, op::checkActive)
                                }
                            }
                        }
                    }
                }
            }
        }
    } finally {
        Files.deleteIfExists(temp)
    }
}

private suspend fun downloadWithFallbacks(
    op: DownloadSession,
    entries: List<Pair<MrpackFile, Path>>,
) {
    data class Pending(val file: MrpackFile, val destination: Path, val urls: List<String>, val index: Int = 0)

    var pending = entries.map { (file, dest) ->
        val urls = file.downloads.filter(::isAllowedPackUrl).distinct()
        if (urls.isEmpty()) throw InvalidState(R.string.pack_invalid)
        Pending(file, dest, urls)
    }
    var lastError: String? = null
    while (pending.isNotEmpty()) {
        op.checkActive()
        val items = pending.map { entry ->
            DownloadItem(
                url = entry.urls[entry.index],
                destination = entry.destination,
                expectedHash = entry.file.preferredHash,
                expectedSize = entry.file.fileSize,
            )
        }
        val byDest = pending.associateBy { it.destination }
        val result = op.download(DownloadTask(items, op.concurrency))
        op.checkActive()
        if (result.ok) return
        val next = mutableListOf<Pending>()
        for (itemResult in result.items) {
            val ok = when (itemResult.status) {
                DownloadItemStatus.Verified, DownloadItemStatus.Reused, DownloadItemStatus.Downloaded -> true
                else -> false
            }
            if (ok) continue
            val current = byDest[itemResult.item.destination] ?: continue
            val error = itemResult.error ?: result.error
            if (error != null) lastError = error
            if (current.index + 1 < current.urls.size) {
                next += current.copy(index = current.index + 1)
            } else {
                throw InvalidState(R.string.pack_download_failed, lastError ?: appString(R.string.pack_invalid))
            }
        }
        if (next.isEmpty() && !result.ok) {
            throw InvalidState(R.string.pack_download_failed, result.error ?: lastError ?: appString(R.string.pack_invalid))
        }
        pending = next
    }
}

internal suspend fun exportMrpack(
    instance: GameInstance,
    out: OutputStream,
    identify: suspend (Set<String>) -> Map<String, ModrinthFileMatch> = Modrinth::identify,
    checkActive: () -> Unit = {},
) {
    val mcVersion = instance.minecraftVersion?.id
        ?: instance.requireVersion().minecraftVersion
        ?: throw InvalidState(R.string.vanilla_configuration_missing)
    val dependencies = linkedMapOf("minecraft" to mcVersion)
    instance.loader?.let { loader ->
        val depKey = when (loader.id) {
            "fabric" -> "fabric-loader"
            "neoforge" -> "neoforge"
            else -> null
        }
        val loaderVersion = loader.version
        if (depKey != null && !loaderVersion.isNullOrBlank()) {
            dependencies[depKey] = loaderVersion
        }
    }

    val dir = instance.directory
    val modsDir = dir.resolve("mods")
    val enabledJars = if (Files.isDirectory(modsDir, LinkOption.NOFOLLOW_LINKS)) {
        Files.list(modsDir).use { stream ->
            stream.filter {
                Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) &&
                    it.fileName.toString().endsWith(".jar", ignoreCase = true)
            }.sorted().toList()
        }
    } else {
        emptyList()
    }

    val hashesByFile = enabledJars.map { path ->
        checkActive()
        val size = Files.size(path)
        val sha1 = ModFileCache.sha1(path, checkActive).lowercase()
        Triple(path, size, sha1)
    }

    val matches: Map<String, ModrinthFileMatch> = if (hashesByFile.isEmpty()) {
        emptyMap()
    } else {
        try {
            withTimeoutOrNull(IDENTIFY_TIMEOUT_MS) {
                identify(hashesByFile.map { it.third }.toSet())
            }.orEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyMap()
        }
    }

    val indexFiles = mutableListOf<MrpackFile>()
    val overrideFiles = mutableListOf<Pair<Path, String>>()

    for ((path, localSize, localSha1) in hashesByFile) {
        val relative = dir.relativize(path).joinToString("/")
        val match = matches[localSha1] ?: matches.entries.firstOrNull { it.key.equals(localSha1, true) }?.value
        val matchedDownload = match?.files?.firstOrNull { dl ->
            dl.hashes["sha1"]?.equals(localSha1, ignoreCase = true) == true
        } ?: match?.files?.firstOrNull { it.primary } ?: match?.files?.firstOrNull()
        val sha512 = matchedDownload?.hashes?.get("sha512")?.lowercase()?.takeIf { it.isValidHex(128) }
        val sha1 = matchedDownload?.hashes?.get("sha1")?.lowercase()?.takeIf { it.isValidHex(40) }
        if (
            matchedDownload != null &&
            isAllowedPackUrl(matchedDownload.url) &&
            sha1 != null &&
            sha1 == localSha1 &&
            sha512 != null &&
            matchedDownload.size == localSize
        ) {
            indexFiles += MrpackFile(
                path = relative,
                downloads = listOf(matchedDownload.url),
                fileSize = localSize,
                sha1 = sha1,
                sha512 = sha512,
                clientEnv = "required",
            )
        } else {
            overrideFiles += path to relative
        }
    }

    for (folder in packContentFolders) {
        if (folder == "mods") continue
        val folderPath = dir.resolve(folder)
        if (!Files.isDirectory(folderPath, LinkOption.NOFOLLOW_LINKS)) continue
        Files.walk(folderPath).use { paths ->
            paths.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.forEach { file ->
                checkActive()
                val relative = dir.relativize(file).joinToString("/")
                overrideFiles += file to relative
            }
        }
    }
    for (rootFile in packRootFiles) {
        val file = dir.resolve(rootFile)
        if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            overrideFiles += file to rootFile
        }
    }

    val indexJson = buildMrpackIndexJson(
        name = instance.id,
        versionId = "1.0.0",
        dependencies = dependencies,
        files = indexFiles,
    )
    ZipOutputStream(out.buffered()).use { zip ->
        zip.putNextEntry(ZipEntry("modrinth.index.json"))
        zip.write(indexJson.encodeToByteArray())
        zip.closeEntry()
        for ((file, relative) in overrideFiles) {
            checkActive()
            zip.putNextEntry(ZipEntry("overrides/$relative"))
            Files.copy(file, zip)
            zip.closeEntry()
        }
    }
}

private fun String.isValidHex(length: Int): Boolean =
    this.length == length && all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
