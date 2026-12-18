/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameSessionOutcomeTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun consumesBySessionIdAndRemovesFile() {
        val file = temporary.root.toPath().resolve("outcome.json")
        val store = FileGameSessionOutcomeStore(file)
        val outcome = GameSessionOutcome("s-1", 100, GameExitKind.NORMAL, exitCode = 0)
        store.write(outcome)

        assertNull(store.consume(sessionId = "s-other", pid = 100))
        assertEquals(outcome, store.consume(sessionId = "s-1", pid = 999))
        assertFalse(Files.exists(file))
        assertNull(store.consume(sessionId = "s-1", pid = 100))
    }

    @Test
    fun consumesByPidWhenSessionIdUnknownAfterColdRestart() {
        val file = temporary.root.toPath().resolve("outcome.json")
        val store = FileGameSessionOutcomeStore(file)
        val outcome = GameSessionOutcome("s-2", 200, GameExitKind.NON_ZERO_EXIT, exitCode = 2)
        store.write(outcome)

        assertNull(store.consume(sessionId = null, pid = 201))
        assertEquals(outcome, store.consume(sessionId = null, pid = 200))
        assertFalse(Files.exists(file))
    }

    @Test
    fun clearOnlyRemovesMatchingOutcomeOrWhenUnscoped() {
        val file = temporary.root.toPath().resolve("outcome.json")
        val store = FileGameSessionOutcomeStore(file)
        val outcome = GameSessionOutcome("s-3", 300, GameExitKind.LAUNCH_ERROR, detail = "boom")
        store.write(outcome)

        store.clear(sessionId = "other", pid = 300)
        assertEquals(outcome, store.consume(sessionId = "s-3", pid = 300))

        store.write(outcome)
        store.clear(sessionId = null, pid = null)
        assertFalse(Files.exists(file))
    }
}
