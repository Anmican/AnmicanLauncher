/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import com.android.build.api.dsl.ApkSigningConfig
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

class SigningPlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        fun loadProperties(fileName: String): Properties {
            val propsFile = layout.projectDirectory.file(fileName)
            return Properties().apply {
                providers.fileContents(propsFile).asText.orNull?.reader()?.use { load(it) }
            }
        }

        fun envValue(name: String) =
            providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }

        fun Properties.propValue(key: String) = getProperty(key)?.takeIf { it.isNotBlank() }

        fun decodeBase64Keystore(envName: String, relativeOutputPath: String): File? {
            val encoded = envValue(envName) ?: return null
            val target = layout.buildDirectory.file(relativeOutputPath).get().asFile
            target.parentFile.mkdirs()
            target.writeBytes(Base64.getMimeDecoder().decode(encoded.trim()))
            return target
        }

        val signing = loadProperties("keystore.properties")
        val decodedKeystore = decodeBase64Keystore("KEYSTORE_BASE64", "release-signing/keystore.p12")
        val store: File? = decodedKeystore
            ?: envValue("KEYSTORE_FILE")?.let { file(it) }
            ?: signing.propValue("storeFile")?.let { file(it) }
        val releaseStorePassword = envValue("KEYSTORE_STORE_PASSWORD") ?: signing.propValue("storePassword")
        val alias = envValue("KEYSTORE_KEY_ALIAS") ?: signing.propValue("keyAlias")
        val releaseKeyPassword = envValue("KEYSTORE_KEY_PASSWORD")
            ?: signing.propValue("keyPassword")
            ?: releaseStorePassword
        val releaseStoreType = envValue("KEYSTORE_STORE_TYPE")
            ?: signing.propValue("storeType")
            ?: if (decodedKeystore != null) "PKCS12" else null
        val signingError = when {
            store == null || releaseStorePassword == null || alias == null ->
                "Release signing requires KEYSTORE_BASE64 (or KEYSTORE_FILE), KEYSTORE_STORE_PASSWORD, and KEYSTORE_KEY_ALIAS environment variables, or keystore.properties."

            !store.isFile -> "The Release signing keystore does not exist: ${store.absolutePath}"
            else -> null
        }
        val requireReleaseSigning =
            tasks.register("requireReleaseSigning", RequireSigningTask::class.java) {
                failureMessage.set(signingError)
            }

        val decodedDevKeystore = decodeBase64Keystore("DEBUG_KEYSTORE_BASE64", "dev-signing/debug.keystore")
        val devStore: File? = decodedDevKeystore
            ?: envValue("DEBUG_KEYSTORE_FILE")?.let { file(it) }
            ?: signing.propValue("debugStoreFile")?.let { file(it) }
        val devStorePassword = envValue("DEBUG_KEYSTORE_STORE_PASSWORD")
            ?: signing.propValue("debugStorePassword")
            ?: "android"
        val devAlias = envValue("DEBUG_KEYSTORE_KEY_ALIAS")
            ?: signing.propValue("debugKeyAlias")
            ?: "androiddebugkey"
        val devKeyPassword = envValue("DEBUG_KEYSTORE_KEY_PASSWORD")
            ?: signing.propValue("debugKeyPassword")
            ?: devStorePassword
        val devStoreType = envValue("DEBUG_KEYSTORE_STORE_TYPE")
            ?: signing.propValue("debugStoreType")
        val devSigningError = when {
            devStore == null ->
                "Dev signing requires DEBUG_KEYSTORE_BASE64 (or DEBUG_KEYSTORE_FILE) environment variable, or debugStoreFile in keystore.properties."

            !devStore.isFile -> "The Dev signing keystore does not exist: ${devStore.absolutePath}"
            else -> null
        }
        val requireDevSigning =
            tasks.register("requireDevSigning", RequireSigningTask::class.java) {
                failureMessage.set(devSigningError)
            }

        val app = project(":app")
        app.pluginManager.withPlugin("com.android.application") {
            val components =
                app.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
            components.finalizeDsl { android ->
                if (signingError == null) {
                    val release = android.signingConfigs.create("release") {
                        useV3Only()
                        storeFile = store
                        storePassword = releaseStorePassword
                        keyAlias = alias
                        keyPassword = releaseKeyPassword
                        releaseStoreType?.let { storeType = it }
                    }
                    android.buildTypes.getByName("release").signingConfig = release
                }
                if (devSigningError == null) {
                    val dev = android.signingConfigs.create("dev") {
                        useV3Only()
                        storeFile = devStore
                        storePassword = devStorePassword
                        keyAlias = devAlias
                        keyPassword = devKeyPassword
                        devStoreType?.let { storeType = it }
                    }
                    android.buildTypes.getByName("dev").signingConfig = dev
                }
                android.signingConfigs.named("debug").configure {
                    useV3Only()
                }
            }
            app.tasks.matching { it.name == "packageRelease" }.configureEach {
                dependsOn(requireReleaseSigning)
            }
            app.tasks.matching { it.name == "packageDev" }.configureEach {
                dependsOn(requireDevSigning)
            }
        }
    }
}

private fun ApkSigningConfig.useV3Only() {
    enableV1Signing = false
    enableV2Signing = false
    enableV3Signing = true
}

@DisableCachingByDefault(because = "Validates signing configuration without producing outputs")
abstract class RequireSigningTask : DefaultTask() {
    @get:Input
    @get:Optional
    abstract val failureMessage: Property<String>

    @TaskAction
    fun validateSigning() {
        failureMessage.orNull?.let { throw GradleException(it) }
    }
}
