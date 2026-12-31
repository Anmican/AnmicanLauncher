package org.anmican.launcher.build

import org.gradle.api.Task
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun Task.dependencies() = taskDependencies.getDependencies(this).map { it.name }.toSet()

    @Test
    fun sdlAndGlfwUseSeparateVerifiedDownloads() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        project.pluginManager.apply(AppPlugin::class.java)
        val sdl = project.sdl(tag = "v1", assetName = "sdl.zip", sha256 = "a".repeat(64))
        project.glfw(tag = "v2", assetName = "glfw.zip", sha256 = "b".repeat(64))
        val glfw = project.tasks.getByName("stageGlfwNatives") as StageGlfwTask
        assertEquals(setOf("downloadGlfwNatives"), glfw.dependencies())
        assertEquals("glfw.zip", glfw.archive.get().asFile.name)
        assertEquals("https://github.com/Anmican/AndroidGLFW-build/releases/download/v2/glfw.zip", glfw.sourceUrl.get())
        assertEquals(setOf("downloadLwjglNatives"), project.tasks.getByName("stageLwjglNatives").dependencies())
        assertNull(project.tasks.findByName("stageJnaNatives"))
        assertEquals(
            "sdl.zip",
            (project.tasks.getByName("downloadSdlNatives") as DownloadGitHubTask).filename.get(),
        )
        assertEquals(setOf("downloadSdlNatives"), sdl.get().dependencies())
        val aar = project.files(sdl.flatMap { it.aarFile })
        assertEquals(setOf(sdl.get()), aar.buildDependencies.getDependencies(null))
    }
}
