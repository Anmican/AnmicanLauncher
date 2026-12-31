/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.withType

class AppPlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        // Keep the test worker and its cache key in sync with the Gradle JVM locale.
        val language = providers.systemProperty("user.language")
        val country = providers.systemProperty("user.country")
        tasks.withType<Test>().configureEach {
            language.orNull?.let { systemProperty("user.language", it) }
            country.orNull?.let { systemProperty("user.country", it) }
        }
        registerSdl()
        registerGlfw()
        registerBundledNatives()
        pluginManager.withPlugin("com.android.application") {
            configureAppNatives()
        }
    }
}

private fun Project.configureAppNatives() {
    val stageSdl = tasks.named<StageSdlTask>("stageSdlNatives")
    // SDL 的 AAR 和 libSDL3.so 来自同一份上游制品。
    dependencies.add("implementation", files(stageSdl.flatMap { it.aarFile }))

    val stageGlfw = tasks.named<StageGlfwTask>("stageGlfwNatives")
    val jna = stageJnaDispatch()
    val bundleJre = bundleJreEnabled()
    val bundleVulkan = bundleVulkanEnabled()
    val stageLwjgl = tasks.named<StageLwjglTask>("stageLwjglNatives")

    val sdlDirectory = stageSdl.flatMap { it.outputDir }
    val glfwDirectory = stageGlfw.flatMap { it.outputDir }

    extensions.configure<ApplicationAndroidComponentsExtension> {
        onVariants { variant ->
            variant.sources.assets?.addGeneratedSourceDirectory(jna, StageJnaDispatchTask::outputDir)
            val jreTask = if (bundleJre) {
                stageBundledJre(variant.name).also {
                    variant.sources.assets?.addGeneratedSourceDirectory(it, StageBundledJreTask::outputDir)
                }
            } else null
            val vulkanTask = if (bundleVulkan) {
                stageBundledTurnip(variant.name).also {
                    variant.sources.assets?.addGeneratedSourceDirectory(it, StageBundledTurnipTask::outputDir)
                }
            } else null
            variant.sources.assets?.addGeneratedSourceDirectory(
                stageBundledManifest(variant.name, jreTask, vulkanTask),
                StageBundledManifestTask::outputDir,
            )
            variant.sources.assets?.addStaticSourceDirectory(stageLwjgl.get().outputDir.dir("assets").get().asFile.absolutePath)
            for (directory in listOf(sdlDirectory, glfwDirectory)) {
                val root = directory.get().asFile
                variant.sources.assets?.addStaticSourceDirectory(root.resolve("assets").absolutePath)
                variant.sources.jniLibs?.addStaticSourceDirectory(root.resolve("jniLibs").absolutePath)
            }

            // 从内置切换到外置时重新打包，避免已移除的资源仍占用 APK 空间。
            if (!bundleJre || !bundleVulkan) {
                val name = variant.name.replaceFirstChar(Char::uppercaseChar)
                tasks.matching { it.name == "package$name" }.configureEach {
                    outputs.upToDateWhen { false }
                }
            }
        }
    }

    tasks.matching { it.name == "preBuild" }.configureEach {
        dependsOn(stageSdl, stageGlfw, stageLwjgl)
    }

    tasks.withType<Test>().configureEach {
        dependsOn(stageSdl)
        systemProperty("anmican.sdlDir", sdlDirectory.get().asFile.absolutePath)
    }
}
