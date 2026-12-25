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
    fun bundledTurnipStagesDriverWithoutSha256Sidecar() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val input = project.file("driver.so").apply { writeText("test driver") }
        val stage = project.tasks.register("stageDriver", StageBundledTurnipTask::class.java).get()
        stage.driverFile.set(input)
        stage.outputDir.set(project.layout.buildDirectory.dir("driver-assets"))

        stage.prepare()

        val output = stage.outputDir.get().asFile
        val driver = output.resolve(VulkanLayout.TURNIP_DRIVER)
        assertArrayEquals(input.readBytes(), driver.readBytes())
        assertEquals(listOf(VulkanLayout.TURNIP_DRIVER), output.list()?.toList())
    }

    @Test
    fun bundledManifestIncludesEnabledEntriesAndHandlesEmpty() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val jreFile = project.file("jre25-android-arm64.tar.zst").apply { writeText("jre") }
        val nativeFile = project.file("lwjgl-3.4.3.zip").apply { writeText("lwjgl") }
        val driverFile = project.file("libvulkan_freedreno.so").apply { writeText("driver") }

        val full = project.tasks.register("stageFullManifest", StageBundledManifestTask::class.java).get()
        full.jreArchive.set(jreFile)
        full.nativeArchives.from(nativeFile)
        full.vulkanDriver.set(driverFile)
        full.outputDir.set(project.layout.buildDirectory.dir("full-manifest"))
        full.prepare()

        val fullJson = groovy.json.JsonSlurper().parse(
            full.outputDir.get().asFile.resolve("bundled-manifest.json")
        ) as Map<*, *>
        val jreList = fullJson["jre"] as List<*>
        val nativeList = fullJson["natives"] as List<*>
        val vulkanList = fullJson["vulkan"] as List<*>
        assertEquals(1, jreList.size)
        val jreEntry = jreList.single() as Map<*, *>
        assertEquals("jre25-android-arm64", jreEntry["id"])
        assertEquals("jre/jre25-android-arm64.tar.zst", jreEntry["asset"])
        assertEquals(sha256Of(jreFile), jreEntry["sha256"])

        assertEquals(1, nativeList.size)
        val nativeEntry = nativeList.single() as Map<*, *>
        assertEquals("lwjgl-3.4.3.zip", nativeEntry["id"])
        assertEquals("natives/lwjgl-3.4.3.zip", nativeEntry["asset"])
        assertEquals(sha256Of(nativeFile), nativeEntry["sha256"])

        assertEquals(1, vulkanList.size)
        val vulkanEntry = vulkanList.single() as Map<*, *>
        assertEquals("turnip", vulkanEntry["id"])
        assertEquals(VulkanLayout.TURNIP_DRIVER, vulkanEntry["asset"])
        assertEquals(sha256Of(driverFile).take(16), vulkanEntry["version"])

        val empty = project.tasks.register("stageEmptyManifest", StageBundledManifestTask::class.java).get()
        empty.outputDir.set(project.layout.buildDirectory.dir("empty-manifest"))
        empty.prepare()
        val emptyJson = groovy.json.JsonSlurper().parse(
            empty.outputDir.get().asFile.resolve("bundled-manifest.json")
        ) as Map<*, *>
        assertTrue((emptyJson["jre"] as List<*>).isEmpty())
        assertTrue((emptyJson["natives"] as List<*>).isEmpty())
        assertTrue((emptyJson["vulkan"] as List<*>).isEmpty())
    }
}
