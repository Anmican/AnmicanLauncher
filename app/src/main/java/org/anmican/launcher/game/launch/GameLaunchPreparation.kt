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
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.account.AccountType
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.settings.GameSettings
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.version.GameDirectory
import org.anmican.launcher.version.files.ResourceVerificationException
import org.anmican.launcher.version.files.ResourceVerificationIssue
import org.anmican.launcher.version.files.VersionResources
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.VersionRuleContext

internal class GameLaunchPreparation(
    private val app: AnmicanApplication,
) {
    suspend fun prepare(
        instanceId: String,
        onProgress: (String) -> Unit,
    ): GameRequest = withContext(Dispatchers.IO) {
        val settings = Settings.data.first()
        val account = checkNotNull(settings.account.selected) { "请先选择可用的游戏账号" }
        val root = GameDirectory.resolve(app, settings.version.gameDirectory)
        root.prepare()

        val instance = root.manager().get(instanceId)
        val version = instance.requireVersion()
        val overrides = InstanceSettings.get(instance.directory).data.first().game
        val customJvmArgs = JvmArguments.parseCustomArgs(overrides.customJvmArgs)
        val gameSettings = GameSettings.resolve(overrides, settings.game)

        val natives = app.runtimeNativePackages().select(version)
        val jreId = checkNotNull(settings.jre.selectedId) { "请先选择可用 JRE" }
        val components = LaunchComponents.checkForLaunch(
            app, settings, jreId, version.javaVersion?.majorVersion ?: 25,
            checkNotNull(MinecraftVersion.parse(version.minecraftVersion)) { "无法识别 Minecraft 版本" },
        )

        onProgress("校验游戏文件")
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
            onProgress("验证 Microsoft 游戏会话")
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
            components = components.copy(nativePackageIds = natives.ids),
            gameSettings = gameSettings,
            customJvmArgs = customJvmArgs,
        )
    }
}
