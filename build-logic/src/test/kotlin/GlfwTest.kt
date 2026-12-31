package org.anmican.launcher.build

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GlfwTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun archive(machine: Int = 183, license: Boolean = true) = temporary.newFile().apply {
        ZipOutputStream(outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("libglfw.so"))
            zip.write(ByteArray(64).also {
                byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1).copyInto(it)
                it[18] = machine.toByte()
            })
            zip.putNextEntry(ZipEntry("anmican.h"))
            if (license) {
                zip.putNextEntry(ZipEntry("LICENSE.md"))
                zip.write("GLFW license".toByteArray())
            }
        }
    }

    @Test
    fun stagesOnlyTheLibraryAndLicense() {
        val output = temporary.newFolder()
        stageGlfwArchive(archive(), output)
        assertEquals(
            setOf("jniLibs/arm64-v8a/libglfw.so", "assets/licenses/glfw/LICENSE.md"),
            output.walk().filter { it.isFile }.map { it.relativeTo(output).invariantSeparatorsPath }.toSet(),
        )
        assertEquals("GLFW license", output.resolve("assets/licenses/glfw/LICENSE.md").readText())
    }

    @Test
    fun rejectsWrongAbiOrMissingLicense() {
        for (invalid in listOf(archive(machine = 40), archive(license = false))) {
            assertThrows(IllegalStateException::class.java) {
                stageGlfwArchive(invalid, temporary.newFolder())
            }
        }
    }
}
