/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.Sync
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream

fun Project.linkernsbypass(commit: String, sha256: String) =
    configureGitHubArtifact("linkernsbypass", commit, "linkernsbypass-$commit.tar.gz", sha256)

object LinkernsbypassLayout {
    const val SOURCES = "linkernsbypass/sources"
    const val PREFAB_HEADERS = "linkernsbypass/prefab-headers"
}

class LibLinkernsbypassPlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        val download = githubComponent(
            "linkernsbypass",
            "downloadLinkernsbypassArchive",
            "bylaws/liblinkernsbypass",
            "adreno",
            GitHubArchiveKind.SOURCE_TAR_GZ,
        )
        val sources = tasks.register("stageLinkernsbypass", StageLinkernsbypassTask::class.java) {
            archive.set(download.flatMap { it.archive })
            outputDir.set(layout.buildDirectory.dir(LinkernsbypassLayout.SOURCES))
        }
        val sourceRoot = sources.flatMap { it.outputDir.dir("linkernsbypass") }
        val headers = tasks.register("stageLinkernsbypassHeaders", Sync::class.java) {
            from(sourceRoot) { include("android_linker_ns.h") }
            into(layout.buildDirectory.dir(LinkernsbypassLayout.PREFAB_HEADERS))
        }
        tasks.register("stageLinkernsbypassLicense", StageNativeLicenseTask::class.java) {
            component.set("linkernsbypass")
            license.set(sourceRoot.map { it.file("LICENSE") })
            outputDir.set(layout.buildDirectory.dir("generated/linkernsbypass-license-assets"))
        }
        tasks.matching { it.name.startsWith("configureCMake") }.configureEach { dependsOn(sources) }
        tasks.matching { it.name.startsWith("prefab") }.configureEach { dependsOn(headers) }
    }
}

@CacheableTask
abstract class StageLinkernsbypassTask : PrepareDirectoryTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archive: RegularFileProperty

    override fun produce(destination: File) {
        val unpacked = destination.resolve("unpacked").apply { mkdir() }
        GZIPInputStream(archive.get().asFile.inputStream().buffered()).use {
            TarArchives.extract(
                it,
                unpacked
            )
        }
        val root = TarArchives.singleRoot(unpacked)
        check(root.resolve("android_linker_ns.cpp").isFile) { "Incomplete linkernsbypass sources: $root" }
        Files.move(root.toPath(), destination.resolve("linkernsbypass").toPath())
        Files.delete(unpacked.toPath())
    }
}

@CacheableTask
abstract class StageNativeLicenseTask : PrepareDirectoryTask() {
    @get:Input
    abstract val component: Property<String>
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val license: RegularFileProperty

    override fun produce(destination: File) {
        license.get().asFile.copyTo(destination.resolve("${NativeLayout.LICENSES_PATH}/${component.get()}/LICENSE"))
    }
}
