/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.util.Base64
import java.util.Properties

class ReleaseSigningPlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        val signingFile = layout.projectDirectory.file("keystore.properties")
        val signing = Properties().apply {
            providers.fileContents(signingFile).asText.orNull?.reader()?.use { load(it) }
        }

        fun envValue(name: String) =
            providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }

        fun propValue(key: String) = signing.getProperty(key)?.takeIf { it.isNotBlank() }

        val keystoreBase64 = envValue("KEYSTORE_BASE64")
        val decodedKeystore: File? = keystoreBase64?.let { encoded ->
            val target = layout.buildDirectory.file("release-signing/keystore.p12").get().asFile
            target.parentFile.mkdirs()
            target.writeBytes(Base64.getMimeDecoder().decode(encoded.trim()))
            target
        }

        val store: File? = decodedKeystore
            ?: envValue("KEYSTORE_FILE")?.let { file(it) }
            ?: propValue("storeFile")?.let { file(it) }
        val releaseStorePassword = envValue("KEYSTORE_STORE_PASSWORD") ?: propValue("storePassword")
        val alias = envValue("KEYSTORE_KEY_ALIAS") ?: propValue("keyAlias")
        val releaseKeyPassword = envValue("KEYSTORE_KEY_PASSWORD")
            ?: propValue("keyPassword")
            ?: releaseStorePassword
        val releaseStoreType = envValue("KEYSTORE_STORE_TYPE")
            ?: propValue("storeType")
            ?: if (decodedKeystore != null) "PKCS12" else null
        val signingError = when {
            store == null || releaseStorePassword == null || alias == null ->
                "Release signing requires KEYSTORE_BASE64 (or KEYSTORE_FILE), KEYSTORE_STORE_PASSWORD, and KEYSTORE_KEY_ALIAS environment variables, or keystore.properties."

            !store.isFile -> "The Release signing keystore does not exist: ${store.absolutePath}"
            else -> null
        }
        val requireReleaseSigning =
            tasks.register("requireReleaseSigning", RequireReleaseSigningTask::class.java) {
                failureMessage.set(signingError)
            }

        for (path in listOf(":app", ":vulkanprobe")) {
            val module = project(path)
            module.pluginManager.withPlugin("com.android.application") {
                if (signingError == null) {
                    val components =
                        module.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
                    components.finalizeDsl { android ->
                        val release = android.signingConfigs.create("release") {
                            storeFile = store
                            storePassword = releaseStorePassword
                            keyAlias = alias
                            keyPassword = releaseKeyPassword
                            storeType = releaseStoreType
                        }
                        android.buildTypes.getByName("release").signingConfig = release
                    }
                }
                module.tasks.matching { it.name == "packageRelease" }.configureEach {
                    dependsOn(requireReleaseSigning)
                }
            }
        }
    }
}

@DisableCachingByDefault(because = "Validates signing configuration without producing outputs")
abstract class RequireReleaseSigningTask : DefaultTask() {
    @get:Input
    @get:Optional
    abstract val failureMessage: Property<String>

    @TaskAction
    fun validateSigning() {
        failureMessage.orNull?.let { throw GradleException(it) }
    }
}
