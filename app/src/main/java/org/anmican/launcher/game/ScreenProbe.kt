/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import android.util.Log
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import org.anmican.launcher.BuildConfig
import org.anmican.launcher.game.utils.NativeLibraries
import org.anmican.launcher.jre.JreImage
import org.anmican.launcher.utils.writeAtomically

/** Optional diagnostic inside the game process. Does not drive HUD or input. */
internal class ScreenProbe {
    data class Agent(val jar: Path, val library: Path)
    data class Layer(val name: String, val parents: List<String>)
    data class Screen(val type: Layer, val menuType: String? = null)
    data class State(val inWorld: Boolean, val guiScale: Int, val screen: Screen?, val overlay: Layer?)

    var current: State? = null
        private set

    fun prepare(context: Context, jre: JreImage, runtime: GameNativeRuntime): Agent? {
        if (jre.readRelease()?.modules?.contains("java.instrument") != true ||
            !Files.isRegularFile(jre.home.resolve("lib/libinstrument.so"))
        ) {
            Log.w(TAG, "[probe] Screen probe skipped: runtime lacks java.instrument or libinstrument.so")
            return null
        }
        return try {
            val jar = context.codeCacheDir.toPath().resolve("game-bridge.jar")
            jar.writeAtomically(context.assets.open(BuildConfig.GAME_BRIDGE_ASSET).use { it.readBytes() })
            val library = jar.resolveSibling("libanmican_bridge.so")
            library.writeAtomically(NativeLibraries.bridgeBytes(context))
            if (!library.toFile().setReadOnly()) throw IOException("Cannot protect Game Bridge library")
            GameNativeRuntime.loadBridge(runtime.linkerNamespace.handle, library.toString())
            Agent(jar, library)
        } catch (error: Exception) {
            Log.w(TAG, "[probe] Screen probe unavailable", error)
            null
        }
    }

    fun poll() {
        val raw = GameNativeRuntime.readScreen() ?: return
        current = decode(raw)
        current?.let { Log.i(TAG, "[probe] $it") }
    }

    companion object {
        private const val TAG = "AnmicanScreen"

        internal fun decode(raw: String): State? {
            if (raw.length > 16384 || raw.any { it.isISOControl() }) return null
            val fields = raw.split('|')
            if (fields.size != 4) return null
            val inWorld = fields[0].toBooleanStrictOrNull() ?: return null
            val scale = fields[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
            val screen = fields[2].takeIf { it.isNotEmpty() }?.let {
                val parts = it.split(';')
                if (parts.size > 2 || parts.last().isEmpty()) return null
                Screen(layer(parts.first()) ?: return null, parts.getOrNull(1))
            }
            val overlay = fields[3].takeIf { it.isNotEmpty() }?.let { layer(it) ?: return null }
            return State(inWorld, scale, screen, overlay)
        }

        private fun layer(raw: String): Layer? {
            val names = raw.split(',')
            if (';' in raw || names.any { it.isBlank() }) return null
            return Layer(names.first(), names.drop(1))
        }
    }
}
