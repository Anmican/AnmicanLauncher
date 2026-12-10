/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import org.anmican.launcher.utils.WindowSize

object GameArguments {
    internal fun withWindowSize(arguments: List<String>, size: WindowSize): List<String> =
        withoutOptions(arguments, "--width", "--height") +
                listOf("--width", size.width.toString(), "--height", size.height.toString())

    /** Minecraft 26.3's official override takes precedence over options.txt (including migrated options). */
    fun withVulkan(arguments: List<String>): List<String> =
        withoutOptions(arguments, "--graphicsBackend") + listOf("--graphicsBackend", "vulkan")

    private fun withoutOptions(arguments: List<String>, vararg options: String): List<String> =
        buildList {
            var index = 0
            while (index < arguments.size) {
                val argument = arguments[index++]
                val option = argument.substringBefore('=')
                if (option !in options) {
                    add(argument)
                } else if (argument == option && index < arguments.size && !arguments[index].startsWith(
                        "--"
                    )
                ) {
                    index++
                }
            }
        }
}
