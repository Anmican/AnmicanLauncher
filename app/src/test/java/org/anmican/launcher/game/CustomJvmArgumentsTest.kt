package org.anmican.launcher.game

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.game.launch.GameRequest
import org.anmican.launcher.game.launch.JvmArguments
import org.anmican.launcher.game.launch.JvmMemory
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext
import org.junit.Test

class CustomJvmArgumentsTest : StringResourceTest() {

    private fun resolved26_3(): ResolvedGameVersion {
        val version = VersionJson.parse(javaClass.getResource("/version/26.3.json")!!.readText())
        return ResolvedGameVersion(
            version = version,
            profile = VersionRuleContext.ANDROID_ARM64,
            gameDir = "shared/versions/26.3",
            assetsDir = "shared/assets",
            nativesDir = "private/natives",
            classpath = listOf("client.jar"),
            instanceId = "26.3",
        )
    }

    @Test
    fun laterPropertiesOverrideEarlierSourcesByExactName() {
        val args = testPlan(
            resolved26_3(),
            runtime = listOf("-Djna.tmpdir=android", "-Djna.boot.library.path=bundled", "-Dflag=on"),
            extraJvmArgs = listOf(
                "-Djna.boot.library.path.extra=keep", "-Djna.boot.library.path=custom",
                "-Dflag", "-Djna.boot.library.path=last=value",
            ),
        ).jvmArgs
        assertEquals("last=value", JvmArguments.property(args, "jna.boot.library.path"))
        assertEquals("", JvmArguments.property(args, "flag"))
        assertEquals(null, JvmArguments.property(args, "jna.boot.library"))
        assertEquals(
            listOf("-Djna.tmpdir=android", "-Djna.boot.library.path.extra=keep", "-Dflag",
                "-Djna.boot.library.path=last=value"),
            args.filter { it.startsWith("-Djna.") || it.startsWith("-Dflag") },
        )
    }

    @Test
    fun repeatableOptionsAndTheirOperandsKeepTheirOrder() {
        val options = listOf(
            "--add-opens", "java.base/java.lang=ALL-UNNAMED", "-javaagent:first.jar",
            "--add-opens", "java.base/java.io=ALL-UNNAMED", "-javaagent:second.jar",
        )
        val args = testPlan(
            resolved26_3(),
            runtime = options.take(3),
            extraJvmArgs = options.drop(3),
        ).jvmArgs
        assertTrue(args.windowed(options.size).contains(options))
    }

    @Test
    fun parseCustomArgsHandlesBlankWhitespaceNewlinesQuotesAndEscapes() {
        assertEquals(emptyList(), JvmArguments.parseCustomArgs(null))
        assertEquals(emptyList(), JvmArguments.parseCustomArgs("   \n\t  "))
        assertEquals(
            listOf(
                "-Djdk.lang.Process.launchMechanism=FORK",
                "-XX:+UnlockExperimentalVMOptions",
                "-Dpath=/sdcard/My Dir",
                "-Dsingle=a b",
                "-Descaped=one\"two\\three four",
            ),
            JvmArguments.parseCustomArgs(
                """
                -Djdk.lang.Process.launchMechanism=FORK
                  -XX:+UnlockExperimentalVMOptions
                  -Dpath="/sdcard/My Dir"
                  '-Dsingle=a b'
                  -Descaped="one\"two\\three"\ four
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun parseCustomArgsRejectsUnclosedQuotesAndNul() {
        assertFailsWith<IllegalArgumentException> {
            JvmArguments.parseCustomArgs("-Dfoo=\"unclosed")
        }
        assertFailsWith<IllegalArgumentException> {
            JvmArguments.parseCustomArgs("-Dfoo='unclosed")
        }
        assertFailsWith<IllegalArgumentException> {
            JvmArguments.parseCustomArgs("-Dfoo=bar\u0000baz")
        }
    }

    @Test
    fun requestCustomJvmArgsAreAppendedAfterAndroidRuntimeAndStripHeapFlags() {
        val request = GameRequest(
            instanceId = "26.3",
            gameRoot = "root",
            playerName = "Player",
            playerUuid = "00000000-0000-0000-0000-000000000001",
            components = testComponents,
            gameSettings = GameSettingsData(garbageCollector = GarbageCollector.G1GC),
            customJvmArgs = listOf(
                "-Djdk.lang.Process.launchMechanism=FORK",
                "-Xms4G",
                "-Xmx8G",
                "-XX:MaxHeapSize=8G",
                "-XX:+UseParallelGC",
            ),
        )
        val runtime = listOf("-Dorg.lwjgl.system.SharedLibraryExtractPath=natives/java")
        val plan = testPlan(
            resolved26_3(),
            player = request,
            heap = JvmMemory.Heap(3072, 5632, 300, null),
            runtime = runtime,
        )

        assertTrue("-Djdk.lang.Process.launchMechanism=FORK" in plan.jvmArgs)
        assertTrue(
            plan.jvmArgs.indexOf("-Djdk.lang.Process.launchMechanism=FORK") >
                plan.jvmArgs.indexOf("-Dorg.lwjgl.system.SharedLibraryExtractPath=natives/java"),
        )
        assertFalse("-Xms4G" in plan.jvmArgs)
        assertFalse("-Xmx8G" in plan.jvmArgs)
        assertFalse("-XX:MaxHeapSize=8G" in plan.jvmArgs)
        assertTrue("-Xmx3072M" in plan.jvmArgs)
        assertFalse("-XX:+UseParallelGC" in plan.jvmArgs)
        assertTrue("-XX:+UseG1GC" in plan.jvmArgs)
    }

    @Test
    fun customGcFlagsSurviveWhenVersionGcPolicyIsSelected() {
        val request = GameRequest(
            instanceId = "26.3",
            gameRoot = "root",
            playerName = "Player",
            playerUuid = "00000000-0000-0000-0000-000000000001",
            components = testComponents,
            gameSettings = GameSettingsData(garbageCollector = GarbageCollector.VERSION),
            customJvmArgs = listOf("-XX:+UseParallelGC", "-Dfoo=bar"),
        )
        val plan = testPlan(
            resolved26_3(),
            player = request,
            heap = JvmMemory.Heap(3072, 5632, 300, null),
        )
        assertTrue("-XX:+UseParallelGC" in plan.jvmArgs)
        assertTrue("-Dfoo=bar" in plan.jvmArgs)
    }
}
