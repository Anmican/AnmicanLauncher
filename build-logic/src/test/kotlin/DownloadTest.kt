package org.anmican.launcher.build

import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class DownloadTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun fallbackReplacesCorruptCacheOnlyAfterValidation() {
        val destination = temporary.newFile("archive.zip").apply { writeText("old corrupt cache") }
        val expected = sha256Of(temporary.newFile("expected").apply { writeText("valid") })
        val attempts = listOf<(File) -> Unit>(
            { it.writeText("wrong release") },
            { assertEquals("old corrupt cache", destination.readText()); it.writeText("valid") },
        )
        VerifiedDownload.obtain(destination, expected, false, attempts)
        assertEquals("valid", destination.readText())
        assertTrue(temporary.root.listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test
    fun failedAttemptsKeepCacheAndPreserveAllFailureCauses() {
        val destination = temporary.newFile("archive.zip").apply { writeText("old") }
        val failure = assertThrows(IOException::class.java) {
            VerifiedDownload.obtain(
                destination,
                "a".repeat(64),
                false,
                listOf(
                    { throw IOException("direct failure") },
                    { it.writeText("bad hash") },
                ),
            )
        }
        assertEquals(2, failure.suppressed.size)
        val message = failure.message!!
        assertTrue(message.contains("direct failure"))
        assertTrue(message.contains("SHA-256 mismatch"))
        assertTrue(message.contains("a".repeat(64)))
        assertTrue(message.contains(sha256Of(temporary.newFile().apply { writeText("bad hash") })))
        assertEquals("old", destination.readText())
        assertTrue(temporary.root.listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test
    fun identicalMismatchesAreDisplayedOnceWithBothCausesRetained() {
        val destination = temporary.root.resolve("archive.zip")
        val failure = assertThrows(IOException::class.java) {
            VerifiedDownload.obtain(
                destination,
                "a".repeat(64),
                false,
                listOf({ it.writeText("wrong") }, { it.writeText("wrong") }),
            )
        }
        assertEquals(1, failure.message!!.lines().count { it == "SHA-256 mismatch" })
        assertEquals(2, failure.suppressed.size)
        assertTrue(!destination.exists())
    }

    @Test
    fun validOfflineCacheDoesNotInvokeNetwork() {
        val cached = temporary.newFile().apply { writeText("valid") }
        VerifiedDownload.obtain(
            cached,
            sha256Of(cached).uppercase(),
            true,
            listOf({ error("Network must not run") }),
        )
    }

    @Test
    fun assetSelectionUsesAssetObjectRatherThanNestedUploaderUrls() {
        val json =
            """{"assets":[{"name":"other.zip","url":"other"},{"name":"driver.zip","url":"expected","uploader":{"url":"wrong"}}]}"""
        assertEquals("expected", findGitHubReleaseAssetUrl(json, "driver.zip"))
        assertThrows(IllegalStateException::class.java) {
            findGitHubReleaseAssetUrl(json, "missing.zip")
        }
    }

    @Test
    fun lateModuleDeclarationsConfigureArchiveLocationAndReleaseUrl() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val download = project.githubComponent("driver", "downloadDriver", "owner/repo", "vulkan")
        val spec = project.extensions.getByName("driver") as GitHubArtifact
        spec.ref.set("v1")
        spec.filename.set("driver.zip")
        spec.sha256.set("a".repeat(64))
        val task = download.get()
        assertEquals(
            "https://github.com/owner/repo/releases/download/v1/driver.zip",
            task.sourceUrl,
        )
        assertEquals(project.file(".cache/vulkan/driver.zip"), task.archive.get().asFile)
        spec.ref.set("v2")
        assertTrue(task.sourceUrl.contains("/v2/"))
    }

    @Test
    fun offlineReuseRechecksContentAndRejectsSameSizeCorruptArchive() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val download = project.githubComponent("driver", "downloadDriver", "owner/repo", "vulkan")
        val spec = project.extensions.getByName("driver") as GitHubArtifact
        spec.ref.set("v1")
        spec.filename.set("driver.zip")
        val cached = project.file(".cache/vulkan/driver.zip")
        cached.parentFile.mkdirs()
        cached.writeText("good")
        spec.sha256.set(sha256Of(cached))
        val task = download.get()
        task.offline.set(true)
        task.download()
        val timestamp = cached.lastModified()
        cached.writeText("evil")
        cached.setLastModified(timestamp)
        assertThrows(GradleException::class.java) { task.download() }
        assertEquals("evil", cached.readText())
        assertArrayEquals(arrayOf(cached.name), cached.parentFile.list())
    }

    @Test
    fun cacheFilenameCannotEscapeComponentDirectory() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val download = project.githubComponent("driver", "downloadDriver", "owner/repo", "vulkan")
        val spec = project.extensions.getByName("driver") as GitHubArtifact
        spec.ref.set("v1")
        spec.filename.set("../escape.zip")
        spec.sha256.set("a".repeat(64))
        val task = download.get()
        assertThrows(Exception::class.java) { task.archive.get() }
    }
}
