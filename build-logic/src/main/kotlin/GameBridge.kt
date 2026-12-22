/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.project
import org.gradle.kotlin.dsl.register

abstract class GameBridgeExtension {
    abstract val assetDirectory: Property<String>
}

class GameBridgePlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val options = project.extensions.create<GameBridgeExtension>("gameBridge")
        project.pluginManager.withPlugin("com.android.application") {
            project.packageBridge(options)
        }
    }
}

// Keep the JVM jar intact as an asset, outside the Android dex classpath.
private fun Project.packageBridge(options: GameBridgeExtension) {
    val bridge = configurations.detachedConfiguration(
        dependencies.project(path = ":game-bridge", configuration = "runtimeElements"),
    ).apply { isTransitive = false }
    val stage = tasks.register<StageGameBridgeTask>("stageGameBridge") {
        assetDirectory.set(options.assetDirectory)
        jar.fileProvider(bridge.elements.map { it.single().asFile })
        outputDir.set(layout.buildDirectory.dir("generated/game-bridge/assets"))
    }
    extensions.configure<ApplicationAndroidComponentsExtension> {
        finalizeDsl { android ->
            options.assetDirectory.finalizeValue()
            val dir = options.assetDirectory.get()
            require(dir.split('/').all { it.matches(Regex("[A-Za-z0-9_-]+")) }) {
                "gameBridge.assetDirectory must be a relative directory under assets"
            }
            android.defaultConfig.buildConfigField("String", "GAME_BRIDGE_ASSET", "\"$dir/game-bridge.jar\"")
        }
        onVariants { variant ->
            variant.sources.assets?.addGeneratedSourceDirectory(stage, StageGameBridgeTask::outputDir)
        }
    }
}

abstract class StageGameBridgeTask : DefaultTask() {
    @get:Inject abstract val files: FileSystemOperations
    @get:Input abstract val assetDirectory: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val jar: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun stage() {
        files.sync {
            into(outputDir)
            from(jar) { into(assetDirectory.get()) }
        }
    }
}
