/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import java.io.File

/** Configure the prebuilt LWJGL native archive. */
fun Project.lwjglNatives(tag: String, assetName: String, sha256: String) =
    configureGitHubArtifact("lwjglNatives", tag, assetName, sha256)

fun Project.bundleNativesEnabled(): Boolean =
    providers.gradleProperty("bundleNatives").map(String::toBooleanStrict).getOrElse(true)

internal fun Project.registerBundledNatives() {
    githubComponent("lwjglNatives", "downloadLwjglNatives", "Anmican/AndroidLWJGL-build", "lwjgl")
}

internal fun Project.stageBundledNatives(variantName: String): TaskProvider<StageBundledNativesTask> {
    val lwjgl = tasks.named("downloadLwjglNatives", DownloadGitHubTask::class.java)
    val suffix = variantName.replaceFirstChar(Char::uppercaseChar)
    return tasks.register("stage${suffix}BundledNatives", StageBundledNativesTask::class.java) {
        lwjglArchive.set(lwjgl.flatMap { it.archive })
    }
}

@CacheableTask
abstract class StageBundledNativesTask : PrepareDirectoryTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val lwjglArchive: RegularFileProperty

    override fun produce(destination: File) {
        val archive = lwjglArchive.get().asFile
        val target = destination.resolve("natives/${archive.name}")
        target.parentFile.mkdirs()
        archive.copyTo(target)
    }
}
