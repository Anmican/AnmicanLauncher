package org.anmican.launcher.game

import org.anmican.launcher.version.createEmpty

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.game.launch.GameRequest
import org.anmican.launcher.game.launch.LaunchNote
import org.anmican.launcher.game.launch.OnlineGameSession
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.version.files.AssetIndex
import org.anmican.launcher.version.files.VersionFileKind
import org.anmican.launcher.version.files.VersionFileResolver
import org.anmican.launcher.version.files.VersionResources
import org.anmican.launcher.version.metadata.MinecraftJson
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext
import org.anmican.launcher.version.metadata.WindowBackend

/**
 * 启动参数拼装的测试。
 *
 * 这一层全是"写错了也照样能跑"的东西：少一个参数、classpath 顺序反了、
 * 占位符没替换——都不会当场报错，而是等到游戏里表现成别的问题。
 */
class LaunchPlanTest : StringResourceTest() {

    private val profile = VersionRuleContext("windows", "x86_64")

    /** 用真实的 arguments 形态构造：字符串项 + 对象项（rules + value 数组/字符串）。 */
    private fun version(
        jvm: String = """
            [
              "-Djava.library.path=${'$'}{natives_directory}",
              "-cp", "${'$'}{classpath}",
              {"rules":[{"action":"allow","os":{"name":"windows"}}],"value":"-Dwin=1"},
              {"rules":[{"action":"allow","os":{"name":"osx"}}],"value":["-XstartOnFirstThread"]},
              {"rules":[{"action":"allow","os":{"arch":"x86"}}],"value":"-Xss1M"}
            ]
        """.trimIndent(),
        game: String = """
            [
              "--username", "${'$'}{auth_player_name}",
              "--version", "${'$'}{version_name}",
              "--gameDir", "${'$'}{game_directory}",
              "--assetsDir", "${'$'}{assets_root}",
              "--assetIndex", "${'$'}{assets_index_name}",
              "--uuid", "${'$'}{auth_uuid}",
              "--accessToken", "${'$'}{auth_access_token}",
              "--clientId", "${'$'}{clientid}",
              "--xuid", "${'$'}{auth_xuid}",
              "--userType", "${'$'}{user_type}",
              {"rules":[{"action":"allow","features":{"is_demo_user":true}}],"value":"--demo"},
              {"rules":[{"action":"allow","features":{"has_custom_resolution":true}}],
               "value":["--width","${'$'}{resolution_width}","--height","${'$'}{resolution_height}"]},
              {"rules":[{"action":"allow","features":{"has_quick_plays_support":true}}],
               "value":["--quickPlayPath","${'$'}{quickPlayPath}"]}
            ]
        """.trimIndent(),
    ): VersionJson {
        return MinecraftJson.decodeFromString(
            VersionJson.serializer(),
            """
            {
              "id":"26.3","type":"release","mainClass":"net.minecraft.client.main.Main",
              "assets":"34","assetIndex":{"id":"34","sha1":"${"a".repeat(40)}"},
              "arguments":{"jvm":$jvm,"game":$game}
            }
            """.trimIndent(),
        )
    }

    private fun request(v: VersionJson, features: Map<String, Boolean> = emptyMap()) = ResolvedGameVersion(
        version = v,
        instanceId = "26.3",
        profile = profile.copy(features = features.filterValues { it }.keys),
        gameDir = "D:\\mc",
        assetsDir = "D:\\mc\\assets",
        nativesDir = "D:\\mc\\natives",
        classpath = listOf("D:\\mc\\a.jar", "D:\\mc\\client.jar"),
    )

    @Test
    fun offlineProfilesPassTheirOwnUuid() {
        for (id in listOf("e4a27588-d0dc-4253-b3ca-45bdc3cfa02e", "b7c27fb6-b62c-4053-af2d-9604d444ae22")) {
            val player = GameRequest("26.3", "root", "Player", id, testComponents, GameSettingsData())
            val args = testPlan(request(version()), player).gameArgs
            assertEquals(id, args[args.indexOf("--uuid") + 1])
        }
    }

    @Test
    fun microsoftSessionReachesGameArgumentsWithoutAppearingInDebugStrings() {
        val online = OnlineGameSession("example-minecraft-token", "1234567890")
        val player = GameRequest("26.3", "root", "Alex", "1234567890abcdef1234567890abcdef", testComponents, GameSettingsData(), online)
        val plan = testPlan(request(version()), player = player)
        val args = plan.gameArgs
        assertEquals(player.playerName, args[args.indexOf("--username") + 1])
        assertEquals(player.playerUuid, args[args.indexOf("--uuid") + 1])
        assertEquals(online.accessToken, args[args.indexOf("--accessToken") + 1])
        assertEquals(org.anmican.launcher.account.ANMICAN_CLIENT_ID, args[args.indexOf("--clientId") + 1])
        assertEquals(online.xuid, args[args.indexOf("--xuid") + 1])
        assertEquals("msa", args[args.indexOf("--userType") + 1])
        assertFalse(player.toString().contains(online.accessToken))
        assertFalse(plan.toString().contains(online.accessToken))
    }

    @Test
    fun `按 os 规则过滤 jvm 参数，windows 命中而 osx 与 x86 不命中`() {
        val plan = testPlan(request(version()))
        val all = plan.jvmArgs.joinToString(" ")
        assertTrue(all.contains("-Dwin=1"), "windows 规则应当命中：$all")
        assertFalse(all.contains("-XstartOnFirstThread"), "osx 规则不该命中：$all")
        assertFalse(all.contains("-Xss1M"), "arch=x86 规则在 x86_64 画像下不该命中：$all")
    }

    @Test
    fun `value 数组与字符串两种形态都要展开`() {
        val plan = testPlan(request(version(), features = mapOf("has_custom_resolution" to true)))
        val args = plan.gameArgs
        assertTrue(args.contains("--width"), "数组形态没展开：$args")
        assertTrue(args.contains("--height"))
        // 拆开后必须仍是一个完整的参数对（不能把两个值粘成一个）
        assertEquals("2176", args[args.indexOf("--width") + 1])
        assertEquals("1080", args[args.indexOf("--height") + 1])
    }

    @Test
    fun `未声明的 feature 视为 false，所以默认不加 --demo`() {
        val plan = testPlan(request(version()))
        assertFalse(plan.gameArgs.contains("--demo"), "没声明 is_demo_user 时不该加 --demo")
        assertFalse(plan.gameArgs.any { it.contains("quickPlay") }, "quick play 相关的都不该出现")
    }

    @Test
    fun `占位符全部被替换，不留 dollar-brace 给客户端`() {
        val plan = testPlan(request(version(), features = mapOf("has_custom_resolution" to true)))
        val everything = (plan.jvmArgs + plan.gameArgs).joinToString(" ")
        assertFalse(everything.contains("\${"), "还有没替换的占位符：$everything")
    }

    @Test
    fun `关键占位符替换成请求里的值`() {
        val plan = testPlan(request(version()))
        val args = plan.gameArgs
        assertEquals("Player", args[args.indexOf("--username") + 1])
        assertEquals("26.3", args[args.indexOf("--version") + 1])
        assertEquals("D:\\mc", args[args.indexOf("--gameDir") + 1])
        assertEquals("D:\\mc\\assets", args[args.indexOf("--assetsDir") + 1])
        assertEquals("a".repeat(40), args[args.indexOf("--assetIndex") + 1])
        assertEquals("00000000-0000-0000-0000-000000000001", args[args.indexOf("--uuid") + 1])
        assertEquals("vulkan", args[args.indexOf("--graphicsBackend") + 1])
    }

    @Test fun glfwDoesNotRequestVulkan() {
        val files = request(version())
        val player = GameRequest(
            files.instanceId, "root", "Player", "uuid", testComponents, GameSettingsData(),
            backend = WindowBackend.GLFW,
        )
        val args = testPlan(files, player = player).gameArgs
        assertFalse("--graphicsBackend" in args)
        assertTrue("--width" in args && "--height" in args)
    }

    @Test fun unresolvedArgumentsAreDeduplicatedByExactKey() {
        val game = """["${'$'}{longKey}", "${'$'}{longKey}", "${'$'}{Key}"]"""
        val plan = testPlan(request(version(game = game)))
        assertEquals(
            listOf(LaunchNote.UnresolvedArgument("longKey"), LaunchNote.UnresolvedArgument("Key")),
            plan.notes.filterIsInstance<LaunchNote.UnresolvedArgument>(),
        )
    }

    @Test
    fun `认不出的占位符清成空串并留痕，而不是原样传下去`() {
        // quickPlayPath 只在声明了对应 feature 时才会进参数，这里故意声明它。
        val plan = testPlan(request(version(), features = mapOf("has_quick_plays_support" to true)))
        val idx = plan.gameArgs.indexOf("--quickPlayPath")
        assertTrue(idx >= 0, "声明了 feature 就该出现这个参数：${plan.gameArgs}")
        assertEquals("", plan.gameArgs[idx + 1], "没有取值来源的占位符应当被清成空串")
        assertTrue(
            plan.notes.any { it == LaunchNote.UnresolvedArgument("quickPlayPath") },
            "应当留一条 note 说明哪个占位符没有来源：${plan.notes}",
        )
    }

    @Test
    fun `-cp 后面跟的是 classpath 字符串，且分隔符符合平台`() {
        val plan = testPlan(request(version()))
        val idx = plan.jvmArgs.indexOf("-cp")
        assertTrue(idx >= 0)
        val cp = plan.jvmArgs[idx + 1]
        assertTrue(cp.contains("a.jar"), "classpath 没进去：$cp")
        assertEquals(":", plan.classpathSeparator(), "目标 Android 的分隔符不受宿主系统影响")
    }

    @Test
    fun `natives 目录以 java_library_path 传下去`() {
        val plan = testPlan(request(version()))
        assertTrue(
            plan.jvmArgs.any { it == "-Djava.library.path=D:\\mc\\natives" },
            "缺少 java.library.path：${plan.jvmArgs}",
        )
    }

    @Test
    fun `官方的 java_library_path 与 cp 不能被我们自己再加一份`() {
        // version json 里本来就有这两项。同一个 `-D` 出现两次时**后面的生效**，
        // 再追加一份会把官方那条正确的 <natives>/java 覆盖成 <natives>，
        // 游戏在 LWJGL 初始化时崩（Failed to locate library: lwjgl.dll）。
        val plan = testPlan(request(version()))

        assertEquals(
            1,
            plan.jvmArgs.count { it.startsWith("-Djava.library.path=") },
            "java.library.path 只能出现一次：${plan.jvmArgs.filter { it.startsWith("-Djava.library.path=") }}",
        )
        assertEquals(
            1,
            plan.jvmArgs.count { it == "-cp" || it.startsWith("-cp=") || it == "-classpath" },
            "classpath 开关只能出现一次：${plan.jvmArgs}",
        )
        assertTrue(
            plan.notes.none { it is LaunchNote.ClasspathFallback || it is LaunchNote.LibraryPathFallback },
            "官方已经给了这两项，不该走兜底分支：${plan.notes}",
        )
    }

    @Test
    fun `version json 万一没给 cp 与 java_library_path，要兜底并留痕`() {
        val bare = MinecraftJson.decodeFromString(
            VersionJson.serializer(),
            """
            {"id":"26.3","type":"release","mainClass":"net.minecraft.client.main.Main","assets":"34",
             "arguments":{"jvm":["-XX:StackShadowPages=32"],
                          "game":["--username","${'$'}{auth_player_name}"]}}
            """.trimIndent(),
        )
        val plan = testPlan(request(bare))
        assertTrue(plan.jvmArgs.any { it == "-cp" }, "缺 -cp 时必须补：${plan.jvmArgs}")
        assertTrue(
            plan.jvmArgs.any { it == "-Djava.library.path=D:\\mc\\natives" },
            "缺 java.library.path 时必须补：${plan.jvmArgs}",
        )
        assertTrue(plan.notes.any { it is LaunchNote.ClasspathFallback }, "兜底要留痕：${plan.notes}")
    }

    /**
     * 真正要守住的不变量：**`java.library.path` 指向的目录里真的有原生库**。
     *
     * 只断言字符串长什么样挡不住"字符串看起来对、目录布局错一层"——那种错一直到游戏里才炸：
     *
     *     UnsatisfiedLinkError: Failed to locate library: lwjgl.dll
     *
     * 所以这个测试**自己造一份真实的 natives 布局**，然后断言拼出来的
     * `java.library.path` 能解析到那个真实存在的 .dll —— 让"少一层/多一层"必然失败。
     */
    @Test
    fun `java_library_path 必须指向真的放着原生库的那个目录`() {
        val gameDir = java.nio.file.Files.createTempDirectory("anmican-natives-test")
        try {
            // 官方 26.3 的原文形态：库放在 ${natives_directory}/java，父目录另有 jna/lwjgl/netty
            val nativesDir = gameDir.resolve("natives")
            val libDir = nativesDir.resolve("java")
            java.nio.file.Files.createDirectories(libDir)
            java.nio.file.Files.writeString(libDir.resolve("lwjgl.dll"), "not a real dll")

            val v = MinecraftJson.decodeFromString(
                VersionJson.serializer(),
                """
                {"id":"26.3","type":"release","mainClass":"net.minecraft.client.main.Main","assets":"34",
                 "arguments":{
                   "jvm":["-Djava.library.path=${'$'}{natives_directory}/java",
                          "-cp","${'$'}{classpath}"],
                   "game":["--username","${'$'}{auth_player_name}"]}}
                """.trimIndent(),
            )

            val plan = testPlan(
                request(v).copy(gameDir = gameDir.toString(), nativesDir = nativesDir.toString()),
            )

            val arg = plan.jvmArgs.first { it.startsWith("-Djava.library.path=") }
            val declared = Path.of(arg.removePrefix("-Djava.library.path="))
            assertTrue(
                java.nio.file.Files.isDirectory(declared),
                "java.library.path 指向了一个不存在的目录：$declared（游戏会在 LWJGL 初始化时崩）",
            )
            assertTrue(
                java.nio.file.Files.isRegularFile(declared.resolve("lwjgl.dll")),
                "java.library.path 里找不到 lwjgl.dll：$declared 下只有 " +
                    java.nio.file.Files.list(declared).toList().map { it.fileName.toString() },
            )
        } finally {
            gameDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `commandLine 的顺序是 jvm 参数 主类 游戏参数`() {
        val plan = testPlan(request(version()))
        val cmd = plan.argv()
        assertEquals(listOf("java") + plan.jvmArgs + plan.mainClass + plan.gameArgs, cmd)
        val mainIdx = cmd.indexOf("net.minecraft.client.main.Main")
        assertTrue(mainIdx > 0, "主类应当排在 JVM 参数之后")

        // 不能断言"主类之前每一项都以 - 开头"：-cp 后面跟的是 classpath 路径串，
        // 它本来就不以 - 开头。真正的不变量是：
        // -cp 的取值紧跟在 -cp 之后，而且整段都在主类之前。
        val cpIdx = cmd.indexOf("-cp")
        assertTrue(cpIdx in 0 until mainIdx, "-cp 必须在主类之前：$cmd")
        assertEquals(plan.classpathString(), cmd[cpIdx + 1], "-cp 后面必须紧跟 classpath 串")

        // 主类之后只该有游戏参数（原版游戏参数一律以 -- 开头，除了个别值）
        val afterMain = cmd.subList(mainIdx + 1, cmd.size)
        assertTrue(afterMain.contains("--username"), "主类之后应当是游戏参数：$afterMain")
        assertFalse(afterMain.contains("-cp"), "主类之后不该再出现 JVM 参数")
    }
}

/**
 * classpath 的测试。
 *
 * 这一层在"文件系统与 jar"的边界上，最容易出的错是**把 natives 混进 classpath**。
 */
class ClasspathTest : StringResourceTest() {

    @org.junit.Rule @JvmField val temporary = org.junit.rules.TemporaryFolder()

    @Test
    fun `classpath preserves library order excludes other resources and ends with instance client`() {
        val root = temporary.root.toPath()
        val instance = org.anmican.launcher.version.InstanceManager(root).createEmpty("test-instance")
        val raw = org.anmican.launcher.version.metadata.MinecraftJson.parseToJsonElement(
            javaClass.getResource("/version/26.3.json")!!.readText()) as kotlinx.serialization.json.JsonObject
        val libraries = org.anmican.launcher.version.metadata.MinecraftJson.parseToJsonElement(
            """[{"name":"example:z:1","url":"https://example.invalid/"},
                {"name":"example:a:1","url":"https://example.invalid/"}]""")
        instance.save(kotlinx.serialization.json.JsonObject(raw + ("libraries" to libraries)).toString())
        val cp = VersionFileResolver.classpath(instance.files())
        assertEquals(listOf(
            root.resolve("libraries/example/z/1/z-1.jar").toString(),
            root.resolve("libraries/example/a/1/a-1.jar").toString(),
            root.resolve("versions/test-instance/test-instance.jar").toString()), cp)
    }

}

/**
 * asset objects 展开的测试。
 *
 * 这一层最容易出的错是**路径拼错**（前两位前缀、objects 目录）与**重复对象被下多份**。
 */
class AssetObjectsTest : StringResourceTest() {

    private fun index(vararg pairs: Pair<String, Pair<String, Long>>): AssetIndex {
        val objects = pairs.associate { (name, v) ->
            name to AssetIndex.AssetObject(hash = v.first, size = v.second)
        }
        return AssetIndex(objects = objects)
    }

    private val hashA = "aa" + "1".repeat(38)
    private val hashB = "bb" + "2".repeat(38)

    @Test
    fun `路径用 hash 前两位做目录，本地与远程都按同一规则`() {
        val targets = org.anmican.launcher.version.files.VersionFileResolver.planAssetObjects(index("a.txt" to (hashA to 10)))
        assertEquals(1, targets.size)
        val t = targets[0]
        assertEquals(Path.of("assets/objects/aa/$hashA"), t.destination)
        assertEquals("https://resources.download.minecraft.net/aa/$hashA", t.url)
        assertEquals(hashA, t.sha1)
    }

    @Test
    fun `不同名字指向同一份内容时只下一次`() {
        val targets = org.anmican.launcher.version.files.VersionFileResolver.planAssetObjects(
            index("a.txt" to (hashA to 10), "copy-of-a.txt" to (hashA to 10), "b.txt" to (hashB to 20)),
        )
        assertEquals(2, targets.size, "同一个 hash 只该出现一次：$targets")
    }

    @Test
    fun `没有 hash 的对象被跳过并留痕，而不是拼出一条错路径`() {
        val notes = mutableListOf<String>()
        val bad = AssetIndex(objects = mapOf("broken" to AssetIndex.AssetObject(hash = null, size = 1)))
        val targets = org.anmican.launcher.version.files.VersionFileResolver.planAssetObjects(bad, notes = notes)
        assertTrue(targets.isEmpty())
        assertTrue(notes.any { it.contains("broken") }, "应当指出是哪个对象没有 hash：$notes")
    }
}
