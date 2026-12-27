package org.anmican.launcher.build

import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NativesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun lwjglDslConfiguresGitHubDownload() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        project.pluginManager.apply(AppPlugin::class.java)
        project.lwjglNatives(
            tag = "3.4.3-android.3",
            assetName = "lwjgl-3.4.3-android-arm64.zip",
            sha256 = "a".repeat(64),
        )
        val lwjgl = project.tasks.getByName("downloadLwjglNatives") as DownloadGitHubTask
        assertEquals("lwjgl-3.4.3-android-arm64.zip", lwjgl.filename.get())
        assertEquals(
            "https://github.com/Anmican/AndroidLWJGL-build/releases/download/3.4.3-android.3/lwjgl-3.4.3-android-arm64.zip",
            lwjgl.sourceUrl,
        )
        assertEquals("a".repeat(64), lwjgl.expectedSha256.get())
    }

    @Test
    fun bundleNativesPropertyDefaultsToTrueAndRejectsInvalidValues() {
        fun projectWithProperty(content: String? = null) = temporary.newFolder().let { dir ->
            if (content != null) File(dir, "gradle.properties").writeText(content)
            ProjectBuilder.builder().withProjectDir(dir).build()
        }

        assertTrue(projectWithProperty().bundleNativesEnabled())
        assertFalse(projectWithProperty("bundleNatives=false\n").bundleNativesEnabled())
        assertTrue(projectWithProperty("bundleNatives=true\n").bundleNativesEnabled())
        assertThrows(IllegalArgumentException::class.java) {
            projectWithProperty("bundleNatives=yes\n").bundleNativesEnabled()
        }
    }

    @Test
    fun stagesLwjglArchiveUnderNativesDirectory() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val lwjgl = project.file("lwjgl-3.4.3-android-arm64.zip").apply { writeText("lwjgl zip") }
        val stage = project.tasks.register("stageNatives", StageBundledNativesTask::class.java).get()
        stage.lwjglArchive.set(lwjgl)
        stage.outputDir.set(project.layout.buildDirectory.dir("natives-assets"))

        stage.prepare()

        val output = stage.outputDir.get().asFile
        val stagedLwjgl = output.resolve("natives/lwjgl-3.4.3-android-arm64.zip")
        assertTrue(stagedLwjgl.isFile)
        assertArrayEquals(lwjgl.readBytes(), stagedLwjgl.readBytes())
    }
}
