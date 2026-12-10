package org.anmican.launcher.build

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.gradle.api.tasks.Internal
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class ArchivesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun archive(vararg paths: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(bytes).use { tar ->
            paths.forEach { path ->
                val entry = TarArchiveEntry(path).apply { size = 1 }
                tar.putArchiveEntry(entry)
                tar.write(byteArrayOf(1))
                tar.closeArchiveEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun failedExtractionPreservesPreviousOutputAndRemovesStagingFiles() {
        val root = temporary.newFolder("build")
        val output = File(root, "sources").apply { mkdirs() }
        File(output, "old").writeText("previous")
        assertThrows(IllegalArgumentException::class.java) {
            DirectoryOutput.replace(output, root) {
                TarArchives.extract(ByteArrayInputStream(archive("valid", "../escape")), it)
            }
        }
        assertEquals("previous", File(output, "old").readText())
        assertEquals(listOf("sources"), root.list()!!.toList())
        assertFalse(File(root, "escape").exists())
    }

    @Test
    fun successfulReplacementRemovesStaleOutputFiles() {
        val root = temporary.newFolder("build")
        val output = File(root, "sources").apply { mkdirs() }
        File(output, "old").writeText("previous")
        DirectoryOutput.replace(output, root) { File(it, "new").writeText("current") }
        assertEquals(listOf("new"), output.list()!!.toList())
        assertEquals(listOf("sources"), root.list()!!.toList())
    }

    @Test
    fun duplicateTarPathsFailInsteadOfSilentlyOverwriting() {
        assertThrows(IllegalArgumentException::class.java) {
            TarArchives.extract(
                ByteArrayInputStream(archive("same", "same")),
                temporary.newFolder(),
            )
        }
    }

    @Test
    fun outputCannotReplaceBuildRootOrSiblingDirectory() {
        val root = temporary.newFolder("build")
        assertThrows(IllegalArgumentException::class.java) {
            DirectoryOutput.replace(root, root) {}
        }
        assertThrows(IllegalArgumentException::class.java) {
            DirectoryOutput.replace(File(root.parentFile, "outside"), root) {}
        }
    }

    @Test
    fun prepareDirectoryTaskPreservesOldOutputOnFailureAndReplacesOnSuccess() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val task = project.tasks.register("prepareTestOutput", TestPrepareTask::class.java).get()
        // The shared build-root convention must follow a module's custom build directory.
        project.layout.buildDirectory.set(project.file("custom-build"))
        task.outputDir.set(project.layout.buildDirectory.dir("test-assets"))
        val output = task.outputDir.get().asFile.apply { mkdirs() }
        File(output, "old").writeText("previous")
        task.shouldFail = true
        assertThrows(IllegalStateException::class.java) { task.prepare() }
        assertEquals("previous", File(output, "old").readText())
        task.shouldFail = false
        task.prepare()
        assertEquals(listOf("release"), output.list()!!.toList())
        assertEquals("JAVA_VERSION=25", File(output, "release").readText())
    }
}

internal abstract class TestPrepareTask : PrepareDirectoryTask() {
    @get:Internal
    var shouldFail: Boolean = false

    override fun produce(destination: File) {
        if (shouldFail) error("simulated failure")
        File(destination, "release").writeText("JAVA_VERSION=25")
    }
}
