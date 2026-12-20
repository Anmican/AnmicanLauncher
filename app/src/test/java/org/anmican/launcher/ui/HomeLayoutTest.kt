package org.anmican.launcher.ui

import java.nio.file.Path
import java.nio.file.Paths
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.ui.home.formatResourceIssueSummary
import org.anmican.launcher.ui.home.swipeChoices
import org.anmican.launcher.version.instanceFixture
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.files.ResourceCategory
import org.anmican.launcher.version.files.ResourceProblemKind
import org.anmican.launcher.version.files.ResourceVerificationIssue
import org.anmican.launcher.version.files.summaryTitle
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLayoutTest : StringResourceTest() {
    @Test fun swipeKeepsLibraryOrderAndSkipsUnavailableInstances() {
        val versions = listOf("B", "broken", "A").map {
            instanceFixture(it, it != "broken")
        }
        assertEquals(listOf("B", "A"), swipeChoices(versions).map { it.id })
        assertEquals(emptyList<GameInstance>(), swipeChoices(emptyList()))
    }

    @Test fun titleProgressTracksScrollInBothDirections() {
        assertEquals(0f, collapseFraction(0, 0), 0f)
        assertEquals(1f, collapseFraction(200, 100), 0f)
        assertEquals(.5f, collapseFraction(65, 200), .001f)
        assertEquals(0f, collapseFraction(0, 200), 0f)
    }

    @Test fun resourceIssuesProduceFriendlySummaryTitlesAndDetails() {
        fun issue(category: ResourceCategory, kind: ResourceProblemKind, name: String = "file") =
            ResourceVerificationIssue(category, kind, Path.of(name), name, kind.label)

        assertEquals("游戏资源缺失", listOf(issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING)).summaryTitle())
        assertEquals("游戏资源损坏", listOf(issue(ResourceCategory.ASSETS, ResourceProblemKind.CORRUPTED)).summaryTitle())
        assertEquals(
            "游戏资源缺失或损坏",
            listOf(
                issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "a"),
                issue(ResourceCategory.ASSETS, ResourceProblemKind.CORRUPTED, "b"),
            ).summaryTitle(),
        )
        assertEquals("客户端文件缺失", listOf(issue(ResourceCategory.CLIENT, ResourceProblemKind.MISSING)).summaryTitle())
        assertEquals("游戏依赖库损坏", listOf(issue(ResourceCategory.LIBRARIES, ResourceProblemKind.CORRUPTED)).summaryTitle())
        assertEquals("模组加载器文件损坏", listOf(issue(ResourceCategory.MOD_LOADER, ResourceProblemKind.UNREADABLE)).summaryTitle())
        assertEquals(
            "游戏文件缺失",
            listOf(
                issue(ResourceCategory.CLIENT, ResourceProblemKind.MISSING, "a"),
                issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "b"),
            ).summaryTitle(),
        )
        assertEquals(
            "游戏文件缺失或损坏",
            listOf(
                issue(ResourceCategory.LIBRARIES, ResourceProblemKind.MISSING, "a"),
                issue(ResourceCategory.ASSETS, ResourceProblemKind.CORRUPTED, "b"),
            ).summaryTitle(),
        )

        assertEquals(
            "共发现 2 项游戏资源缺失，点击「修复此版本」可重新下载缺失或损坏的文件。",
            formatResourceIssueSummary(
                listOf(
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "a"),
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "b"),
                )
            ),
        )
        assertEquals(
            "共发现 2 项游戏资源问题（缺失 1 项、损坏 1 项），点击「修复此版本」可重新下载缺失或损坏的文件。",
            formatResourceIssueSummary(
                listOf(
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "a"),
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.CORRUPTED, "b"),
                )
            ),
        )
        assertEquals(
            "共发现 3 项问题（游戏依赖库 1 项、游戏资源 2 项），点击「修复此版本」可重新下载缺失或损坏的文件。",
            formatResourceIssueSummary(
                listOf(
                    issue(ResourceCategory.LIBRARIES, ResourceProblemKind.MISSING, "lib.jar"),
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "a"),
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.CORRUPTED, "b"),
                )
            ),
        )
    }
}
