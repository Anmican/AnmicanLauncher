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
import org.anmican.launcher.version.metadata.WindowBackend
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
    fun legacyGlfwAndCoreUseTheSameJavaBindings() {
        val modules = listOf("lwjgl", "lwjgl-glfw", "lwjgl-jemalloc", "lwjgl-openal", "lwjgl-opengl",
            "lwjgl-stb", "lwjgl-tinyfd", "lwjgl-freetype")
        val game = VersionJson(libraries = modules.map { lib("org.lwjgl:$it:3.3.1", "old.jar") } +
            lib("org.lwjgl:lwjgl-glfw:3.3.1:natives-linux", "linux.jar"))
        val resolved = game.resolveLibraries(profile)
        assertEquals(modules.map { "org.lwjgl:$it:3.3.3" }, resolved.classpath.map { it.name })
        assertEquals(WindowBackend.GLFW, resolved.backend)
        assertEquals((modules - "lwjgl-glfw").associateWith { "3.3.3" }, resolved.apkModules)
        assertEquals("old.jar", game.libraries!!.first().artifact().path)
        for ((module, library) in modules.zip(resolved.classpath)) {
            val artifact = library.artifact()
            assertEquals("org/lwjgl/$module/3.3.3/$module-3.3.3.jar", artifact.path)
            assertEquals("https://libraries.minecraft.net/${artifact.path}", artifact.url)
            assertEquals(40, artifact.sha1?.length)
        }
        val glfw = resolved.classpath[1].artifact()
        assertEquals(135546L, glfw.size)
        assertEquals("efa1eb78c5ccd840e9f329717109b5e892d72f8e", glfw.sha1)
        assertTrue(resolved.unsupportedNatives.isEmpty())
    }

    @Test
    fun olderBindingsAndUnsafeCoreUseStandard343Jars() {
        val modules = listOf("lwjgl", "lwjgl-tinyfd", "lwjgl-glfw", "lwjgl-stb", "lwjgl-freetype",
            "lwjgl-jemalloc", "lwjgl-openal", "lwjgl-opengl", "lwjgl-sdl", "lwjgl-shaderc",
            "lwjgl-spvc", "lwjgl-vma", "lwjgl-vulkan")
        val game = VersionJson(libraries = modules.map {
            val version = when (it) {
                "lwjgl" -> "3.4.1:unsafe"
                "lwjgl-freetype" -> "3.4.1-mojang-2.15.0.3"
                else -> "3.4.1"
            }
            lib("org.lwjgl:$it:$version", "original.jar")
        })
        val result = game.resolveLibraries(profile)
        assertEquals(modules.map { "org.lwjgl:$it:3.4.3" }, result.classpath.map { it.name })
        assertEquals((modules - setOf("lwjgl-glfw", "lwjgl-sdl", "lwjgl-vulkan")).associateWith { "3.4.3" },
            result.apkModules)
        for ((module, library) in modules.zip(result.classpath)) {
            val repo = if (module in setOf("lwjgl-glfw", "lwjgl-tinyfd")) {
                "https://repo.maven.apache.org/maven2/"
            } else "https://libraries.minecraft.net/"
            val artifact = library.artifact()
            assertEquals("${repo}org/lwjgl/$module/3.4.3/$module-3.4.3.jar", artifact.url)
            assertEquals(40, artifact.sha1?.length)
        }
    }

    @Test
    fun standardAndMojang343KeepTheirDeclaredDownloadsAndShareNativeVersions() {
        val libraries = listOf(
            lib("org.lwjgl:lwjgl:3.4.3-mojang", "core.jar"),
            lib("org.lwjgl:lwjgl-freetype:3.4.3-mojang-2.15.0", "freetype.jar"),
            lib("org.lwjgl:lwjgl-stb:3.4.3", "stb.jar"),
            lib("org.lwjgl:lwjgl-sdl:3.4.3-mojang", "sdl.jar"),
        )
        val result = VersionJson(libraries = libraries).resolveLibraries(profile)
        assertEquals(libraries, result.classpath)
        assertEquals(listOf("lwjgl", "lwjgl-freetype", "lwjgl-stb").associateWith { "3.4.3" }, result.apkModules)
    }

    @Test
    fun additionalJavaBindingsDoNotImplyNativeSupport() {
        val other = listOf("org.lwjgl:lwjgl:3.5.0", "org.lwjgl:lwjgl:3.3.1:sources",
            "org.lwjgl:lwjgl:3.3.1@aar", "example:lwjgl:3.3.1").map { lib(it, "original.jar") }
        val game = VersionJson(libraries = other + listOf(
            lib("org.lwjgl:lwjgl-assimp:3.3.1", "assimp.jar"),
            lib("org.lwjgl:lwjgl-assimp:3.3.1:natives-linux", "native.jar"),
        ))
        val result = game.resolveLibraries(profile)
        assertEquals(other, result.classpath.dropLast(1))
        assertEquals("org.lwjgl:lwjgl-assimp:3.3.3", result.classpath.last().name)
        assertEquals("lwjgl-assimp", result.unsupportedNatives.single().artifact)
        assertTrue(result.apkModules.isEmpty())
    }

    @Test
    fun vanillaNativesAreResolvedWithoutInstalledPackages() {
        val vanilla = VersionJson.parse(checkNotNull(javaClass.getResource("/version/26.3.json")).readText())
        val resolved = vanilla.resolveLibraries(profile)
        val natives = resolved.unsupportedNatives
        assertEquals("5.17.0", vanilla.jnaVersion)
        assertTrue(natives.isEmpty())
        assertEquals("3.4.3", resolved.apkModules["lwjgl"])
        assertEquals("3.4.3", resolved.apkModules["lwjgl-jemalloc"])
        assertTrue("lwjgl-openal" in resolved.apkModules)
        assertTrue(resolved.classpath.none { ":natives-" in it.name.orEmpty() })
        assertTrue(resolved.classpath.any { it.name == "net.java.dev.jna:jna:5.17.0" })
        assertTrue(resolved.classpath.any { it.name == "org.lwjgl:lwjgl-sdl:3.4.3" })
    }

    @Test
    fun backendFollowsApplicableBindingsAndKeepsSdlPriority() {
        val glfw = VersionJson.Library(name = "org.lwjgl:lwjgl-glfw:3.3.3")
        val desktop = VersionJson.Library(name = "org.lwjgl:lwjgl-glfw:3.3.3:natives-linux")
        val sdl = VersionJson.Library(name = "org.lwjgl:lwjgl-sdl:3.4.3")
        val windows = Rule(action = "allow", os = OsRule(name = "windows"))
        val legacy = VersionJson(libraries = listOf(glfw, desktop, sdl.copy(rules = listOf(windows))))
        val resolved = legacy.resolveLibraries(profile)
        assertEquals(WindowBackend.GLFW, resolved.backend)
        assertEquals(listOf(glfw), resolved.classpath)
        assertTrue(resolved.unsupportedNatives.isEmpty())
        assertEquals(WindowBackend.SDL, VersionJson(libraries = listOf(glfw, sdl)).windowBackend)
        assertEquals(WindowBackend.SDL, VersionJson(libraries = listOf(desktop)).windowBackend)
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
        assertTrue(version.apkModules.isEmpty())
        val conflicting = version.copy(libraries = version.libraries.orEmpty() +
            VersionJson.Library(name = "net.java.dev.jna:jna:5.13.0"))
        assertFailsWith<IllegalStateException> { conflicting.jnaVersion }
    }

    @Test
    fun unknownNativeDependencyIsReportedWithoutAnImportPrompt() {
        val version = VersionJson(libraries = listOf(
            VersionJson.Library(name = "org.lwjgl:lwjgl-new:1:natives-linux"),
        ))
        val error = assertFailsWith<IllegalArgumentException> { version.checkNativeSupport() }
        assertTrue(error.message.orEmpty().contains("org.lwjgl:lwjgl-new:1"))
    }

    @Test
    fun conflictingNativeVersionsFailBeforeLaunch() {
        val version = VersionJson(libraries = listOf(
            VersionJson.Library(name = "org.lwjgl:lwjgl-new:1:natives-linux"),
            VersionJson.Library(name = "org.lwjgl:lwjgl-new:2:natives-linux"),
        ))
        assertFailsWith<IllegalStateException> { version.checkNativeSupport() }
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
                    "org.lwjgl:lwjgl-extra:3.4.3:natives-linux",
                    "org/lwjgl/lwjgl-extra/3.4.3/lwjgl-extra-3.4.3-natives-linux.jar",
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
                    "org.lwjgl:lwjgl-extra:3.4.3:natives-macos",
                    "org/lwjgl/lwjgl-extra/3.4.3/lwjgl-extra-3.4.3-natives-macos.jar",
                    rules = listOf(Rule(action = "allow", os = OsRule(name = "osx"))),
                ),
                lib(
                    "org.lwjgl:lwjgl-extra:3.4.3:natives-linux",
                    "org/lwjgl/lwjgl-extra/3.4.3/lwjgl-extra-3.4.3-natives-linux.jar",
                    rules = listOf(Rule(action = "allow", os = OsRule(name = "linux"))),
                ),
            ),
        )

        val logs = mutableListOf<String>()
        val plan = VersionFileResolver.plan(version, Path.of("versions/26.3/26.3.jar"), profile, onLog = logs::add)

        // linux 的那个会记录到原生依赖需求中，macos 的规则不命中直接排除，二者都不产生日志或下载目标
        val resolved = version.resolveLibraries(profile)
        assertEquals(listOf("natives-linux"), resolved.unsupportedNatives.map { it.classifier })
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
