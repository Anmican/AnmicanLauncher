/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.project
import java.io.File

/** Explicit DSL entry point so IDE navigation leads to the component source. */
fun Project.jre(tag: String, assetName: String, sha256: String) =
    configureGitHubArtifact("jre", tag, assetName, sha256)

fun Project.bundleJreEnabled(): Boolean =
    providers.gradleProperty("bundleJre").map(String::toBooleanStrict).getOrElse(true)

/** Stage the shared JRE archive as an asset in the calling application. */
fun Project.stageBundledJre(variantName: String): TaskProvider<StageBundledJreTask> {
    val archive = configurations.create("${variantName}BundledJre") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }
    dependencies.add(
        archive.name,
        dependencies.project(path = ":lib-jre", configuration = JreLayout.ARCHIVE_CONFIGURATION),
    )
    val suffix = variantName.replaceFirstChar(Char::uppercaseChar)
    return tasks.register("stage${suffix}BundledJre", StageBundledJreTask::class.java) {
        archiveFile.fileProvider(archive.elements.map { it.single().asFile })
    }
}

object JreLayout {
    const val DOWNLOAD_TASK = "downloadJre"
    const val ARCHIVE_CONFIGURATION = "jreArchive"
}

class LibJrePlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val download = project.githubComponent(
            "jre",
            JreLayout.DOWNLOAD_TASK,
            "Anmican/AndroidJre-build",
            "jre",
        )
        project.configurations.create(JreLayout.ARCHIVE_CONFIGURATION) {
            isCanBeConsumed = true
            isCanBeResolved = false
            outgoing.artifact(download.flatMap { it.archive }) { builtBy(download) }
        }
    }
}

@CacheableTask
abstract class StageBundledJreTask : PrepareDirectoryTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val archiveFile: RegularFileProperty

    override fun produce(destination: File) {
        val archive = archiveFile.get().asFile
        val target = destination.resolve("jre/${archive.name}")
        target.parentFile.mkdirs()
        archive.copyTo(target)
    }
}
