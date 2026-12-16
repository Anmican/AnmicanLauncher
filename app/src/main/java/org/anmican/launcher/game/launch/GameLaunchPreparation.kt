/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.account.AccountType
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.settings.GameSettings
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.version.GameDirectory
import org.anmican.launcher.version.files.ResourceVerificationException
import org.anmican.launcher.version.files.ResourceVerificationIssue
import org.anmican.launcher.version.files.VersionResources
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.VersionRuleContext
import org.anmican.vulkan.VulkanDriver

internal class GameLaunchPreparation(
    private val app: AnmicanApplication,
    private val jre: JreComponentManager,
    private val vulkan: VulkanComponentManager,
) {
    suspend fun prepare(
        instanceId: String,
        onProgress: (Int) -> Unit,
    ): GameRequest = withContext(Dispatchers.IO) {
        val settings = Settings.data.first()
        val account = checkNotNull(settings.account.selected) { app.getString(R.string.select_a_valid_game_account_first) }
        val root = GameDirectory.resolve(app, settings.version.gameDirectory)
        root.prepare()

        val instance = root.manager().get(instanceId)
        val version = instance.requireVersion()
        val instanceSettings = InstanceSettings.get(instance.directory).data.first()
        val overrides = instanceSettings.game
        val customJvmArgs = JvmArguments.parseCustomArgs(overrides.customJvmArgs)
        val gameSettings = GameSettings.resolve(overrides, settings.game)

        val natives = app.runtimeNativePackages().select(version)
        val jreId = jre.prepareForLaunch(version.javaVersion?.majorVersion ?: 25, instanceSettings.jreId)
        val [driverId, driver] = vulkan.prepareForLaunch(
            checkNotNull(MinecraftVersion.parse(version.minecraftVersion)) { app.getString(R.string.unrecognized_version) },
            instanceSettings.vulkanId,
        )

        onProgress(R.string.verifying_game_files)
        val files = instance.files()
        val issues = mutableListOf<ResourceVerificationIssue>()
        try {
            VersionResources.verify(files, VersionRuleContext.ANDROID_ARM64_GAME)
        } catch (error: ResourceVerificationException) {
            issues += error.issues
        }
        try {
            instance.modLoader?.verifyFiles(files)
        } catch (error: ResourceVerificationException) {
            issues += error.issues
        }
        if (issues.isNotEmpty()) throw ResourceVerificationException(issues)
        val onlineSession = if (account.type == AccountType.MICROSOFT) {
            onProgress(R.string.verifying_microsoft_session)
            AccountManager.refresh(account)
        } else null
        val player = onlineSession?.account ?: account
        GameRequest(
            instanceId = instanceId,
            gameRoot = root.root.toString(),
            versionsRoot = root.versions.toString(),
            playerName = player.name,
            playerUuid = player.id,
            onlineSession = onlineSession?.let { OnlineGameSession(it.accessToken, it.xuid) },
            components = RuntimeComponents(
                jreId, driverId, (driver as? VulkanDriver.Custom)?.path, natives.ids,
            ),
            gameSettings = gameSettings,
            customJvmArgs = customJvmArgs,
        )
    }
}
