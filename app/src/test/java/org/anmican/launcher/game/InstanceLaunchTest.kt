package org.anmican.launcher.game

import org.anmican.launcher.version.renameFixture

import org.anmican.launcher.version.createEmpty

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.game.launch.LaunchPlan
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.version.InstanceManager
import org.anmican.launcher.version.files.VersionFileResolver
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstanceLaunchTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()
    private val json get() = javaClass.getResource("/version/26.3.json")!!.readText()

    private fun install(root: Path, name: String): VersionJson {
        val version = VersionJson.parse(json)
        InstanceManager(root).createEmpty(name).directory
        InstanceManager(root).get(name).save(json)
        VersionFileResolver.classpath(InstanceManager(root).get(name).files()).forEach { file ->
                val path = Path.of(file)
                Files.createDirectories(path.parent)
                if (!Files.exists(path)) Files.createFile(path)
            }
        return version
    }

    private fun launch(root: Path, name: String): LaunchPlan = testPlan(
        ResolvedGameVersion.forInstance(InstanceManager(root).get(name),
            temporary.root.toPath().resolve("private/natives")))

    private fun LaunchPlan.argument(name: String) = gameArgs[gameArgs.indexOf(name) + 1]

    @Test fun defaultAndCustomNamesUseTheirOwnClientAndWorkingDirectory() {
        val root = temporary.newFolder("shared game").toPath()
        for (name in listOf("26.3", "我的 26.3 原版")) {
            install(root, name)
            val plan = launch(root, name)
            assertEquals(root.resolve("versions/$name/$name.jar").toString(), plan.classpath.last())
            assertTrue(plan.classpath.all { Files.isRegularFile(Path.of(it)) })
            assertEquals(root.resolve("versions/$name").toString(), plan.workingDir)
            assertEquals(plan.workingDir, plan.argument("--gameDir"))
            assertEquals(name, plan.argument("--version"))
            assertEquals(name, plan.instanceId)
            assertEquals(root.resolve("assets").toString(), plan.argument("--assetsDir"))
            assertFalse(plan.argv().any { it.contains("\${") })
        }
    }

    @Test fun renameKeepsMinecraftMetadataAndSharedDependenciesButUsesRenamedClient() {
        val root = temporary.newFolder("rename").toPath()
        install(root, "26.3")
        val before = launch(root, "26.3")
        val options = root.resolve("versions/26.3/options.txt")
        Files.write(options, "lang:en_us\n".toByteArray())
        InstanceManager(root).renameFixture("26.3", "独立存档")
        val after = launch(root, "独立存档")
        assertEquals("26.3", InstanceManager(root).get("独立存档").requireVersion().id)
        assertTrue(after.classpath.all { Files.isRegularFile(Path.of(it)) })
        assertEquals(before.classpath.dropLast(1), after.classpath.dropLast(1))
        assertEquals(before.argument("--assetsDir"), after.argument("--assetsDir"))
        assertEquals(root.resolve("versions/独立存档/独立存档.jar").toString(), after.classpath.last())
        assertEquals("独立存档", after.argument("--version"))
        assertEquals("lang:en_us\n", String(Files.readAllBytes(root.resolve("versions/独立存档/options.txt"))))
        assertFalse(Files.exists(root.resolve("versions/26.3")))
    }

    @Test fun twoInstancesShareAssetsAndLibrariesWithoutUsingEachOthersClientOrData() {
        val root = temporary.newFolder("two instances").toPath()
        for (name in listOf("生存", "创造")) install(root, name)
        val survival = launch(root, "生存")
        val creative = launch(root, "创造")
        assertEquals(survival.classpath.dropLast(1), creative.classpath.dropLast(1))
        assertEquals(survival.argument("--assetsDir"), creative.argument("--assetsDir"))
        assertTrue(survival.workingDir != creative.workingDir)
        assertTrue(survival.classpath.last() != creative.classpath.last())
        val survivalClient = Path.of(survival.classpath.last())
        Files.delete(survivalClient)
        assertFalse(Files.isRegularFile(survivalClient))
        assertTrue(creative.classpath.all { Files.isRegularFile(Path.of(it)) })
    }

    @Test fun androidArgumentsDisableNumaAfterTheOfficialZgcDefaults() {
        val root = temporary.newFolder("android").toPath()
        install(root, "26.3")
        val request = ResolvedGameVersion.forInstance(InstanceManager(root).get("26.3"), temporary.root.toPath())
        val nativesJavaDir = root.resolve("natives/java").toString()
        val plan = testPlan(request,
            runtime = listOf("-XX:-UseNUMA", "-Dorg.lwjgl.system.SharedLibraryExtractPath=$nativesJavaDir"),
        )
        assertTrue("-XX:+UseZGC" in plan.jvmArgs)
        assertEquals("-XX:-UseNUMA", plan.jvmArgs.last { it.contains("UseNUMA") })
        assertTrue(plan.jvmArgs.indexOf("-XX:-UseNUMA") > plan.jvmArgs.indexOf("-XX:+UseZGC"))
        assertTrue("-Dorg.lwjgl.system.SharedLibraryExtractPath=$nativesJavaDir" in plan.jvmArgs)
    }

    @Test fun measuredWindowSizeReplacesTheOfficialResolutionArguments() {
        val root = temporary.newFolder("window size").toPath()
        install(root, "26.3")
        val windowSize = org.anmican.launcher.utils.WindowSize(2311, 1081)
        val request = ResolvedGameVersion.forInstance(
            InstanceManager(root).get("26.3"), root.resolve("natives"),
        )
        val plan = testPlan(request, windowSize = windowSize, extraGameArgs = listOf(
            "--width=1", "--height", "2", "--graphicsBackend=opengl", "--demo",
        ))
        assertFalse(plan.gameArgs.any { it.startsWith("--width=") || it.startsWith("--graphicsBackend=") })
        assertEquals("vulkan", plan.argument("--graphicsBackend"))
        assertTrue("--demo" in plan.gameArgs)

        assertEquals(1, plan.gameArgs.count { it == "--width" })
        assertEquals(1, plan.gameArgs.count { it == "--height" })
        assertEquals("2311", plan.argument("--width"))
        assertEquals("1081", plan.argument("--height"))
        assertEquals("vulkan", plan.argument("--graphicsBackend"))
    }
}
