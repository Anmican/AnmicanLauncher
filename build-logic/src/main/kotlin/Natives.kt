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
import java.io.File
import java.util.zip.ZipFile

/** Configure the prebuilt LWJGL native archive. */
fun Project.lwjglNatives(tag: String, assetName: String, sha256: String) =
    configureGitHubArtifact("lwjglNatives", tag, assetName, sha256)

internal fun Project.registerBundledNatives() {
    val download = githubComponent("lwjglNatives", "downloadLwjglNatives", "Anmican/AndroidLWJGL-build", "lwjgl")
    tasks.register("stageLwjglNatives", StageLwjglTask::class.java) {
        group = "natives"
        archive.set(download.flatMap { it.archive })
        outputDir.set(layout.buildDirectory.dir("generated/lwjgl"))
    }
}

@CacheableTask
abstract class StageLwjglTask : PrepareDirectoryTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archive: RegularFileProperty

    override fun produce(destination: File) {
        val assets = destination.toPath().resolve("assets")
        val outputs = mutableSetOf<String>()
        ZipFile(archive.get().asFile).use { zip ->
            for (entry in zip.entries()) {
                if (entry.isDirectory) continue
                val path = entry.name
                require(path.split('/').none { it.isEmpty() || it == "." || it == ".." || '\\' in it || ':' in it })
                val target = when {
                    path.startsWith("licenses/") -> "${NativeLayout.LICENSES_PATH}/lwjgl/${path.removePrefix("licenses/")}"
                    path.endsWith(".so") -> "natives/$path"
                    else -> continue
                }
                check(outputs.add(target)) { "Duplicate LWJGL output: $target" }
                val file = assets.resolve(target).toFile()
                file.parentFile.mkdirs()
                zip.getInputStream(entry).use { input -> file.outputStream().use { input.copyTo(it) } }
                if (target.startsWith("natives/")) checkArm64Elf(file)
            }
        }
        for (series in listOf("3.3", "3.4")) {
            check("natives/lwjgl/$series/liblwjgl.so" in outputs) { "Missing LWJGL Core $series" }
        }
    }
}
