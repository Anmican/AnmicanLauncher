package org.anmican.launcher.components




import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.jre.JreStorage
import org.anmican.launcher.components.layout.ControlLayoutStorage
import org.anmican.launcher.components.natives.RuntimeNativePackages

import org.anmican.launcher.jre.*

import com.github.luben.zstd.ZstdOutputStreamNoFinalizer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.nio.file.Files
import kotlin.test.*
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

class RuntimeArchiveTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()
    private fun root() = temporary.newFolder().toPath()
    private fun elf(machine: Int = 183) = ByteArray(20).apply {
        this[0] = 0x7f; this[1] = 'E'.code.toByte(); this[2] = 'L'.code.toByte(); this[3] = 'F'.code.toByte()
        this[4] = 2; this[5] = 1; this[18] = machine.toByte()
    }
    private fun files(version: Int = 25, machine: Int = 183) = linkedMapOf(
        "release" to "JAVA_VERSION=\"$version.0.5\"\nOS_ARCH=\"aarch64\"\nOS_NAME=\"Linux\"\nMODULES=\"java.base\"\n".toByteArray(),
        "lib/modules" to byteArrayOf(1, 2, 3), "lib/server/libjvm.so" to elf(machine),
        "lib/libjava.so" to elf(machine), "lib/libjli.so" to elf(machine), "lib/jvm.cfg" to "-server KNOWN".toByteArray(),
        "conf/security/java.security" to "security.provider.1=SUN".toByteArray(),
    )
    private fun archive(files: Map<String, ByteArray>, extra: Pair<String, ByteArray>? = null,
        link: Pair<String, String>? = null, zstd: Boolean = false): ByteArray {
        val bytes = ByteArrayOutputStream()
        val headers = mutableListOf<Pair<Int, String>>()
        TarArchiveOutputStream(bytes).use { tar ->
            fun entry(name: String, value: ByteArray) {
                headers += tar.bytesWritten.toInt() to name
                tar.putArchiveEntry(TarArchiveEntry(name, true).apply { size = value.size.toLong() })
                tar.write(value); tar.closeArchiveEntry()
            }
            files.forEach { (name, value) -> entry(name, value) }
            extra?.let { entry(it.first, it.second) }
            link?.let { (name, source) ->
                tar.putArchiveEntry(TarArchiveEntry(name, TarConstants.LF_SYMLINK).apply { linkName = source })
                tar.closeArchiveEntry()
            }
        }
        val raw = bytes.toByteArray()
        // Preserve hostile names verbatim: TarArchiveEntry normalizes backslashes on Windows.
        for ((offset, name) in headers) {
            raw.fill(0, offset, offset + 100)
            name.toByteArray(Charsets.UTF_8).copyInto(raw, offset)
            raw.fill(' '.code.toByte(), offset + 148, offset + 156)
            val checksum = (offset until offset + 512).sumOf { raw[it].toInt() and 255 }
            (checksum.toString(8).padStart(6, '0') + "\u0000 ").toByteArray().copyInto(raw, offset + 148)
        }
        return ByteArrayOutputStream().also { compressed ->
            val output = if (zstd) ZstdOutputStreamNoFinalizer(compressed, 3).setChecksum(true)
                else XZOutputStream(compressed, LZMA2Options(1))
            output.use { it.write(raw) }
        }.toByteArray()
    }
    @Test fun importsXzAndZstdFromNonSeekableStreamsWithoutCachingArchives() {
        val zst = archive(files(), zstd = true)
        val skippableHeader = byteArrayOf(0x50, 0x2a, 0x4d, 0x18, 0, 0, 0, 0)
        for (bytes in listOf(archive(files()), zst, skippableHeader + zst)) {
            val root = root(); val home = root.resolve("java25")
            val stream = object : FilterInputStream(ByteArrayInputStream(bytes)) {
                override fun markSupported() = false
                override fun available() = 0
                override fun read(bytes: ByteArray, offset: Int, length: Int) = super.read(bytes, offset, minOf(length, 7))
            }
            assertTrue(JreStorage(root).importArchive(stream, "java25").inspect().ok)
            assertEquals(25, testJreImage(home).readRelease()!!.majorVersion)
            assertEquals(setOf("java25", ".java25.lock"), Files.list(root).use { it.map { it.fileName.toString() }.toList().toSet() })
        }
    }

    @Test fun shareDetectorRecognizesXzAndZstdTarContent() {
        val detector = ComponentImportDetector(
            root(), ControlLayoutStorage(temporary.newFolder()), RuntimeNativePackages(root(), 35)
        )
        val zst = archive(files(), zstd = true)
        val skippableHeader = byteArrayOf(0x50, 0x2a, 0x4d, 0x18, 0, 0, 0, 0)
        for (bytes in listOf(archive(files()), zst, skippableHeader + zst)) {
            assertEquals(listOf(ComponentImportKind.JRE), detector.detect(bytes.inputStream()))
        }
        assertEquals(emptyList(), detector.detect(zst.copyOf(6).inputStream()))
    }
    @Test fun acceptsAWrapperDirectoryAndMaterializesSafeLinks() {
        val home = root().resolve("wrapped")
        val input = archive(files().mapKeys { "jdk/" + it.key }, link = "jdk/lib/copy.so" to "libjava.so")
        JreStorage(home.parent).importArchive(ByteArrayInputStream(input), "wrapped")
        assertContentEquals(elf(), Files.readAllBytes(home.resolve("lib/copy.so")))
        assertFalse(Files.isSymbolicLink(home.resolve("lib/copy.so")))
        assertFalse(Files.exists(home.resolve("jdk")))
    }
    @Test fun multipleJresCoexistAndExistingNamesAreNotOverwritten() {
        val root = root()
        val storage = JreStorage(root)
        storage.importArchive(ByteArrayInputStream(archive(files())), "java25")
        storage.importArchive(ByteArrayInputStream(archive(files(21))), "java21")
        assertFails { storage.importArchive(ByteArrayInputStream(archive(files(21))), "java25") }
        assertFails { storage.importArchive(ByteArrayInputStream(archive(files(21))), "JAVA25") }
        val ids = storage.installedIds()
        assertEquals(listOf("java21", "java25"), ids)
        assertEquals(listOf(21, 25), ids.map { storage.image(it).requireValid().info?.majorVersion })
        storage.remove("java21")
        assertEquals(listOf("java25"), storage.installedIds())
    }
    @Test fun corruptOrInterruptedImportLeavesOtherJresUntouchedAndNoPartialDirectory() {
        val root = root()
        val storage = JreStorage(root)
        storage.importArchive(ByteArrayInputStream(archive(files())), "existing")
        val input = archive(files()).let { it.copyOf(it.size / 2) }
        assertFails { storage.importArchive(ByteArrayInputStream(input), "broken") }
        val zst = archive(files(), zstd = true)
        val corruptChecksum = zst.copyOf().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        for (bytes in listOf(zst.copyOf(zst.size - 1), corruptChecksum)) {
            assertFailsWith<IOException> { storage.importArchive(ByteArrayInputStream(bytes), "broken") }
            assertFalse(Files.exists(root.resolve("broken")))
        }
        val broken = object : java.io.InputStream() { override fun read(): Int = throw IOException("document disappeared") }
        assertFailsWith<IOException> { storage.importArchive(broken, "broken") }
        assertFalse(Files.exists(root.resolve("broken")))
        assertEquals(listOf("existing"), storage.installedIds())
    }
    @Test fun rejectsTraversalDuplicatePathsAndEscapingLinks() {
        val root = root()
        val storage = JreStorage(root)
        for (name in listOf("../escaped", "/escaped", "C:/escaped", "lib/../../escaped", "lib\\escaped", "lib//escaped")) {
            assertFails("Must reject archive path: $name") { storage.importArchive(ByteArrayInputStream(archive(files(), extra = name to byteArrayOf(1))), "bad") }
        }
        assertFails { storage.importArchive(ByteArrayInputStream(archive(files(), extra = "lib/modules" to byteArrayOf(1))), "bad") }
        assertFails { storage.importArchive(ByteArrayInputStream(archive(files(), link = "lib/escape" to "../../escaped")), "bad") }
        assertFalse(Files.exists(root.resolve("escaped")))
    }
    @Test fun rejectsMissingFilesAndWrongElfArchitecture() {
        val home = root().resolve("bad")
        for (bytes in listOf(archive(files().filterKeys { it != "lib/modules" }), archive(files(machine = 62)))) {
            assertFails { JreStorage(home.parent).importArchive(ByteArrayInputStream(bytes), "bad") }
            assertFalse(Files.exists(home))
        }
    }
    @Test fun locksProtectOnlyTheJreThatIsInUse() {
        val root = root(); val a = root.resolve("a")
        val storage = JreStorage(root)
        val image = storage.importArchive(ByteArrayInputStream(archive(files())), "a")
        storage.acquireUse(image).use {
            assertFailsWith<IllegalStateException> { storage.remove("a") }
            storage.importArchive(ByteArrayInputStream(archive(files(21))), "b")
            storage.remove("b")
            assertTrue(Files.isDirectory(a))
        }
        storage.remove("a")
        assertFalse(Files.exists(a))
    }
    @Test fun scanningIgnoresStagingDirectoriesAndReportsIncompleteJres() {
        val root = root(); Files.createDirectory(root.resolve(".java.staging-aborted"))
        Files.createDirectory(root.resolve("incomplete")); Files.write(root.resolve("occupied"), byteArrayOf(1))
        val storage = JreStorage(root)
        assertEquals(listOf("incomplete"), storage.installedIds())
        assertFalse(storage.image("incomplete").inspect().ok)
        assertFails { storage.importArchive(ByteArrayInputStream(archive(files())), "occupied") }
        for (name in listOf("", ".hidden", "../bad", "x/y", "x\\y", " name", "name ", "name.")) {
            assertFailsWith<IllegalArgumentException> { storage.image(name) }
        }
    }
    @Test fun bundledArchiveDiscoverySupportsZstAndXzAndSkipsInvalidNames() {
        val entries = JreStorage.bundledArchiveEntries(arrayOf(
            "README.txt",
            "jre25-android-arm64.tar.zst",
            "legacy-jre.tar.xz",
            ".hidden.tar.zst",
            "bad?.tar.zst",
        ))
        assertEquals(
            mapOf(
                "jre25-android-arm64" to "jre/jre25-android-arm64.tar.zst",
                "legacy-jre" to "jre/legacy-jre.tar.xz",
            ),
            entries,
        )
    }
}

private fun testJreImage(home: java.nio.file.Path) = JreImage(home) { id, args -> "$id: ${args.joinToString()}" }
