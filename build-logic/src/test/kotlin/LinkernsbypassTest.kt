package org.anmican.launcher.build

import org.gradle.api.Task
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinkernsbypassTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun Task.dependencies() = taskDependencies.getDependencies(this).map { it.name }.toSet()

    @Test
    fun agpConfigurationAndPrefabHeadersWaitForSourcePreparation() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val commit = "c".repeat(40)
        val debug = project.tasks.register("configureCMakeDebug[arm64-v8a]").get()
        project.pluginManager.apply(LibLinkernsbypassPlugin::class.java)
        project.linkernsbypass(commit = commit, sha256 = "b".repeat(64))
        val release = project.tasks.register("configureCMakeRelWithDebInfo[arm64-v8a]").get()
        val prefab = project.tasks.register("prefabDebugConfigurePackage").get()
        val download =
            project.tasks.getByName("downloadLinkernsbypassArchive") as DownloadGitHubTask
        assertEquals("linkernsbypass-$commit.tar.gz", download.filename.get())
        assertEquals(
            "https://codeload.github.com/bylaws/liblinkernsbypass/tar.gz/$commit",
            download.sourceUrl,
        )
        assertEquals("b".repeat(64), download.expectedSha256.get())
        assertEquals(
            setOf("downloadLinkernsbypassArchive"),
            project.tasks.getByName("stageLinkernsbypass").dependencies(),
        )
        assertEquals(setOf("stageLinkernsbypass"), debug.dependencies())
        assertEquals(setOf("stageLinkernsbypass"), release.dependencies())
        assertEquals(setOf("stageLinkernsbypassHeaders"), prefab.dependencies())
        assertEquals(
            setOf("stageLinkernsbypass"),
            project.tasks.getByName("stageLinkernsbypassHeaders").dependencies(),
        )
        assertEquals(
            setOf("stageLinkernsbypass"),
            project.tasks.getByName("stageLinkernsbypassLicense").dependencies(),
        )
    }
}
