/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import android.os.Process
import android.util.Log
import java.nio.file.Files
import java.nio.file.Path
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.game.launch.GameRequest
import org.anmican.launcher.game.launch.JvmArguments
import org.anmican.launcher.game.launch.JvmMemory
import org.anmican.launcher.game.launch.LaunchPlan
import org.anmican.launcher.game.launch.LaunchPlanBuilder
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.game.utils.NativeLibraries
import org.anmican.launcher.jre.JreImage
import org.anmican.launcher.jre.JvmLaunchRequest
import org.anmican.launcher.jre.JvmLauncher
import org.anmican.launcher.utils.DeviceMemory
import org.anmican.launcher.utils.WindowSize
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.GameOptions
import org.anmican.launcher.version.files.VersionFiles
import org.anmican.vulkan.VulkanDriver

/** 一次游戏会话的生命周期：从组件准备、JVM 运行到 Activity 销毁的清理都由它持有。 */
internal class GameSession(
    private val context: Context,
    request: GameRequest,
) {
    val gameSettings = request.gameSettings
    private val sessionId = request.sessionId
    val screenProbe = if (request.gameBridgeEnabled) ScreenProbe() else null

    private val outcomeStore by lazy { FileGameSessionOutcomeStore(gameSessionOutcomeFile(context)) }
    private val outcomeLock = Any()
    private var cancelledByUser = false
    private var fatalRecorded = false
    private var accessToken: String? = null
    private lateinit var versionFiles: VersionFiles
    private lateinit var instance: GameInstance
    private lateinit var jre: JreImage
    private lateinit var vulkanDriver: VulkanDriver
    private lateinit var nativeRuntime: GameNativeRuntime
    private lateinit var natives: RuntimeNativePackages.Selection

    fun installCrashHandler(token: String?) {
        if (sessionId.isEmpty()) return
        accessToken = token
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                synchronized(outcomeLock) {
                    if (!cancelledByUser && !fatalRecorded) {
                        fatalRecorded = true
                        writeOutcome(GameExitKind.JAVA_CRASH, detail = describeGameException(error, accessToken))
                    }
                }
            } catch (_: Throwable) {
                // Crash reporting must leave Android's handler in control even under memory pressure.
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
        publishGameSession(context, sessionId)
    }

    /** SDL loads its libraries on the Activity thread before creating the surface. */
    fun prepareLaunch(request: GameRequest) {
        if (::nativeRuntime.isInitialized) return
        val app = context.applicationContext as AnmicanApplication
        try {
            val root = Path.of(request.gameRoot)
            require(GameInstance.validateName(request.instanceId) == null)
            instance = GameInstance(root, request.instanceId, root.resolve("versions").resolve(request.instanceId))
            versionFiles = instance.files()
            val components = request.components
            val packages = context.runtimeNativePackages()
            startupTrace(sessionId, "Native verification started")
            try {
                natives = packages.loadSelected(components.nativePackageIds)
                natives.all.forEach(packages::verifyForLaunch)
            } finally {
                startupTrace(sessionId, "Native verification finished")
            }
            jre = app.jreStorage.image(components.jreId)
            vulkanDriver = components.vulkanDriverPath?.let { VulkanDriver.Custom(it) } ?: VulkanDriver.System
            nativeRuntime = GameNativeRuntime.initialize(context, (jre.libraryDirectories + natives.directories))
        } catch (error: Throwable) {
            recordOutcome(
                GameExitKind.LAUNCH_ERROR,
                detail = describeGameException(error, accessToken),
            )
            throw error
        }
    }

    fun run(buildPlan: () -> LaunchPlan) {
        try {
            runGame(buildPlan())
        } catch (error: Exception) {
            val detail = describeGameException(error, accessToken)
            Log.e(TAG, "${context.getString(R.string.launch_failed)}\n$detail")
            recordOutcome(GameExitKind.LAUNCH_ERROR, detail = detail)
        }
    }

    private fun runGame(plan: LaunchPlan) {
        Log.i(TAG, context.getString(R.string.game_version_main_class, plan.instanceId, plan.mainClass) +
            context.getString(R.string.launch_argument_counts, plan.jvmArgs.size, plan.gameArgs.size, plan.classpath.size))
        val tmpDir = Files.createDirectories(context.cacheDir.toPath().resolve("jvm-tmp"))
        val driverName = (vulkanDriver as? VulkanDriver.Custom)?.path ?: context.getString(R.string.system)

        try {
            nativeRuntime.installVulkanDriver(context, vulkanDriver)
        } catch (error: Exception) {
            val detail = buildString {
                append(redactExitDetail(context.getString(R.string.driver_binding_failed, driverName), accessToken))
                append('\n').append(describeGameException(error, accessToken))
            }
            Log.e(TAG, "${context.getString(R.string.jvm_startup_failed)}\n$detail")
            recordOutcome(GameExitKind.LAUNCH_ERROR, detail = detail)
            return
        }
        Log.i(TAG, context.getString(R.string.vulkan_loaded_driver, driverName))

        val arguments = plan.argv()
        Log.i(TAG, context.getString(R.string.launch_arguments_main_class, arguments.size, plan.mainClass))
        Log.i(TAG, context.getString(R.string.graphics_backend))
        plan.jvmArgs.filter {
            it.startsWith("-Dorg.lwjgl.") || it.startsWith("-Djna.") ||
                it.startsWith("-Xms") || it.startsWith("-Xmx") ||
                (it.startsWith("-XX:+Use") && it.endsWith("GC")) || JvmArguments.isAlwaysPreTouch(it)
        }.forEach { Log.i(TAG, "[launch] $it") }

        val exitCode = JvmLauncher.launch(jre, JvmLaunchRequest(
            workingDirectory = Path.of(plan.workingDir),
            temporaryDirectory = tmpDir,
            argv = arguments,
            linkerNamespace = nativeRuntime.linkerNamespace.handle,
        ))
        if (exitCode == 0) {
            Log.i(TAG, context.getString(R.string.game_normal_exit))
            recordOutcome(GameExitKind.NORMAL, exitCode = 0)
        } else {
            Log.e(TAG, context.getString(R.string.game_abnormal_exit, exitCode))
            recordOutcome(GameExitKind.NON_ZERO_EXIT, exitCode = exitCode)
        }
    }

    fun buildLaunchPlan(request: GameRequest, windowSize: WindowSize): LaunchPlan {
        val extractionDirectory = Files.createDirectories(context.cacheDir.toPath().resolve("game-natives"))
        val files = ResolvedGameVersion.forInstance(instance, extractionDirectory, versionFiles)
        files.requireClasspathFiles()
        val heap = JvmMemory.resolve(gameSettings.memory, DeviceMemory.readRam(context)) {
            DeviceMemory.readSwapFreeMb()
        }
        val runtime = JvmArguments.forAndroid(
            natives,
            extractionDirectory,
            NativeLibraries.directPath(context, "libanmican_sdl_input.so"),
        )
        val agent = screenProbe?.prepare(context, jre, nativeRuntime)
        val plan = LaunchPlanBuilder(files)
            .runtime(if (agent == null) runtime else runtime + agent)
            .build(windowSize, request, heap)
        plan.notes.filter { it.contains(context.getString(R.string.unresolved_argument_prefix)) }.forEach { Log.w(TAG, "[plan] $it") }
        return plan
    }

    val instanceSettings get() = instance.settings

    fun readHudOptions(): GameOptions.HudOptions =
        if (::instance.isInitialized) GameOptions.readHudOptions(instance.directory)
        else GameOptions.HudOptions()

    fun readActionKeyBindings(): GameOptions.ActionKeyBindings =
        if (::instance.isInitialized) GameOptions.readActionKeyBindings(instance.directory)
        else GameOptions.ActionKeyBindings()

    fun cancelStartup() = recordOutcome(GameExitKind.USER_CANCELLED)

    private fun recordOutcome(kind: GameExitKind, exitCode: Int? = null, detail: String? = null) = synchronized(outcomeLock) {
        if (sessionId.isEmpty() || cancelledByUser || fatalRecorded) return@synchronized
        if (kind == GameExitKind.USER_CANCELLED) cancelledByUser = true
        writeOutcome(kind, exitCode, detail?.let { redactExitDetail(it, accessToken) })
    }

    private fun writeOutcome(kind: GameExitKind, exitCode: Int? = null, detail: String? = null) {
        outcomeStore.write(
            GameSessionOutcome(
                sessionId = sessionId,
                pid = Process.myPid(),
                kind = kind,
                exitCode = exitCode,
                detail = detail,
                recordedAtEpochMs = System.currentTimeMillis(),
            )
        )
    }

    private companion object {
        const val TAG = "AnmicanLauncher/Game"
    }
}
