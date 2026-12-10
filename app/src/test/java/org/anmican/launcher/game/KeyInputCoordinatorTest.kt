package org.anmican.launcher.game

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyInputCoordinatorTest {
    @Test fun usesIdempotentSourceSetsAcrossMultipleHolds() {
        val log = mutableListOf<Pair<String, Int>>()
        val coordinator = KeyInputCoordinator(
            onKeyDown = { log += "down" to it },
            onKeyUp = { log += "up" to it },
        )

        // Repeated down from same source is idempotent
        coordinator.setKey(51, pressed = true, sourceId = "joy")
        coordinator.setKey(51, pressed = true, sourceId = "joy")
        // Second source presses same key: must not send duplicate DOWN
        coordinator.setKey(51, pressed = true, sourceId = "btn")
        assertEquals(listOf("down" to 51), log)

        // First source releases: key stays held because "btn" still holds it
        coordinator.setKey(51, pressed = false, sourceId = "joy")
        assertEquals(listOf("down" to 51), log)

        // Second source releases: now UP is emitted
        coordinator.setKey(51, pressed = false, sourceId = "btn")
        assertEquals(listOf("down" to 51, "up" to 51), log)
    }

    @Test fun tapKeyOnlyFiresWhenNotHeldAndReleaseAllClearsHeldKeys() {
        val log = mutableListOf<Pair<String, Int>>()
        val coordinator = KeyInputCoordinator(
            onKeyDown = { log += "down" to it },
            onKeyUp = { log += "up" to it },
        )

        coordinator.tapKey(62)
        assertEquals(listOf("down" to 62, "up" to 62), log)
        log.clear()

        coordinator.setKey(62, pressed = true, sourceId = "btn1")
        // Tap while held does not disturb continuous hold
        coordinator.tapKey(62)
        assertEquals(listOf("down" to 62), log)

        coordinator.setKey(59, pressed = true, sourceId = "btn2")
        coordinator.releaseAll()
        assertEquals(setOf("down" to 62, "down" to 59, "up" to 62, "up" to 59), log.toSet())
    }
}
