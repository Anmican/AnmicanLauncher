package org.anmican.launcher.jre

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class JvmLaunchRequestTest {
    @Test fun probeAndGameUseTheSameWritableDirectoryDefault() {
        val tmp = Path.of("cache", "unused", "..", "jvm tmp")
        val expected = "-Djava.io.tmpdir=" + Path.of("cache", "jvm tmp").toAbsolutePath()
        for (args in listOf(listOf("-version"), listOf("-Djava.io.tmpdir=custom", "Main", "--demo"))) {
            val request = JvmLaunchRequest(Path.of("."), tmp, listOf("java") + args, 1L)
            assertEquals(listOf("java", expected) + args, request.launchArguments().toList())
        }
    }
}
