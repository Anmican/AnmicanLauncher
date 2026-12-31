package org.anmican.launcher.build

import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun lwjglDslConfiguresGitHubDownload() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        project.pluginManager.apply(AppPlugin::class.java)
        project.lwjglNatives(
            tag = "2026.12.30",
            assetName = "lwjgl-android-arm64.zip",
            sha256 = "a".repeat(64),
        )
        val lwjgl = project.tasks.getByName("downloadLwjglNatives") as DownloadGitHubTask
        assertEquals("lwjgl-android-arm64.zip", lwjgl.filename.get())
        assertEquals(
            "https://github.com/Anmican/AndroidLWJGL-build/releases/download/2026.12.30/lwjgl-android-arm64.zip",
            lwjgl.sourceUrl,
        )
        assertEquals("a".repeat(64), lwjgl.expectedSha256.get())
    }

    @Test
    fun stageUsesPublishedArchive() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        project.registerBundledNatives()
        project.lwjglNatives("2026.12.30", "lwjgl-android-arm64.zip", "a".repeat(64))
        val download = project.tasks.getByName("downloadLwjglNatives") as DownloadGitHubTask
        val stage = project.tasks.getByName("stageLwjglNatives") as StageLwjglTask
        assertEquals(setOf(download), stage.taskDependencies.getDependencies(stage))
        assertEquals(download.archive.get().asFile, stage.archive.get().asFile)
    }

    @Test
    fun stagesSeriesAndSharedLibrariesWithoutChangingPaths() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val elf = byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1).copyOf(20).apply { this[18] = 0xb7.toByte() }
        val libraries = listOf(
            "lwjgl/3.3/liblwjgl.so", "lwjgl/3.4/liblwjgl.so",
            "lwjgl/3.3/liblwjgl_tinyfd.so", "lwjgl/3.4/liblwjgl_tinyfd.so",
            "libjemalloc.so", "libopenal.so",
        )
        val archive = temporary.newFile()
        ZipOutputStream(archive.outputStream()).use { zip ->
            for (name in libraries + "licenses/freetype/docs/FTL.TXT") {
                zip.putNextEntry(ZipEntry(name))
                zip.write(elf)
                zip.closeEntry()
            }
        }
        val task = project.tasks.register("stage", StageLwjglTask::class.java).get()
        task.archive.set(archive)
        task.outputDir.set(project.layout.buildDirectory.dir("output"))
        task.prepare()
        val assets = task.outputDir.get().asFile.resolve("assets")
        val files = assets.walk().filter { it.isFile }.map { it.relativeTo(assets).invariantSeparatorsPath }.toSet()
        assertEquals(libraries.map { "natives/$it" }.toSet() + "licenses/lwjgl/freetype/docs/FTL.TXT", files)
    }
}
