package org.anmican.launcher.ui.versions

import java.nio.file.Path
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
                error = "下载失败：$index，Unable to resolve host \"$host\": No address associated with hostname")
        }
        val log = InstallTaskLog("test")
        assertEquals("4999 个已完成，150 个未完成\n无法解析 Minecraft 资源服务器地址",
            log.failure(DownloadResult(items, false, 0, 0)))
        assertEquals(150, log.failures.values.single().size)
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
