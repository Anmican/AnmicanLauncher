package org.anmican.launcher.build

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class Sdl3Test {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun elf(machine: Int = 183) = ByteArray(64).also {
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1).copyInto(it)
        it[18] = machine.toByte()
    }

    private fun zip(entries: Map<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { archive ->
            entries.forEach { (name, content) ->
                archive.putNextEntry(ZipEntry(name))
                archive.write(content)
                archive.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun sdlSource(missingJava: Boolean = false): File {
        val aarEntries = mutableMapOf(
            "prefab/modules/SDL3-shared/libs/android.arm64-v8a/libSDL3.so" to elf(),
            "prefab/modules/SDL3-shared/libs/android.armeabi-v7a/libSDL3.so" to elf(40),
            "META-INF/LICENSE.txt" to "SDL test license".toByteArray(),
            "proguard.txt" to "-keep class org.libsdl.app.** { *; }".toByteArray(),
        )
        if (!missingJava) {
            aarEntries["classes.jar"] = zip(mapOf("org/libsdl/app/SDLActivity.class" to byteArrayOf(1)))
        }
        val aar = zip(aarEntries)
        return temporary.newFile("sdl.zip").apply {
            writeBytes(zip(mapOf("SDL3-3.4.18.aar" to aar)))
        }
    }

    @Test
    fun extractsOnlyArm64SdlAndPreservesAarWithLicenses() {
        val sdl = sdlSource()
        val sdlOutput = temporary.newFolder("sdl")
        Sdl3Archive.stage(sdl, sdlOutput, "release-3.4.18")
        assertEquals(listOf("libSDL3.so"), File(sdlOutput, "jniLibs/arm64-v8a").list()!!.toList())
        assertTrue(File(sdlOutput, "assets/native-licenses/sdl/LICENSE.txt").isFile)
        // Java glue 与 SO 必须来自同一个已校验发布包，保留 AAR 自带的 JNI keep 规则。
        ZipFile(sdl).use { release ->
            val expected =
                release.getInputStream(release.getEntry("SDL3-3.4.18.aar")).use { it.readBytes() }
            assertArrayEquals(expected, File(sdlOutput, SDL_AAR_PATH).readBytes())
        }
        ZipFile(File(sdlOutput, SDL_AAR_PATH)).use { aar ->
            assertNotNull(aar.getEntry("classes.jar"))
            assertNotNull(aar.getEntry("proguard.txt"))
        }
    }

    @Test
    fun rejectsSdlReleaseWithoutAndroidJavaGlue() {
        val sdl = sdlSource(missingJava = true)
        val error = assertThrows(IllegalStateException::class.java) {
            Sdl3Archive.stage(sdl, temporary.newFolder("output"), "release-3.4.18")
        }
        assertTrue(error.message!!.contains("Java glue"))
    }
}
