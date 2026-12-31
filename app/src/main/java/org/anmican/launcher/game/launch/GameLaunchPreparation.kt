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
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.account.LauncherAccount
import org.anmican.launcher.account.MinecraftSession
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.game.effectiveRenderScale
import org.anmican.launcher.settings.GameSettings
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.files.ResourceVerificationException
import org.anmican.launcher.version.files.ResourceVerificationIssue
import org.anmican.launcher.version.files.VersionResources
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.VersionRuleContext
import org.anmican.launcher.version.metadata.WindowBackend
import org.anmican.vulkan.VulkanDriver

internal class GameLaunchPreparation(
    private val app: AnmicanApplication,
    private val jre: JreComponentManager,
    private val vulkan: VulkanComponentManager,
) {
    suspend fun prepare(
        selected: GameInstance,
        account: LauncherAccount,
        onlineSession: MinecraftSession?,
        sessionId: String,
    ): GameRequest = withContext(Dispatchers.IO) {
        val settings = Settings.data.first()
        if (settings.account.entries.none { it.id == account.id }) throw InvalidState(R.string.account_removed)
        val instance = app.instanceManager.requireCurrent(selected)
        val version = instance.requireVersion()
        if (!settings.version.allowsVersionType(version.type)) {
            throw InvalidState(R.string.snapshots_disabled)
        }
        val instanceSettings = instance.settings.data.first()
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

        version.checkNativeSupport()
        val renderer = if (version.windowBackend == WindowBackend.GLFW) {
            MobileGlues.resolve(app.packageManager)
        } else null
        val jreId = jre.prepareForLaunch(version.javaVersion?.majorVersion ?: 25, instanceSettings.jreId)
        val driver = if (version.windowBackend == WindowBackend.SDL) vulkan.prepareForLaunch(
            MinecraftVersion.parse(version.minecraftVersion) ?: throw InvalidState(R.string.unrecognized_version),
            instanceSettings.vulkanId,
        ) else null

        val player = onlineSession?.account ?: account
        GameRequest(
            instanceId = selected.id,
            gameRoot = instance.root.toString(),
            playerName = player.name,
            playerUuid = player.id,
            onlineSession = onlineSession?.let { OnlineGameSession(it.accessToken, it.xuid) },
            components = RuntimeComponents(
                jreId, driver?.first, (driver?.second as? VulkanDriver.Custom)?.path,
                glRenderer = renderer,
            ),
            gameSettings = gameSettings,
            backend = version.windowBackend,
            customJvmArgs = customJvmArgs,
            gameBridgeEnabled = instanceSettings.gameBridgeEnabled,
            sessionId = sessionId,
        )
    }

    suspend fun verifyResources(selected: GameInstance) = withContext(Dispatchers.IO) {
        val instance = app.instanceManager.requireCurrent(selected)
        val files = instance.files()
        val issues = mutableListOf<ResourceVerificationIssue>()
        try {
            VersionResources.verify(files, VersionRuleContext.ANDROID_ARM64_GAME)
        } catch (error: ResourceVerificationException) {
            issues += error.issues
        }
        try {
            instance.loader?.provider?.verifyFiles(files)
        } catch (error: ResourceVerificationException) {
            issues += error.issues
        }
        if (issues.isNotEmpty()) throw ResourceVerificationException(issues)
    }
}
