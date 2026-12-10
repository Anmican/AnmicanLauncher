package org.anmican.launcher.build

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

class JreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun pluginConfiguresUpstreamDownloadAndExposesArchiveWithoutRepackaging() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        project.pluginManager.apply(LibJrePlugin::class.java)
        project.jre(
            tag = "25.0.5.1-android.1",
            assetName = "jre25-android-arm64.tar.zst",
            sha256 = "a".repeat(64),
        )
        val download = project.tasks.getByName(JreLayout.DOWNLOAD_TASK) as DownloadGitHubTask
        assertEquals("jre25-android-arm64.tar.zst", download.filename.get())
        assertEquals(
            "https://github.com/Anmican/AndroidJre-build/releases/download/25.0.5.1-android.1/jre25-android-arm64.tar.zst",
            download.sourceUrl,
        )
        assertEquals("a".repeat(64), download.expectedSha256.get())

        val artifact =
            project.configurations.getByName(JreLayout.ARCHIVE_CONFIGURATION).outgoing.artifacts.single()
        assertEquals("jre25-android-arm64.tar.zst", artifact.file.name)
        assertEquals(
            setOf(JreLayout.DOWNLOAD_TASK),
            artifact.buildDependencies.getDependencies(null).map { it.name }.toSet(),
        )
        assertNull(project.tasks.findByName("unpackJre"))
        assertNull(project.tasks.findByName("stageJreAssets"))
        assertNull(project.tasks.findByName("packageJre"))
    }

    @Test
    fun bundleJrePropertyDefaultsToTrueAndRejectsInvalidValues() {
        fun projectWithProperty(content: String? = null) = temporary.newFolder().let { dir ->
            if (content != null) File(dir, "gradle.properties").writeText(content)
            ProjectBuilder.builder().withProjectDir(dir).build()
        }

        assertTrue(projectWithProperty().bundleJreEnabled())
        assertFalse(projectWithProperty("bundleJre=false\n").bundleJreEnabled())
        assertTrue(projectWithProperty("bundleJre=true\n").bundleJreEnabled())
        assertThrows(IllegalArgumentException::class.java) {
            projectWithProperty("bundleJre=yes\n").bundleJreEnabled()
        }
    }

    @Test
    fun bundledJreStagesArchiveUnderJreDirectory() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val input = project.file("jre25-android-arm64.tar.zst").apply { writeText("test jre archive") }
        val stage = project.tasks.register("stageJre", StageBundledJreTask::class.java).get()
        stage.archiveFile.set(input)
        stage.outputDir.set(project.layout.buildDirectory.dir("jre-assets"))

        stage.prepare()

        val output = stage.outputDir.get().asFile
        val staged = output.resolve("jre/jre25-android-arm64.tar.zst")
        assertTrue(staged.isFile)
        assertArrayEquals(input.readBytes(), staged.readBytes())
    }
}
