package org.anmican.launcher.version

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.anmican.launcher.R
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.appString
import org.anmican.launcher.version.files.VersionFileKind
import org.anmican.launcher.version.files.VersionFileResolver
import org.anmican.launcher.version.metadata.OsRule
import org.anmican.launcher.version.metadata.Rule
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext
import org.anmican.launcher.version.metadata.resolveLibraries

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
        assertEquals("5.17.0", vanilla.jnaVersion)
        assertEquals(8, natives.lwjgl.size)
        assertTrue(natives.lwjgl.all { it.group == "org.lwjgl" && it.classifier == "natives-linux" })
        assertTrue(natives.lwjgl.none { it.artifact in setOf("lwjgl-sdl", "lwjgl-jemalloc") })
        assertTrue(resolved.classpath.none { ":natives-" in it.name.orEmpty() })
        assertTrue(resolved.classpath.any { it.name == "net.java.dev.jna:jna:5.17.0" })
        assertTrue(resolved.classpath.any { it.name == "org.lwjgl:lwjgl-sdl:3.4.3" })
    }

    @Test
    fun onlyApplicableJnaJarSelectsDispatch() {
        val windows = Rule(action = "allow", os = OsRule(name = "windows"))
        val version = VersionJson(libraries = listOf(
            VersionJson.Library(name = "net.java.dev.jna:jna:5.13.0", rules = listOf(windows)),
            VersionJson.Library(name = "net.java.dev.jna:jna:5.13.0:sources"),
            VersionJson.Library(name = "net.java.dev.jna:jna:5.13.0@aar"),
            VersionJson.Library(name = "net.java.dev.jna:jna:5.14.0"),
        ))
        assertEquals("5.14.0", version.jnaVersion)
        assertTrue(version.nativeRequirements.lwjgl.isEmpty())
        val conflicting = version.copy(libraries = version.libraries.orEmpty() +
            VersionJson.Library(name = "net.java.dev.jna:jna:5.13.0"))
        assertFailsWith<IllegalStateException> { conflicting.jnaVersion }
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
        assertTrue(logs.none { it.contains("win-only") || it.contains("natives-linux") || it.startsWith("[native]") })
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
        assertTrue(appString(R.string.skipped_asset_index, "34") in logs)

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

        // linux 的那个会记录到原生依赖需求中，macos 的规则不命中直接排除，二者都不产生日志或下载目标
        val resolved = version.resolveLibraries(profile)
        assertEquals(listOf("natives-linux"), resolved.natives.lwjgl.map { it.classifier })
        assertTrue(logs.isEmpty())
        assertTrue(plan.targets.isEmpty())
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

        // 两个平台专属 jar 都被静默过滤，纯 Java 的 netty-transport 保留为普通库
        assertTrue(logs.isEmpty())
        assertEquals(
            listOf(Path.of("libraries/io/netty/netty-transport/4.2.16.Final/netty-transport-4.2.16.Final.jar")),
            plan.byKind(VersionFileKind.LIBRARY).map { it.destination },
        )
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
