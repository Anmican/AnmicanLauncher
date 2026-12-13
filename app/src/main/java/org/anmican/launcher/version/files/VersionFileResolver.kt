/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.files

import java.nio.file.Path
import kotlinx.serialization.json.JsonObject
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext

/** Resolves the files shared by the launcher and resource preparation without disk I/O. */
internal object VersionFileResolver {
    fun classpath(
        files: VersionFiles,
        context: VersionRuleContext = VersionRuleContext.ANDROID_ARM64,
    ): List<String> {
        val paths =
            resolveLibraryPaths(files.version, context).keys.toList() + listOf(files.clientPath)
        return paths.map { files.root.resolve(it).toAbsolutePath().normalize().toString() }
    }

    fun plan(
        files: VersionFiles,
        context: VersionRuleContext = VersionRuleContext.ANDROID_ARM64,
        includeAssets: Boolean = false,
    ): ResourcePlan = plan(files.version, files.clientPath, context, includeAssets)

    fun plan(
        version: VersionJson,
        clientPath: Path,
        context: VersionRuleContext,
        includeAssets: Boolean = false,
        onLog: (String) -> Unit = {},
    ): ResourcePlan {
        val targets = linkedMapOf<VersionFileKind, List<VersionFile>>()
        targets[VersionFileKind.CLIENT_JAR] = listOfNotNull(clientFile(version, clientPath))
        targets[VersionFileKind.LIBRARY] =
            resolveLibraryPaths(version, context, onLog).map { (path, library) ->
                val artifact = library.artifact()
                VersionFile(
                    checkNotNull(artifact.url),
                    path,
                    artifact.sha1,
                    artifact.size?.takeIf { it > 0 })
            }
        version.assetIndex?.let { index ->
            if (includeAssets && index.id != null && index.url != null && index.sha1 != null) {
                targets[VersionFileKind.ASSET_INDEX] = listOf(
                    file(
                        "assets/indexes/${version.assetIndexName()}.json",
                        index.url,
                        index.sha1,
                        index.size
                    ),
                )
            } else if (!includeAssets) {
                onLog(appString(R.string.skipped_asset_index, index.id))
            }
        }
        version.logging?.client?.file?.let { log ->
            if (log.url != null && log.sha1 != null) {
                targets[VersionFileKind.LOGGING_CONFIG] = listOf(
                    file("assets/log_configs/${log.sha1}", log.url, log.sha1, log.size),
                )
            }
        }
        return ResourcePlan(targets)
    }

    private fun clientFile(version: VersionJson, path: Path): VersionFile? {
        val client = version.downloads?.client ?: return null
        // The instance supplies this path; metadata paths still go through relativePath.
        return VersionFile(
            client.url ?: return null,
            if (path.isAbsolute) path else relativePath(path.toString()),
            client.sha1 ?: return null,
            client.size?.takeIf { it > 0 }
        )
    }

    private fun resolveLibraryPaths(
        version: VersionJson,
        context: VersionRuleContext,
        onLog: (String) -> Unit = {},
    ): Map<Path, VersionJson.Library> {
        val notes = mutableListOf<String>()
        val groups = version.resolveLibraries(context, notes)
        onLog(
            appString(R.string.rule_profile_os_arch, context.label, context.osName, context.osArch) +
                    (context.osVersion?.let { ", version=$it" } ?: "") + ")")
        notes.forEach(onLog)
        val substitutions = mutableSetOf<String>()
        val linux = groups.linux.filterNot { entry ->
            val name = checkNotNull(entry.library.name)
            val classifier = name.substringBefore('@').split(':').getOrNull(3)
            val useLauncherNative = classifier != null &&
                    (classifier.startsWith(
                        "natives-",
                        ignoreCase = true
                    ) || linuxNativeClassifier.matches(classifier))
            if (useLauncherNative && substitutions.add(name)) onLog(appString(R.string.native_using_bundled_native_components, name))
            useLauncherNative
        }
        val files = linkedMapOf<Path, VersionJson.Library>()
        for ((_, library) in (groups.common + linux).sortedBy { it.index }) {
            files[relativePath("libraries/${library.artifactPath()}")] = library
        }
        return files
    }

    internal fun libraryFile(library: VersionJson.Library): VersionFile {
        val artifact = library.artifact()
        return file(
            "libraries/${relativePath(library.artifactPath())}",
            checkNotNull(artifact.url),
            artifact.sha1,
            artifact.size,
        )
    }

    private fun file(path: String, url: String, sha1: String?, size: Long?): VersionFile =
        VersionFile(url, relativePath(path), sha1, size?.takeIf { it > 0 })

    private fun relativePath(path: String): Path {
        val destination = Path.of(path).normalize()
        if (destination.isAbsolute || destination.startsWith(".."))
            throw InvalidInput(R.string.path_outside_game_directory, path)
        return destination
    }

    internal fun planAssetObjects(
        index: AssetIndex,
        objectsBaseUrl: String = ASSET_OBJECTS_BASE,
        notes: MutableList<String>? = null,
    ): List<VersionFile> {
        val objects = index.objects.orEmpty()
        if (objects.isEmpty()) {
            notes?.add(appString(R.string.asset_index_lacks_objects_field))
            return emptyList()
        }
        val seen = HashMap<String, VersionFile>(objects.size)
        for ((name, obj) in objects) {
            val hash = obj.hash
            if (hash == null || hash.length < 2) {
                notes?.add(appString(R.string.skipping_asset_with_no_valid_hash, name))
                continue
            }
            if (seen.containsKey(hash)) continue
            val prefix = hash.substring(0, 2)
            seen[hash] = VersionFile(
                url = "$objectsBaseUrl/$prefix/$hash",
                destination = Path.of("assets/objects/$prefix/$hash"),
                sha1 = hash,
                expectedSize = obj.size?.takeIf { it > 0 },
            )
        }
        return seen.values.toList()
    }

    private const val ASSET_OBJECTS_BASE = "https://resources.download.minecraft.net"
    private val linuxNativeClassifier = Regex("linux(?:[-_].*)?", RegexOption.IGNORE_CASE)
}

internal data class VersionFile(
    val url: String,
    val destination: Path,
    val sha1: String?,
    val expectedSize: Long?,
)

internal data class ResourcePlan(private val targetsByKind: Map<VersionFileKind, List<VersionFile>>) {
    val targets = targetsByKind.values.flatten()
    val totalBytes: Long get() = targets.sumOf { it.expectedSize ?: 0 }

    fun byKind(kind: VersionFileKind): List<VersionFile> = targetsByKind[kind].orEmpty()
}

internal enum class VersionFileKind { CLIENT_JAR, LIBRARY, ASSET_INDEX, LOGGING_CONFIG }

data class VersionFiles(
    val version: VersionJson,
    val root: Path,
    val clientPath: Path,
    val raw: JsonObject = JsonObject(emptyMap()),
)
