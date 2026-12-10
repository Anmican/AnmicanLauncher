/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

/**
 * Coordinates held key states across multiple independent sources (e.g. joystick, virtual buttons)
 * using idempotent source-tagged sets rather than reference counting.
 */
internal class KeyInputCoordinator(
    private val onKeyDown: (Int) -> Unit,
    private val onKeyUp: (Int) -> Unit,
) {
    private val activeSources = HashMap<Int, MutableSet<String>>()

    @Synchronized
    fun setKey(keyCode: Int, pressed: Boolean, sourceId: String) {
        if (pressed) {
            val sources = activeSources.getOrPut(keyCode) { LinkedHashSet() }
            val wasEmpty = sources.isEmpty()
            sources.add(sourceId)
            if (wasEmpty) {
                onKeyDown(keyCode)
            }
        } else {
            val sources = activeSources[keyCode] ?: return
            if (!sources.remove(sourceId)) return
            if (sources.isEmpty()) {
                activeSources.remove(keyCode)
                onKeyUp(keyCode)
            }
        }
    }

    @Synchronized
    fun tapKey(keyCode: Int) {
        if (!activeSources[keyCode].isNullOrEmpty()) return
        onKeyDown(keyCode)
        onKeyUp(keyCode)
    }

    @Synchronized
    fun releaseSource(sourceId: String) {
        val toRelease = mutableListOf<Int>()
        val iter = activeSources.entries.iterator()
        while (iter.hasNext()) {
            val (keyCode, sources) = iter.next()
            if (sources.remove(sourceId) && sources.isEmpty()) {
                iter.remove()
                toRelease += keyCode
            }
        }
        toRelease.forEach { onKeyUp(it) }
    }

    @Synchronized
    fun releaseAll() {
        if (activeSources.isEmpty()) return
        val keys = activeSources.keys.toList()
        activeSources.clear()
        keys.forEach { onKeyUp(it) }
    }
}
