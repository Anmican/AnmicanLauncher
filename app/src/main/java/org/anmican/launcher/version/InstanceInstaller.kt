/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import java.nio.file.Files
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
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
        if (loader != null && loaderVersion == null)
            throw InvalidInput(R.string.select_a_mod_loader_version)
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
        if (current.directory != instance.directory)
            throw InvalidState(R.string.instance_folder_changed)
        val vanilla = current.readVanilla() ?: throw InvalidState(R.string.original_loader_required)
        current.requireVersion()
        if (current.modLoader != null && current.modLoader != loader)
            throw InvalidInput(R.string.different_loader)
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
        if (instance.directory != update.directory)
            throw InvalidState(R.string.instance_folder_changed)
        val existing = instance.readVanilla() ?: throw InvalidState(R.string.vanilla_configuration_missing)
        val current = VersionJson.fromJsonObject(GameInstance.parseMetadata(existing))
        if (current.id != update.summary.id)
            throw InvalidState(R.string.minecraft_version_changed_for_this_instance)
        val actual = Sha1.hex(existing)
        if (!actual.equals(update.summary.sha1, ignoreCase = true)) {
            if (!actual.equals(update.localSha1, ignoreCase = true))
                throw InvalidState(R.string.refresh_vanilla_manifest)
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
