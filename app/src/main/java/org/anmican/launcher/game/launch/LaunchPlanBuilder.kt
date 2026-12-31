/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.account.ANMICAN_CLIENT_ID
import org.anmican.launcher.utils.WindowSize
import org.anmican.launcher.version.metadata.VersionArgument
import org.anmican.launcher.version.metadata.WindowBackend

internal class LaunchPlanBuilder(private val files: ResolvedGameVersion) {
    private var runtime: List<String> = emptyList()
    private var extraJvmArgs: List<String> = emptyList()
    private var extraGameArgs: List<String> = emptyList()

    fun runtime(args: List<String>?) = apply { runtime = args.orEmpty() }

    fun extraArguments(jvm: List<String>, game: List<String>) = apply {
        extraJvmArgs = jvm
        extraGameArgs = game
    }

    fun build(windowSize: WindowSize, request: GameRequest, heap: JvmMemory.Heap): LaunchPlan {
        require(files.instanceId == request.instanceId)
        val version = files.version
        val mainClass = version.mainClass ?: throw InvalidState(R.string.missing_mainclass_in_version_json)
        val notes = mutableListOf<LaunchNote>()
        val profile = files.profile
        val classpath = files.classpath.joinToString(":")
        val subs = substitutions(files, windowSize, request, classpath)
        val arguments = version.arguments
        fun resolve(args: List<VersionArgument>) =
            version.resolveArguments(args, profile) { notes += LaunchNote.MissingOsVersion(it) }
                .map { substitute(it, subs, notes) }
        val versionJvm = resolve(arguments?.defaultUserJvm.orEmpty() + arguments?.jvm.orEmpty())
        val versionGame = resolve(arguments?.game.orEmpty())

        val jvmArgs = JvmArguments.build(
            versionArgs = versionJvm,
            androidArgs = runtime,
            customArgs = request.customJvmArgs + extraJvmArgs,
            settings = request.gameSettings,
            heap = heap,
            nativesDir = files.nativesDir,
            classpath = classpath,
            modulePath = null,
            addModules = null,
            notes = notes,
        )

        val gameWithWindowSize = GameArguments.withWindowSize(versionGame + extraGameArgs, windowSize)
        val gameArgs = when (request.backend) {
            WindowBackend.SDL -> GameArguments.withVulkan(gameWithWindowSize)
            WindowBackend.GLFW -> gameWithWindowSize
        }

        return LaunchPlan(
            instanceId = files.instanceId,
            mainClass = mainClass,
            jvmArgs = jvmArgs,
            gameArgs = gameArgs,
            classpath = files.classpath,
            workingDir = files.gameDir,
            nativesDir = files.nativesDir,
            notes = notes,
        )
    }

    private fun substitutions(files: ResolvedGameVersion, windowSize: WindowSize, request: GameRequest, classpath: String): Map<String, String> = buildMap {
        val online = request.onlineSession
        put("auth_player_name", request.playerName)
        put("auth_uuid", request.playerUuid)
        put("auth_access_token", online?.accessToken ?: "0")
        put("auth_session", online?.accessToken ?: "0")
        put("auth_xuid", online?.xuid ?: "0")
        put("clientid", if (online == null) "0" else ANMICAN_CLIENT_ID)
        put("user_type", if (online == null) "legacy" else "msa")
        put("version_name", files.instanceId)
        put("version_type", files.version.type ?: "release")
        put("game_directory", files.gameDir)
        put("assets_root", files.assetsDir)
        files.librariesDir?.let {
            put("library_directory", it)
            put("libraries_directory", it)
        }
        files.version.assetIndexName()?.let { put("assets_index_name", it) }
        put("game_assets", files.assetsDir)
        put("resolution_width", windowSize.width.toString())
        put("resolution_height", windowSize.height.toString())
        put("natives_directory", files.nativesDir)
        put("launcher_name", "AnmicanLauncher")
        put("launcher_version", "0.1")
        put("classpath", classpath)
        put("classpath_separator", ":")
    }

    private val PLACEHOLDER = Regex("""\$\{([^}]+)\}""")

    private fun substitute(
        text: String,
        subs: Map<String, String>,
        notes: MutableList<LaunchNote>
    ): String {
        if (!text.contains("\${")) return text
        return PLACEHOLDER.replace(text) { m ->
            val key = m.groupValues[1]
            val v = subs[key]
            if (v == null) {
                val note = LaunchNote.UnresolvedArgument(key)
                if (note !in notes) notes += note
                ""
            } else {
                v
            }
        }
    }
}
