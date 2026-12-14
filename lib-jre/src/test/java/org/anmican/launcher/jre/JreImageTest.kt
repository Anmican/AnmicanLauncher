package org.anmican.launcher.jre

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runtime metadata, file validation and device requirement checks; no JVM is started. */
class JreImageTest {

    private fun elf() = ByteArray(20).apply {
        this[0] = 0x7f; this[1] = 'E'.code.toByte(); this[2] = 'L'.code.toByte(); this[3] =
        'F'.code.toByte()
        this[4] = 2; this[5] = 1; this[18] = 183.toByte()
    }

    @Test
    fun missingAndEmptyFilesUseTheSameValidationForInspectionAndLaunch() {
        for (relative in listOf("lib/modules", "lib/jvm.cfg", "conf/security/java.security")) {
            val home = fakeRuntime()
            Files.delete(home.resolve(relative))
            val image = testJreImage(home)
            assertTrue(image.inspect().problems.any { it.code == RuntimeProblem.Code.FILE_MISSING })
            kotlin.test.assertFailsWith<IllegalStateException> { image.requireValid() }
            Files.write(home.resolve(relative), byteArrayOf())
            assertFalse(image.inspect().ok)
        }
    }

    @Test
    fun rejectsWrongElfAndLegacyJliLocation() {
        val home = fakeRuntime()
        Files.write(home.resolve("lib/libjava.so"), elf().apply { this[18] = 62 })
        assertTrue(codes(home).contains(RuntimeProblem.Code.INVALID_LIBRARY))
        Files.write(home.resolve("lib/libjava.so"), elf())
        val legacy = home.resolve("lib/jli/libjli.so")
        Files.createDirectories(legacy.parent)
        Files.move(home.resolve("lib/libjli.so"), legacy)
        assertTrue(codes(home).contains(RuntimeProblem.Code.JLI_LIBRARY_MISSING))
    }

    @Test
    fun missingArchitectureAndOsCannotPassStaticValidation() {
        val home = fakeRuntime()
        Files.writeString(home.resolve("release"), "JAVA_VERSION=25")
        assertTrue(codes(home).contains(RuntimeProblem.Code.ARCH_MISMATCH))
        assertTrue(codes(home).contains(RuntimeProblem.Code.NOT_LINUX))
    }

    private val temps = mutableListOf<Path>()

    @AfterTest
    fun tearDown() {
        temps.forEach { it.toFile().deleteRecursively() }
    }

    /** 建的临时目录都登记下来，测试结束统一删。 */
    private fun tempDir(prefix: String): Path = createTempDirectory(prefix).also { temps.add(it) }

    /** Minimal runtime tree with arm64 ELF headers for directory validation. */
    private fun fakeRuntime(
        javaVersion: String = "25.0.5",
        osArch: String = "aarch64",
        osName: String = "Linux",
        modules: String = "java.base java.desktop java.management java.naming java.instrument " +
                "java.net.http jdk.unsupported jdk.zipfs jdk.crypto.ec jdk.localedata jdk.charsets",
        withJvm: Boolean = true,
        withJli: Boolean = true,
        lineEnding: String = "\n",
    ): Path {
        val home = tempDir("anmican-runtime")
        val release = buildString {
            append("IMPLEMENTOR=\"N/A\"").append(lineEnding)
            append("JAVA_VERSION=\"").append(javaVersion).append("\"").append(lineEnding)
            append("MODULES=\"").append(modules).append("\"").append(lineEnding)
            append("OS_ARCH=\"").append(osArch).append("\"").append(lineEnding)
            append("OS_NAME=").append(osName).append(lineEnding)
        }
        Files.writeString(home.resolve("release"), release)
        if (withJvm) {
            val jvm = home.resolve("lib/server/libjvm.so")
            jvm.parent.createDirectories()
            Files.write(jvm, elf())
        }
        if (withJli) {
            val jli = home.resolve("lib/libjli.so")
            jli.parent.createDirectories()
            Files.write(jli, elf())
        }
        for (relative in listOf(
            "lib/modules",
            "lib/libjava.so",
            "lib/jvm.cfg",
            "conf/security/java.security"
        )) {
            val file = home.resolve(relative)
            Files.createDirectories(file.parent)
            Files.write(file, if (relative.endsWith(".so")) elf() else byteArrayOf(1))
        }
        return home
    }

    private fun codes(home: Path, required: Int? = 25) =
        testJreImage(home).inspect(required).problems.map { it.code }

    private val deviceRelease = """
        IMPLEMENTOR="N/A"
        JAVA_RUNTIME_VERSION="25.0.5-internal-adhoc.runner.openjdk"
        JAVA_VERSION="25.0.5"
        JAVA_VERSION_DATE="2026-10-20"
        LIBC="default"
        MODULES="java.base java.compiler java.desktop jdk.zipfs"
        OS_ARCH="aarch64"
        OS_NAME="Linux"
        SOURCE=".:git:29d0b2b336e0+"
    """.trimIndent() + "\n"

    @Test
    fun parsesReleaseMetadataWithDifferentLineEndings() {
        for (text in listOf(
            deviceRelease,
            deviceRelease.replace("\n", "\r\n"),
            deviceRelease.trimEnd('\n')
        )) {
            val info = JreRelease.parse(text)
            assertEquals("25.0.5", info.javaVersion)
            assertEquals(25, info.majorVersion)
            assertEquals("aarch64", info.osArch)
            assertEquals("Linux", info.osName)
            assertEquals(
                setOf("java.base", "java.compiler", "java.desktop", "jdk.zipfs"),
                info.modules
            )
        }
    }

    // ---------- release 解析 ----------

    @Test
    fun `解析 release：CRLF 行尾与无引号的值都要能读`() {
        val info = JreRelease.parse(
            "JAVA_VERSION=\"25.0.5\"\r\n" +
                    "OS_ARCH=\"aarch64\"\r\n" +
                    "OS_NAME=Linux\r\n" +
                    "MODULES=\"java.base java.desktop\"\r\n"
        )
        assertEquals("25.0.5", info.javaVersion)
        assertEquals(25, info.majorVersion)
        assertEquals("aarch64", info.osArch)
        assertEquals("Linux", info.osName, "无引号的值不能被带上引号")
        assertEquals(setOf("java.base", "java.desktop"), info.modules)
    }

    @Test
    fun `解析 release：只认现代版本写法，读不出来就是 null`() {
        assertEquals(25, JreRelease.parse("JAVA_VERSION=\"25\"").majorVersion)
        assertEquals(25, JreRelease.parse("JAVA_VERSION=\"25.0.5\"").majorVersion)
        assertEquals(25, JreRelease.parse("JAVA_VERSION=\"25-ea+17\"").majorVersion)
        assertEquals(21, JreRelease.parse("JAVA_VERSION=21.0.5").majorVersion)

        // 读不出来就返回 null，上层判成"读不出"，不猜。
        assertNull(JreRelease.parse("JAVA_VERSION=\"\"").majorVersion)
        assertNull(JreRelease.parse("没有等号的一行").majorVersion)
        assertNull(JreRelease.parse("JAVA_VERSION=\"jdk-25\"").majorVersion)
    }

    // ---------- 体检 ----------

    @Test
    fun `体检通过：版本够新、架构对得上、libjvm 与 libjli 都在`() {
        val report = testJreImage(fakeRuntime()).inspect(25)

        assertTrue(report.ok, report.toString())
        assertEquals(25, report.info?.majorVersion)
        assertEquals(25, report.minimumJavaVersion)
    }

    @Test
    fun `版本太旧判不合格`() {
        val home = fakeRuntime(javaVersion = "21.0.5")
        assertEquals(listOf(RuntimeProblem.Code.VERSION_TOO_OLD), codes(home))
        val report = testJreImage(home).inspect(minimumJavaVersion = 25)
        assertEquals(25, report.minimumJavaVersion)
        assertEquals(21, report.info?.majorVersion)
    }

    @Test
    fun `版本更高可以用`() {
        val home = fakeRuntime(javaVersion = "26.0.1")
        assertTrue(testJreImage(home).inspect(25).ok)
    }

    @Test
    fun `不检查版本时就不判版本`() {
        val home = fakeRuntime(javaVersion = "25.0.5")
        assertTrue(testJreImage(home).inspect(null).ok)
    }

    @Test
    fun `架构不匹配判不合格`() {
        val home = fakeRuntime(osArch = "x86_64")
        assertEquals(listOf(RuntimeProblem.Code.ARCH_MISMATCH), codes(home))
    }

    @Test
    fun `非 Linux 构建判不合格`() {
        val home = fakeRuntime(osName = "Darwin")
        assertTrue(codes(home).contains(RuntimeProblem.Code.NOT_LINUX))
    }

    @Test
    fun `缺 libjvm 判不合格`() {
        val home = fakeRuntime(withJvm = false)
        assertTrue(codes(home).contains(RuntimeProblem.Code.JVM_LIBRARY_MISSING))
    }

    @Test
    fun `缺 libjli 阻止正式启动`() {
        val report = testJreImage(fakeRuntime(withJli = false)).inspect(25)

        assertFalse(report.ok, report.toString())
        assertTrue(report.problems.any { it.code == RuntimeProblem.Code.JLI_LIBRARY_MISSING })
    }

    @Test
    fun `缺推荐模块只提示，不判不合格`() {
        val home = fakeRuntime(modules = "java.base")
        val report = testJreImage(home).inspect(25)

        assertTrue(report.ok, report.toString())
        assertTrue(report.notes.any { it.contains("jdk.unsupported") }, report.notes.toString())
    }

    @Test
    fun `连 java_base 都没有判不合格`() {
        val home = fakeRuntime(modules = "jdk.unsupported jdk.zipfs")
        assertTrue(codes(home).contains(RuntimeProblem.Code.MODULES_MISSING))
    }

    @Test
    fun `没有 release 的目录不是一份运行时`() {
        val dir = tempDir("anmican-not-a-runtime")
        val report = testJreImage(dir).inspect(null)

        assertFalse(report.ok)
        assertEquals(listOf(RuntimeProblem.Code.RELEASE_MISSING), report.problems.map { it.code })
    }
}

private fun testJreImage(home: java.nio.file.Path) = JreImage(home) { id, args -> "$id: ${args.joinToString()}" }
