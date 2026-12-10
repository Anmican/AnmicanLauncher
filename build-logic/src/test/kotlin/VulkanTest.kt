package org.anmican.launcher.build

import groovy.json.JsonOutput
import org.gradle.api.Task
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class VulkanTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun Task.dependencies() = taskDependencies.getDependencies(this).map { it.name }.toSet()

    private fun elf(defined: Boolean = true, machine: Int = 183): ByteArray =
        ByteArray(288).also { bytes ->
            byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1).copyInto(bytes)
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            data.putShort(0x12, machine.toShort()); data.putLong(0x28, 64)
            data.putShort(0x3a, 64); data.putShort(0x3c, 3)
            data.putInt(132, 11); data.putLong(152, 256); data.putLong(160, 24)
            data.putInt(168, 2); data.putLong(184, 24)
            data.putLong(216, 280); data.putLong(224, 5)
            data.putInt(256, 1); bytes[260] = 0x11; data.putShort(262, if (defined) 1 else 0)
            byteArrayOf(0, 72, 77, 73, 0).copyInto(bytes, 280)
        }

    private fun archive(entries: Map<String, ByteArray>): File = temporary.newFile().apply {
        ZipOutputStream(outputStream()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
    }

    @Test
    fun onlyDefinedAarch64HalObjectIdentifiesDriver() {
        assertTrue(TurnipElf.isUsableDriver(TurnipElf.parse(elf())))
        assertFalse(TurnipElf.isUsableDriver(TurnipElf.parse(elf(defined = false))))
        assertFalse(TurnipElf.isUsableDriver(TurnipElf.parse(elf(machine = 40))))
        val corrupt = elf().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(0x28, Long.MAX_VALUE)
        }
        assertNull(TurnipElf.parse(corrupt))
    }

    @Test
    fun standaloneArtifactContainsOnlyDeclaredDriver() {
        val metadata = JsonOutput.toJson(mapOf("libraryName" to "vulkan.so"))
        val declared = elf()
        val source = archive(
            mapOf(
                "vulkan.so" to declared,
                "extra.so" to (elf() + byteArrayOf(1)),
                "meta.json" to metadata.toByteArray(),
            ),
        )
        val output = temporary.newFolder()
        TurnipArchive.stage(source, output)
        assertEquals(listOf(VulkanLayout.TURNIP_DRIVER), output.list()?.toList())
        assertArrayEquals(declared, File(output, VulkanLayout.TURNIP_DRIVER).readBytes())
    }

    @Test
    fun flattenedDuplicateLibrariesAreRejected() {
        val source = archive(mapOf("a/vulkan.so" to elf(), "b/vulkan.so" to elf()))
        assertThrows(IllegalArgumentException::class.java) {
            TurnipArchive.stage(source, temporary.newFolder())
        }
    }

    @Test
    fun pluginStagesTurnipAndAdrenotoolsIndependentlyOfLinkernsbypass() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        project.pluginManager.apply(LibVulkanPlugin::class.java)
        val commit = "b".repeat(40)
        project.turnip(tag = "v1", assetName = "turnip.zip", sha256 = "a".repeat(64))
        project.adrenotools(commit = commit, sha256 = "a".repeat(64))
        assertEquals(
            "turnip.zip",
            (project.tasks.getByName("downloadTurnip") as DownloadGitHubTask).filename.get(),
        )
        val adrenotools =
            project.tasks.getByName("downloadAdrenotoolsArchive") as DownloadGitHubTask
        assertEquals("adrenotools-$commit.tar.gz", adrenotools.filename.get())
        assertEquals(
            "https://codeload.github.com/Anmican/libadrenotools/tar.gz/$commit",
            adrenotools.sourceUrl,
        )
        assertEquals(setOf("downloadTurnip"), project.tasks.getByName("stageTurnip").dependencies())
        assertEquals(
            setOf("downloadAdrenotoolsArchive"),
            project.tasks.getByName("stageAdrenotools").dependencies(),
        )
        assertEquals(
            setOf("stageAdrenotools"),
            project.tasks.getByName("stageAdrenotoolsLicenses").dependencies(),
        )
        assertNull(project.tasks.findByName("downloadLinkernsbypassArchive"))
    }

    @Test
    fun bundledTurnipIncludesDigestMatchingPackagedBytes() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val input = project.file("driver.so").apply { writeText("test driver") }
        val stage = project.tasks.register("stageDriver", StageBundledTurnipTask::class.java).get()
        stage.driverFile.set(input)
        stage.outputDir.set(project.layout.buildDirectory.dir("driver-assets"))

        stage.prepare()

        val output = stage.outputDir.get().asFile
        val driver = output.resolve(VulkanLayout.TURNIP_DRIVER)
        assertArrayEquals(input.readBytes(), driver.readBytes())
        assertEquals(sha256Of(driver), output.resolve("${driver.name}.sha256").readText())
    }
}
