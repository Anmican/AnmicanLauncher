package org.anmican.launcher.version

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.version.files.VersionFileKind
import org.anmican.launcher.version.files.VersionFileResolver
import org.anmican.launcher.version.metadata.OsRule
import org.anmican.launcher.version.metadata.Rule
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext

/** 安装计划是纯计算，断言可以写得很死。 */
class VersionFilesTest : StringResourceTest() {

    private val profile = VersionRuleContext.ANDROID_ARM64

    private fun artifact(path: String) =
        VersionJson.Artifact(path = path, sha1 = "a".repeat(40), size = 10, url = "https://example.invalid/$path")

    private fun lib(name: String, path: String, rules: List<Rule>? = null) =
        VersionJson.Library(name = name, downloads = VersionJson.LibraryDownloads(artifact = artifact(path)), rules = rules)

    @Test
    fun vanillaNativesAreResolvedWithoutInstalledPackages() {
        val vanilla = VersionJson.parse(checkNotNull(javaClass.getResource("/version/26.3.json")).readText())
        val resolved = vanilla.resolveLibraries(profile)
        val natives = resolved.natives
        assertEquals("5.17.0", natives.jna?.version)
        assertEquals(8, natives.lwjgl.size)
        assertTrue(natives.lwjgl.all { it.group == "org.lwjgl" && it.classifier == "natives-linux" })
        assertTrue(natives.lwjgl.none { it.artifact in setOf("lwjgl-sdl", "lwjgl-jemalloc") })
        assertTrue(resolved.classpath.none { ":natives-" in it.name.orEmpty() })
        assertTrue(resolved.classpath.any { it.name == "net.java.dev.jna:jna:5.17.0" })
        assertTrue(resolved.classpath.any { it.name == "org.lwjgl:lwjgl-sdl:3.4.3" })
    }

    @Test
    fun conflictingNativeVersionsFailBeforeLaunch() {
        val version = VersionJson(libraries = listOf(
            VersionJson.Library(name = "org.lwjgl:lwjgl-new:1:natives-linux"),
            VersionJson.Library(name = "org.lwjgl:lwjgl-new:2:natives-linux"),
        ))
        assertFailsWith<IllegalStateException> { version.nativeRequirements }
    }

    @Test
    fun `只保留规则命中的库，并把 natives 记为待替换`() {
        val version = VersionJson(
            id = "26.3",
            mainClass = "net.minecraft.client.main.Main",
            javaVersion = VersionJson.JavaVersion(25),
            assetIndex = VersionJson.AssetIndexRef(id = "34", sha1 = "b".repeat(40), size = 5, url = "https://example.invalid/34.json"),
            downloads = VersionJson.Downloads(
                client = VersionJson.DownloadRef(sha1 = "c".repeat(40), size = 100, url = "https://example.invalid/client.jar"),
            ),
            logging = VersionJson.Logging(
                client = VersionJson.LoggingClient(
                    file = VersionJson.DownloadRef(sha1 = "d".repeat(40), size = 7, url = "https://example.invalid/log4j.xml"),
                ),
            ),
            libraries = listOf(
                lib("org.joml:joml:1.10.9", "org/joml/joml/1.10.9/joml-1.10.9.jar"),
                lib("test:linux-helper:1", "test/linux-helper.jar",
                    rules = listOf(Rule(action = "allow", os = OsRule(name = "linux")))),
                lib(
                    "org.lwjgl:lwjgl:3.4.3:natives-linux",
                    "org/lwjgl/lwjgl/3.4.3/lwjgl-3.4.3-natives-linux.jar",
                    rules = listOf(Rule(action = "allow", os = OsRule(name = "linux"))),
                ),
                lib(
                    "com.example:win-only:1.0",
                    "com/example/win-only/1.0/win-only-1.0.jar",
                    rules = listOf(Rule(action = "allow", os = OsRule(name = "windows"))),
                ),
                lib("test:common-helper:1", "test/common-helper.jar"),
            ),
        )

        val logs = mutableListOf<String>()
        val plan = VersionFileResolver.plan(version, Path.of("versions/26.3/26.3.jar"), profile, includeAssets = false, onLog = logs::add)

        assertEquals(5, plan.targets.size)
        assertEquals(1, plan.byKind(VersionFileKind.CLIENT_JAR).size)
        assertEquals(
            listOf(
                Path.of("libraries/org/joml/joml/1.10.9/joml-1.10.9.jar"),
                Path.of("libraries/test/linux-helper.jar"),
                Path.of("libraries/test/common-helper.jar"),
            ),
            plan.byKind(VersionFileKind.LIBRARY).map { it.destination },
        )
        assertEquals(Path.of("versions/26.3/26.3.jar"), plan.byKind(VersionFileKind.CLIENT_JAR)[0].destination)
        assertEquals(1, logs.filter { it.startsWith("[native]") }.size)
        assertTrue(logs.filter { it.startsWith("[native]") }[0].contains("natives-linux"))
        assertTrue(logs.filter { it.startsWith("[skip]") }.any { it.contains("win-only") })
        // logging 配置无条件加入
        assertEquals(1, plan.byKind(VersionFileKind.LOGGING_CONFIG).size)
    }

    @Test
    fun `开启 assets 后 asset index 进入计划，关闭时记为跳过`() {
        val version = VersionJson(
            id = "26.3",
            assetIndex = VersionJson.AssetIndexRef(
                id = "34", sha1 = "b".repeat(40), size = 5,
                url = "https://example.invalid/34.json",
            ),
            libraries = emptyList(),
        )

        val logs = mutableListOf<String>()
        val off = VersionFileResolver.plan(version, Path.of("versions/26.3/26.3.jar"), profile, includeAssets = false, onLog = logs::add)
        assertTrue(off.targets.isEmpty())
        assertTrue(logs.filter { it.startsWith("[skip]") }.any { it.contains("assetIndex") || it.contains("assets/indexes") })

        val on = VersionFileResolver.plan(version, Path.of("versions/26.3/26.3.jar"), profile, includeAssets = true)
        assertEquals(1, on.byKind(VersionFileKind.ASSET_INDEX).size)
        assertEquals(Path.of("assets/indexes/${"b".repeat(40)}.json"), on.byKind(VersionFileKind.ASSET_INDEX)[0].destination)
    }

    @Test
    fun `规则不匹配的 natives 记为跳过，而不是待替换`() {
        val version = VersionJson(
            id = "26.3",
            libraries = listOf(
                lib(
                    "org.lwjgl:lwjgl:3.4.3:natives-macos",
                    "org/lwjgl/lwjgl/3.4.3/lwjgl-3.4.3-natives-macos.jar",
                    rules = listOf(Rule(action = "allow", os = OsRule(name = "osx"))),
                ),
                lib(
                    "org.lwjgl:lwjgl:3.4.3:natives-linux",
                    "org/lwjgl/lwjgl/3.4.3/lwjgl-3.4.3-natives-linux.jar",
                    rules = listOf(Rule(action = "allow", os = OsRule(name = "linux"))),
                ),
            ),
        )

        val logs = mutableListOf<String>()
        val plan = VersionFileResolver.plan(version, Path.of("versions/26.3/26.3.jar"), profile, onLog = logs::add)

        // linux 的那个是"画像需要但我们没有 Android 版" → 待替换
        assertEquals(1, logs.count { it.startsWith("[native]") && it.contains("natives-linux") })
        // macos 的那个规则就不命中 → 只是跳过
        assertTrue(logs.filter { it.startsWith("[skip]") }.any { it.contains("natives-macos") })
    }

    @Test
    fun `平台专属 classifier 的普通 jar 也标记为待替换`() {
        // version json 里 os.arch 完全没用到，所以 linux-aarch_64 与 linux-x86_64 会同时命中 linux 规则
        val version = VersionJson(
            id = "26.3",
            libraries = listOf(
                lib(
                    "io.netty:netty-transport-native-epoll:4.2.16.Final:linux-aarch_64",
                    "io/netty/netty-transport-native-epoll/4.2.16.Final/netty-transport-native-epoll-4.2.16.Final-linux-aarch_64.jar",
                    rules = listOf(Rule(action = "allow", os = OsRule(name = "linux"))),
                ),
                lib(
                    "io.netty:netty-transport-native-epoll:4.2.16.Final:linux-x86_64",
                    "io/netty/netty-transport-native-epoll/4.2.16.Final/netty-transport-native-epoll-4.2.16.Final-linux-x86_64.jar",
                    rules = listOf(Rule(action = "allow", os = OsRule(name = "linux"))),
                ),
                lib("io.netty:netty-transport:4.2.16.Final", "io/netty/netty-transport/4.2.16.Final/netty-transport-4.2.16.Final.jar"),
            ),
        )

        val logs = mutableListOf<String>()
        val plan = VersionFileResolver.plan(version, Path.of("versions/26.3/26.3.jar"), profile, onLog = logs::add)

        assertEquals(2, logs.filter { it.startsWith("[native]") }.size)
        assertTrue(logs.filter { it.startsWith("[native]") }.all { it.contains("linux-") })
        // 纯 Java 的 netty-transport 仍然是普通库
        assertEquals(1, plan.byKind(VersionFileKind.LIBRARY).size)
    }

    @Test
    fun `重复路径去重`() {
        val dup = lib("org.joml:joml:1.10.9", "org/joml/joml/1.10.9/joml-1.10.9.jar")
        val version = VersionJson(id = "26.3", libraries = listOf(dup, dup))
        val logs = mutableListOf<String>()
        val plan = VersionFileResolver.plan(version, Path.of("versions/26.3/26.3.jar"), profile, onLog = logs::add)
        assertEquals(1, plan.targets.size)
    }
}
