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
import org.anmican.launcher.account.LauncherAccount
import org.anmican.launcher.account.MinecraftSession
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.game.effectiveRenderScale
import org.anmican.launcher.settings.GameSettings
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.version.GameDirectory
import org.anmican.launcher.version.InstalledInstance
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
        selected: InstalledInstance,
        account: LauncherAccount,
        onlineSession: MinecraftSession?,
        sessionId: String,
    ): GameRequest = withContext(Dispatchers.IO) {
        val settings = Settings.data.first()
        check(settings.account.entries.any { it.id == account.id }) { app.getString(R.string.account_removed) }
        val root = GameDirectory.resolve(app, settings.version.gameDirectory)
        root.prepare()

        val instance = root.manager().get(selected.id)
        check(instance.directory == selected.directory) { app.getString(R.string.reopen_instance_management) }
        val version = instance.requireVersion()
        val instanceSettings = InstanceSettings.get(instance.directory).data.first()
        val overrides = instanceSettings.game
        val customJvmArgs = JvmArguments.parseCustomArgs(overrides.customJvmArgs)
        val runtime = RuntimeGameSettings.data.first()
        val resolvedSettings = GameSettings.resolve(overrides, settings.game)
        val gameSettings = if (runtime.displaySettingsMigrated) {
            resolvedSettings.copy(
                sidePaddingPx = runtime.sidePaddingPx,
                renderScale = runtime.effectiveRenderScale,
            )
        } else {
            resolvedSettings
        }

        val natives = app.nativeComponents.prepareForLaunch(instance.nativeRequirements)
        val jreId = jre.prepareForLaunch(version.javaVersion?.majorVersion ?: 25, instanceSettings.jreId)
        val [driverId, driver] = vulkan.prepareForLaunch(
            checkNotNull(MinecraftVersion.parse(version.minecraftVersion)) { app.getString(R.string.unrecognized_version) },
            instanceSettings.vulkanId,
        )

        val player = onlineSession?.account ?: account
        GameRequest(
            instanceId = selected.id,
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
            sessionId = sessionId,
        )
    }

    suspend fun verifyResources(selected: InstalledInstance) = withContext(Dispatchers.IO) {
        val root = GameDirectory.resolve(app, Settings.data.first().version.gameDirectory)
        val instance = root.manager().get(selected.id)
        check(instance.directory == selected.directory) { app.getString(R.string.reopen_instance_management) }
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
    }
}
