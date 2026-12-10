/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

internal const val SDL_AAR_PATH = "sdl/SDL3.aar"

fun Project.sdl(tag: String, assetName: String, sha256: String): TaskProvider<StageSdlTask> {
    configureGitHubArtifact("sdl", tag, assetName, sha256)
    return tasks.named("stageSdlNatives", StageSdlTask::class.java)
}

internal fun Project.registerSdl() {
    val download = githubComponent("sdl", "downloadSdlNatives", "libsdl-org/SDL", "natives")
    tasks.register("stageSdlNatives", StageSdlTask::class.java) {
        group = "natives"
        archive.set(download.flatMap { it.archive })
        tag.set(download.flatMap { it.ref })
        sourceUrl.set(download.map { it.sourceUrl })
        outputDir.set(layout.buildDirectory.dir("generated/sdl"))
    }
}

@CacheableTask
abstract class StageSdlTask : PrepareDirectoryTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archive: RegularFileProperty
    @get:Input
    abstract val tag: Property<String>
    @get:Input
    abstract val sourceUrl: Property<String>
    @get:Internal
    val aarFile get() = outputDir.file(SDL_AAR_PATH)

    override fun produce(destination: File) {
        val source = archive.get().asFile
        Sdl3Archive.stage(source, destination, tag.get())
        recordNativeSource(destination, "sdl", source, sourceUrl.get())
    }
}

object Sdl3Archive {
    fun stage(archive: File, destination: File, release: String) {
        val libraries = File(destination, NativeLayout.JNI_LIBRARIES).apply { mkdirs() }
        val legal = File(destination, "assets/${NativeLayout.LICENSES_PATH}/sdl").apply { mkdirs() }
        // The official Android ZIP wraps an AAR; its SO lives in the prefab module.
        ZipFile(archive).use { zip ->
            val aar = zip.getEntry("SDL3-${release.removePrefix("release-")}.aar")
                ?: error("SDL release has no Android AAR")
            // 同一个已校验发布包提供 Java glue、consumer keep 规则和原生库，避免版本错配。
            val androidArchive = File(destination, SDL_AAR_PATH)
            androidArchive.parentFile.mkdirs()
            zip.getInputStream(aar)
                .use { input -> androidArchive.outputStream().use { input.copyTo(it) } }
            var found = false
            var licenseFound = false
            var javaFound = false
            var rulesFound = false
            ZipInputStream(zip.getInputStream(aar)).use { entries ->
                while (true) {
                    val entry = entries.nextEntry ?: break
                    if (entry.name == "prefab/modules/SDL3-shared/libs/android.arm64-v8a/libSDL3.so") {
                        check(!found) { "Duplicate SDL library" }
                        val output = File(libraries, "libSDL3.so")
                        output.outputStream().use { entries.copyTo(it) }
                        checkArm64Elf(output)
                        found = true
                    } else if (entry.name == "META-INF/LICENSE.txt") {
                        File(legal, "LICENSE.txt").outputStream().use { entries.copyTo(it) }
                        licenseFound = true
                    } else if (entry.name == "classes.jar") {
                        javaFound = true
                    } else if (entry.name == "proguard.txt") {
                        rulesFound = true
                    }
                }
            }
            check(found && licenseFound && javaFound && rulesFound) {
                "SDL AAR is missing arm64 library, Java glue, consumer rules or license"
            }
        }
    }
}
