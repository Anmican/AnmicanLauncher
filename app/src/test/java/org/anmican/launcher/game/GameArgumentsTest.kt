package org.anmican.launcher.game

import org.anmican.launcher.game.launch.GameArguments
import org.junit.Test
import org.junit.Assert.assertEquals

class GameArgumentsTest {
    @Test fun replacesBackendFromVersionOrUserArgumentsWithoutTouchingOtherOptions() {
        val input = listOf("--username", "Player", "--graphicsBackend", "opengl",
            "--width", "1280", "--graphicsBackend=default")
        val expected = listOf("--username", "Player", "--width", "1280", "--graphicsBackend", "vulkan")
        assertEquals(expected, GameArguments.withVulkan(input))
        assertEquals(expected, GameArguments.withVulkan(expected))
    }

    @Test fun repairsMissingBackendValueWithoutConsumingFollowingFlag() {
        assertEquals(listOf("--width", "1280", "--graphicsBackend", "vulkan"),
            GameArguments.withVulkan(listOf("--graphicsBackend", "--width", "1280", "--graphicsBackend")))
    }
}
