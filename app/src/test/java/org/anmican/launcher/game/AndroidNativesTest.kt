package org.anmican.launcher.game

import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.jar.JarInputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.game.utils.NativeLibraries
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class AndroidNativesTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    private fun apk(name: String, compressed: Boolean, library: Boolean = true, soname: String = "libSDL3.so"): String =
        temporary.newFile(name).apply {
            ZipOutputStream(outputStream()).use { zip ->
                if (library) {
                    val bytes = byteArrayOf(1, 2, 3)
                    val entry = ZipEntry("lib/arm64-v8a/$soname")
                    if (!compressed) {
                        entry.method = ZipEntry.STORED
                        entry.size = bytes.size.toLong()
                        entry.crc = CRC32().apply { update(bytes) }.value
                    }
                    zip.putNextEntry(entry)
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }.absolutePath

    @Test fun `直载路径查找 ABI split 并拒绝压缩或缺失条目`() {
        val base = apk("base.apk", false, library = false)
        val split = apk("split.apk", false)
        assertEquals("$split!/lib/arm64-v8a/libSDL3.so", NativeLibraries.directPath(listOf(base, split), "libSDL3.so"))
        assertFailsWith<IllegalStateException> { NativeLibraries.directPath(listOf(base), "libSDL3.so") }
        val glfw = apk("legacy.apk", false, soname = "libglfw.so")
        assertEquals("$glfw!/lib/arm64-v8a/libglfw.so", NativeLibraries.directPath(listOf(base, split, glfw), "libglfw.so"))
        val compressed = apk("compressed.apk", true)
        assertFailsWith<IllegalStateException> { NativeLibraries.directPath(listOf(compressed), "libSDL3.so") }
    }

    @Test
    fun `SDL Java glue 和打包的 SO 来自同一 AAR`() {
        val root = Paths.get(System.getProperty("anmican.sdlDir"))
        ZipFile(root.resolve("sdl/SDL3.aar").toFile()).use { aar ->
            val classes = mutableSetOf<String>()
            JarInputStream(aar.getInputStream(aar.getEntry("classes.jar"))).use { jar ->
                while (true) classes += (jar.nextJarEntry ?: break).name
            }
            listOf("SDLActivity", "SDLSurface", "SDL", "SDLAudioManager", "SDLControllerManager", "HIDDeviceManager")
                .forEach { assertTrue("org/libsdl/app/$it.class" in classes, it) }
            val digest = MessageDigest.getInstance("SHA-256")
            val embedded = aar.getInputStream(aar.getEntry(
                "prefab/modules/SDL3-shared/libs/android.arm64-v8a/libSDL3.so",
            )).use { digest.digest(it.readBytes()).toList() }
            assertEquals(embedded, digest.digest(Files.readAllBytes(root.resolve("jniLibs/arm64-v8a/libSDL3.so"))).toList())
        }
    }
}
