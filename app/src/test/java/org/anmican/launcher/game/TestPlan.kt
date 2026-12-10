package org.anmican.launcher.game

import org.anmican.launcher.game.launch.GameRequest
import org.anmican.launcher.game.launch.JvmMemory
import org.anmican.launcher.game.launch.LaunchPlanBuilder
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.game.launch.RuntimeComponents

internal val testComponents = RuntimeComponents("jre", "driver", org.anmican.launcher.components.vulkan.VulkanSource.SYSTEM)

internal fun testPlan(
    files: ResolvedGameVersion,
    player: GameRequest = GameRequest(files.instanceId, "root", "Player", "00000000-0000-0000-0000-000000000001", testComponents, GameSettingsData()),
    settings: GameSettingsData = player.gameSettings,
    heap: JvmMemory.Heap = JvmMemory.Heap(null, null, 0, null),
    runtime: List<String>? = null,
    extraJvmArgs: List<String> = emptyList(),
    extraGameArgs: List<String> = emptyList(),
    windowSize: org.anmican.launcher.utils.WindowSize = org.anmican.launcher.utils.WindowSize(2176, 1080),
) = LaunchPlanBuilder.build(files, windowSize, player.copy(gameSettings = settings), heap, runtime, extraJvmArgs, extraGameArgs)
