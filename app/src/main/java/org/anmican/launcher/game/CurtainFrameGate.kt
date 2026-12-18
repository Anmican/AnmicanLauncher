/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

/** Used on the Activity thread. An invalidated copy still occupies the sole slot until it returns. */
internal class CurtainFrameGate(private val sessionId: String) {
    internal class Copy(val sessionId: String, val surfaceGeneration: Long, val epoch: Long)

    private var epoch = 0L
    private var foreground = false
    private var stopped = false
    private var pending: Copy? = null
    val hasPending get() = pending != null

    fun resume() {
        foreground = true
    }

    fun pause() {
        foreground = false
        epoch++
    }

    fun stop() {
        stopped = true
        pause()
    }

    fun begin(surfaceGeneration: Long): Copy? {
        if (stopped || !foreground || pending != null) return null
        return Copy(sessionId, surfaceGeneration, epoch).also { pending = it }
    }

    fun complete(copy: Copy, currentSession: String, surfaceGeneration: Long?, readable: Boolean): Boolean {
        if (pending !== copy) return false
        pending = null
        return readable && !stopped && foreground && copy.epoch == epoch &&
            copy.sessionId == currentSession && copy.surfaceGeneration == surfaceGeneration
    }
}

/** Reject only an almost-black uniform clear. Dark frames with any visible variation qualify. */
internal fun isGameFrameContent(pixels: IntArray): Boolean {
    val first = pixels.firstOrNull()?.and(0xFFFFFF) ?: return false
    val nearBlack = (first shr 16) <= 8 && ((first shr 8) and 0xFF) <= 8 && (first and 0xFF) <= 8
    return !nearBlack || pixels.any { (it and 0xFFFFFF) != first }
}
