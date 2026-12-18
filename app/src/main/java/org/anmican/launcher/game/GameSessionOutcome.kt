/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal enum class GameExitKind {
    NORMAL,
    USER_CANCELLED,
    NON_ZERO_EXIT,
    LAUNCH_ERROR,
    JAVA_CRASH,
}

@Serializable
internal data class GameSessionOutcome(
    val sessionId: String,
    val pid: Int,
    val kind: GameExitKind,
    val exitCode: Int? = null,
    val detail: String? = null,
    val recordedAtEpochMs: Long? = null,
)

internal interface GameSessionOutcomeStore {
    fun write(outcome: GameSessionOutcome)
    fun consume(sessionId: String?, pid: Int?): GameSessionOutcome?
    fun clear(sessionId: String?, pid: Int?)
}

internal class FileGameSessionOutcomeStore(private val file: Path) : GameSessionOutcomeStore {
    private val json = Json { ignoreUnknownKeys = true }
    private val staged = file.resolveSibling("${file.fileName}.pending")

    override fun write(outcome: GameSessionOutcome) {
        try {
            val bounded = outcome.copy(detail = outcome.detail?.take(MAX_EXIT_DETAIL_CHARS))
            val bytes = json.encodeToString(GameSessionOutcome.serializer(), bounded).encodeToByteArray()
            // Only the game process writes, under the session's outcome lock. Reuse one temp name.
            Files.write(staged, bytes)
            Files.move(staged, file, ATOMIC_MOVE, REPLACE_EXISTING)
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
        val bytes = Files.newInputStream(file).use { it.readDiagnosticPrefix(MAX_RECORD_BYTES + 1) }
        if (bytes.size > MAX_RECORD_BYTES) return null
        val text = bytes.decodeToString()
        return json.decodeFromString(GameSessionOutcome.serializer(), text)
    }

    private fun matches(outcome: GameSessionOutcome, sessionId: String?, pid: Int?): Boolean =
        (sessionId != null || pid != null) &&
            (sessionId == null || outcome.sessionId == sessionId) && (pid == null || outcome.pid == pid)

    private companion object {
        // Also covers JSON's six-byte escape for a single control character.
        const val MAX_RECORD_BYTES = MAX_EXIT_DETAIL_CHARS * 6 + 1024
    }
}

internal fun gameSessionOutcomeFile(context: Context): Path =
    context.noBackupFilesDir.toPath().resolve("game-session-outcome.json")
