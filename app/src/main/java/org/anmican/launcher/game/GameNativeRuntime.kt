/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import org.anmican.launcher.game.utils.NativeLibraries
import org.anmican.launcher.linkernsbypass.LinkerNamespace
import org.anmican.vulkan.VulkanDriver
import org.anmican.vulkan.VulkanRuntime
import java.nio.file.Path

internal class GameNativeRuntime private constructor(
    val linkerNamespace: LinkerNamespace,
    private val hooksHandle: Long,
) {
    fun setAudioPaused(paused: Boolean) = nativeSetAudioPaused(linkerNamespace.handle, paused)

    fun initializeSdl(context: Context) {
        nativeInitializeSdl(linkerNamespace.handle, NativeLibraries.directPath(context, "libSDL3.so"))
    }

    fun installVulkanDriver(context: Context, driver: VulkanDriver) {
        val loaderHandle = VulkanRuntime.openDriver(context, driver, linkerNamespace)
        nativeEnableVulkanRedirect(hooksHandle, loaderHandle)
    }

    companion object {
        init {
            System.loadLibrary("anmican_game")
        }

        @JvmStatic
        external fun loadBridge(namespace: Long, path: String)

        @JvmStatic
        external fun readScreen(): String?

        fun initialize(context: Context, nativeDirectories: List<Path>): GameNativeRuntime {
            val namespace = LinkerNamespace.create(
                "anmican-game",
                LinkerNamespace.Type.REGULAR,
                nativeDirectories.map(Path::toString),
                linkDefaultLibraries = true,
            )
            val hooksHandle = nativeLoadHooks(
                namespace.handle,
                NativeLibraries.directPath(context, "libc++_shared.so"),
                NativeLibraries.directPath(context, "libanmican_game_hooks.so")
            )
            nativeSetBridge(hooksHandle, NativeBridge.root(context).toString() + "/", NativeBridge.apkRoot(context))
            return GameNativeRuntime(namespace, hooksHandle)
        }

        @JvmStatic
        private external fun nativeLoadHooks(
            namespace: Long,
            cxxPath: String,
            hooksPath: String
        ): Long

        @JvmStatic
        private external fun nativeSetBridge(hooks: Long, directory: String, apkDirectory: String)

        @JvmStatic
        private external fun nativeSetAudioPaused(namespace: Long, paused: Boolean): Boolean

        @JvmStatic
        private external fun nativeInitializeSdl(namespace: Long, path: String)

        @JvmStatic
        private external fun nativeEnableVulkanRedirect(hooksHandle: Long, loaderHandle: Long)
    }
}
