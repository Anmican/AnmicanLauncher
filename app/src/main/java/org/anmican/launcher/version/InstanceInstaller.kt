/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import java.nio.file.Files
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.utils.writeAtomically
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.InstallPhase
import org.anmican.launcher.version.files.InstallSummary
import org.anmican.launcher.version.files.VersionResources
import org.anmican.launcher.version.loader.ModLoader
import org.anmican.launcher.version.metadata.SupportedVersions
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionManifest
import org.anmican.launcher.version.metadata.VersionMetadata

/** The caller holds the instance lock throughout installation or repair. */
class InstanceInstaller(
    private val manager: InstanceManager,
    private val preferences: VersionSettingsData,
) {
    suspend fun install(
        summary: VersionManifest.VersionSummary, instanceId: String,
        loader: ModLoader? = null, loaderVersion: String? = null,
        operation: DownloadSession
    ): InstallSummary {
        SupportedVersions.unsupportedReason(summary)?.let { error(it) }
        require(loader == null || loaderVersion != null) { "未选择模组加载器版本" }
        operation.checkActive()
        manager.availableInstanceDir(instanceId)
        operation.onPhase(InstallPhase.VERSION_JSON)
        val bytes = VersionMetadata.fetchBytes(summary, operation)
        val profile = loader?.resolveProfile(checkNotNull(summary.id), checkNotNull(loaderVersion), operation)
        if (loader != null && profile != null) {
            val merged = GameInstance.mergeProfile(
                GameInstance.parseMetadata(bytes), GameInstance.parseMetadata(profile), loader
            )
            VersionJson.fromJsonObject(merged).validate()
        }
        operation.checkActive()
        val directory = manager.create(instanceId).directory
        try {
            if (loader != null && profile != null) directory.resolve(loader.configFileName).writeAtomically(profile)
            if (GameInstance.hasAmbiguousVanillaName(instanceId)) {
                // The downloader verifies and replaces this empty target before launch.
                Files.createFile(directory.resolve(GameInstance.CLIENT_JAR))
            }
            directory.resolve(GameInstance.VANILLA_JSON).writeAtomically(bytes)
        } catch (error: Exception) {
            runCatching { manager.delete(instanceId) }.exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
        return repair(instanceId, operation)
    }

    suspend fun repair(instanceId: String, operation: DownloadSession): InstallSummary {
        val instance = manager.get(instanceId)
        return prepare(instance, instance.modLoader, operation)
    }

    suspend fun installLoader(
        instance: GameInstance,
        loader: ModLoader,
        loaderVersion: String,
        operation: DownloadSession,
    ): InstallSummary {
        operation.checkActive()
        val current = manager.get(instance.instanceId)
        check(current.directory == instance.directory) { "实例目录已切换" }
        val vanilla = checkNotNull(current.readVanilla()) { "单文件实例需使用其原有加载器配置" }
        current.requireVersion()
        require(current.modLoader == null || current.modLoader == loader) { "此实例使用其他模组加载器" }
        if (current.loaderVersion != loaderVersion || current.modLoader != loader) {
            val base = GameInstance.parseMetadata(vanilla)
            val game = checkNotNull(VersionJson.fromJsonObject(base).id)
            val profile = loader.resolveProfile(game, loaderVersion, operation)
            val merged = GameInstance.mergeProfile(base, GameInstance.parseMetadata(profile), loader)
            VersionJson.fromJsonObject(merged).validate()
            operation.checkActive()
            current.directory.resolve(loader.configFileName).writeAtomically(profile)
        }
        instance.reloadMetadata()
        return prepare(instance, instance.modLoader, operation)
    }

    /** The caller holds the same instance lock across validation, replacement and repair. */
    suspend fun updateVanillaAndRepair(update: VanillaUpdate, operation: DownloadSession): InstallSummary {
        operation.checkActive()
        val instance = manager.get(update.instanceId)
        check(instance.directory == update.directory) { "实例目录已切换" }
        val existing = checkNotNull(instance.readVanilla()) { "实例缺少原版配置" }
        val current = VersionJson.fromJsonObject(GameInstance.parseMetadata(existing))
        check(current.id == update.summary.id) { "实例的 Minecraft 版本已变化" }
        val actual = Sha1.hex(existing)
        if (!actual.equals(update.summary.sha1, ignoreCase = true)) {
            check(actual.equals(update.localSha1, ignoreCase = true)) { "实例原版配置已变化，请刷新版本清单" }
            instance.requireVersion()
            operation.onPhase(InstallPhase.VERSION_JSON)
            val bytes = VersionMetadata.fetchBytes(update.summary, operation)
            instance.validateVanillaReplacement(bytes)
            operation.checkActive()
            instance.jsonPath.writeAtomically(bytes)
        }
        return repair(update.instanceId, operation)
    }

    private suspend fun prepare(
        instance: GameInstance, loader: ModLoader?, operation: DownloadSession,
    ): InstallSummary {
        operation.checkActive()
        val files = instance.files()
        if (loader != null) {
            Files.createDirectories(instance.directory.resolve("mods"))
        }
        val result = VersionResources.prepare(files, operation)
        if (result.ok) {
            loader?.prepareFiles(files, operation)
            operation.checkActive()
            GameOptions.ensureDefaults(
                instance.directory,
                if (preferences.autoFillLanguage) preferences.defaultGameLanguage else "",
                preferences.autoFillFullscreen,
            )
            operation.onPhase(InstallPhase.DONE)
        }
        return result
    }
}
