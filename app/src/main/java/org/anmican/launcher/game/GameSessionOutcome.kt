/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.anmican.launcher.utils.writeAtomically

@Serializable
internal enum class GameExitKind {
    NORMAL,
    USER_CANCELLED,
    NON_ZERO_EXIT,
    LAUNCH_ERROR,
}

@Serializable
internal data class GameSessionOutcome(
    val sessionId: String,
    val pid: Int,
    val kind: GameExitKind,
    val exitCode: Int? = null,
    val detail: String? = null,
)

internal interface GameSessionOutcomeStore {
    fun write(outcome: GameSessionOutcome)
    fun consume(sessionId: String?, pid: Int?): GameSessionOutcome?
    fun clear(sessionId: String?, pid: Int?)
}

internal class FileGameSessionOutcomeStore(private val file: Path) : GameSessionOutcomeStore {
    private val json = Json { ignoreUnknownKeys = true }

    override fun write(outcome: GameSessionOutcome) {
        try {
            val bytes = json.encodeToString(GameSessionOutcome.serializer(), outcome).encodeToByteArray()
            file.writeAtomically(bytes)
        } catch (_: Exception) {
        }
    }

    override fun consume(sessionId: String?, pid: Int?): GameSessionOutcome? = runCatching {
        val outcome = readLocked() ?: return@runCatching null
        if (!matches(outcome, sessionId, pid)) return@runCatching null
        Files.deleteIfExists(file)
        outcome
    }.getOrNull()

    override fun clear(sessionId: String?, pid: Int?) {
        try {
            if (sessionId == null && pid == null) {
                Files.deleteIfExists(file)
                return
            }
            val outcome = readLocked() ?: return
            if (matches(outcome, sessionId, pid)) {
                Files.deleteIfExists(file)
            }
        } catch (_: Exception) {
        }
    }

    private fun readLocked(): GameSessionOutcome? {
        if (!Files.isRegularFile(file)) return null
        val text = Files.readAllBytes(file).decodeToString()
        return json.decodeFromString(GameSessionOutcome.serializer(), text)
    }

    private fun matches(outcome: GameSessionOutcome, sessionId: String?, pid: Int?): Boolean = when {
        sessionId != null -> outcome.sessionId == sessionId
        pid != null -> outcome.pid == pid
        else -> false
    }
}

internal fun gameSessionOutcomeFile(context: Context): Path =
    context.noBackupFilesDir.toPath().resolve("game-session-outcome.json")
