package org.anmican.launcher.ui.versions

import java.nio.file.Path
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.download.*
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.version.InstallTaskLog
import org.junit.Assert.*
import org.junit.Test

class InstallTaskLogTest : StringResourceTest() {
    @Test fun groupsDnsFailuresAndCountsReusedFiles() {
        val host = "resources.download.minecraft.net"
        val items = (0 until 5149).map { index ->
            val item = DownloadItem("https://$host/$index", Path.of("$index"))
            if (index < 4999) DownloadItemResult(item, DownloadItemStatus.Reused)
            else DownloadItemResult(item, DownloadItemStatus.Failed,
                error = "arbitrary diagnostic", failure = java.net.UnknownHostException(host).downloadFailure())
        }
        val log = InstallTaskLog("test")
        val reason = appString(R.string.cannot_resolve_address, appString(R.string.minecraft_asset_server))
        assertEquals(appString(R.string.file_summary, 4999, 150, reason, ""),
            log.failure(DownloadResult(items, false, 0, 0)))
        assertEquals(150, log.failures.values.single().size)
    }

    @Test fun classifiesWrappedFailuresWithoutReadingDiagnostics() {
        val http = java.io.IOException("timeout", HttpStatusException(503))
        assertEquals(DownloadFailure.Http(503), http.downloadFailure())
        assertEquals(DownloadFailure.Timeout, java.net.SocketTimeoutException().downloadFailure())
        assertEquals(DownloadFailure.Connection, java.net.ConnectException().downloadFailure())
        assertNull(java.io.IOException("HTTP 500").downloadFailure())
    }

    @Test fun historiesRemainSeparateUntilAcknowledged() {
        val registry = TaskRegistry()
        val first = InstallTaskLog("same")
        val task = registry.start("安装", first, null)
        repeat(1000) { first.append("文件 $it") }
        task.fail(first.failure("失败"))
        val second = InstallTaskLog("same")
        registry.start("修复", second, null).succeed()
        assertSame(first, registry.tasks.value.first().log)
        assertEquals((0 until 1000).map { "文件 $it" } + "失败", first.lines())
        registry.acknowledge(setOf(task.id))
        assertSame(second, registry.tasks.value.single().log)
    }

    @Test fun revisionIncrementsOnAppendAndFailure() {
        val log = InstallTaskLog("rev-test")
        assertEquals(0, log.revision)
        log.append("line 1")
        val afterAppend = log.revision
        assertTrue(afterAppend > 0)
        log.failure("boom")
        assertTrue(log.revision > afterAppend)
        val afterStringFailure = log.revision
        val failedItem = DownloadItem("https://example.com/a.jar", Path.of("a.jar"))
        log.failure(DownloadResult(listOf(DownloadItemResult(failedItem, DownloadItemStatus.Failed, error = "HTTP 500")), false, 0, 0))
        assertTrue(log.revision > afterStringFailure)
    }
}
