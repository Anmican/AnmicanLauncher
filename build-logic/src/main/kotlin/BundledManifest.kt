/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import groovy.json.JsonOutput
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import java.io.File

internal fun Project.stageBundledManifest(
    variantName: String,
    jreTask: TaskProvider<StageBundledJreTask>?,
    nativesTask: TaskProvider<StageBundledNativesTask>?,
    vulkanTask: TaskProvider<StageBundledTurnipTask>?,
): TaskProvider<StageBundledManifestTask> {
    val suffix = variantName.replaceFirstChar(Char::uppercaseChar)
    return tasks.register("stage${suffix}BundledManifest", StageBundledManifestTask::class.java) {
        if (jreTask != null) {
            jreArchive.set(jreTask.flatMap { it.archiveFile })
        }
        if (nativesTask != null) {
            nativeArchives.from(nativesTask.flatMap { it.lwjglArchive })
            if (bundleJnaEnabled()) {
                nativeArchives.from(nativesTask.flatMap { it.jnaArchive })
            }
        }
        if (vulkanTask != null) {
            vulkanDriver.set(vulkanTask.flatMap { it.driverFile })
        }
    }
}

@CacheableTask
abstract class StageBundledManifestTask : PrepareDirectoryTask() {
    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val jreArchive: RegularFileProperty

    @get:Optional
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val nativeArchives: ConfigurableFileCollection

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val vulkanDriver: RegularFileProperty

    override fun produce(destination: File) {
        val jreEntries = jreArchive.orNull?.asFile?.let { file ->
            val id = stripJreExtension(file.name)
            listOf(
                linkedMapOf(
                    "id" to id,
                    "name" to id,
                    "asset" to "jre/${file.name}",
                    "sha256" to sha256Of(file),
                )
            )
        } ?: emptyList()

        val nativeEntries = nativeArchives.files
            .sortedBy { it.name }
            .map { file ->
                linkedMapOf(
                    "id" to file.name,
                    "asset" to "natives/${file.name}",
                    "sha256" to sha256Of(file),
                )
            }

        val vulkanEntries = vulkanDriver.orNull?.asFile?.let { file ->
            listOf(
                linkedMapOf(
                    "id" to "turnip",
                    "name" to "Turnip",
                    "asset" to VulkanLayout.TURNIP_DRIVER,
                    "version" to sha256Of(file).take(16),
                )
            )
        } ?: emptyList()

        val manifest = linkedMapOf(
            "jre" to jreEntries,
            "natives" to nativeEntries,
            "vulkan" to vulkanEntries,
        )
        destination.resolve("bundled-manifest.json").writeText(JsonOutput.prettyPrint(JsonOutput.toJson(manifest)))
    }

    private fun stripJreExtension(fileName: String): String {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".tar.zst") -> fileName.dropLast(".tar.zst".length)
            lower.endsWith(".tar.xz") -> fileName.dropLast(".tar.xz".length)
            else -> fileName
        }
    }
}
