package org.anmican.launcher.components.probe

import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProbeCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun persistsPassedAndFailedEntriesAcrossReloads() = runBlocking {
        val file = temporary.newFolder().toPath().resolve("probe-cache.json")
        val cache = ProbeCache(file)
        val payload = buildJsonObject { put("javaVersion", "25") }

        cache.putPassed("jre:bundled:jre25", "fp-1", payload)
        cache.putFailed("vulkan:system", "fp-2", "driver crashed")

        val reloaded = ProbeCache(file)
        val passedState = reloaded.get("jre:bundled:jre25").toProbeState("fp-1")
        assertIs<ProbeState.Ready>(passedState)
        assertEquals(payload, passedState.payload)

        val failedState = reloaded.get("vulkan:system").toProbeState("fp-2")
        assertIs<ProbeState.Failed>(failedState)
        assertEquals("driver crashed", failedState.reason)

        // Fingerprint mismatch becomes Pending; missing file overrides cached entry.
        assertIs<ProbeState.Pending>(reloaded.get("jre:bundled:jre25").toProbeState("fp-new"))
        val missing = reloaded.get("jre:bundled:jre25").toProbeState("fp-1", fileProblem = "gone")
        assertIs<ProbeState.Missing>(missing)
        assertEquals("gone", missing.reason)
    }

    @Test fun retainKeysWithPrefixPrunesOnlyMatchingDomain() = runBlocking {
        val file = temporary.newFolder().toPath().resolve("probe-cache.json")
        val cache = ProbeCache(file)
        val payload = buildJsonObject { put("ok", true) }
        cache.putPassed("jre:keep", "fp", payload)
        cache.putPassed("jre:old", "fp", payload)
        cache.putPassed("vulkan:system", "fp", payload)

        cache.retainKeysWithPrefix("jre:", setOf("jre:keep"))

        assertEquals(setOf("jre:keep", "vulkan:system"), cache.entries.value.keys)
        cache.remove("jre:keep")
        assertNull(cache.get("jre:keep"))
    }
}
