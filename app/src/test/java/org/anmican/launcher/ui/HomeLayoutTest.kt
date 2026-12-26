package org.anmican.launcher.ui

import java.nio.file.Path
import java.nio.file.Paths
import org.anmican.launcher.R
import org.anmican.launcher.appString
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

        fun title(category: ResourceCategory?, problem: Int) =
            appString(R.string.resource_issue_title, category?.label ?: appString(R.string.game_files), appString(problem))

        assertEquals(title(ResourceCategory.ASSETS, R.string.missing), listOf(issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING)).summaryTitle())
        assertEquals(title(ResourceCategory.ASSETS, R.string.damaged), listOf(issue(ResourceCategory.ASSETS, ResourceProblemKind.CORRUPTED)).summaryTitle())
        assertEquals(
            title(ResourceCategory.ASSETS, R.string.missing_or_damaged),
            listOf(
                issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "a"),
                issue(ResourceCategory.ASSETS, ResourceProblemKind.CORRUPTED, "b"),
            ).summaryTitle(),
        )
        assertEquals(title(ResourceCategory.CLIENT, R.string.missing), listOf(issue(ResourceCategory.CLIENT, ResourceProblemKind.MISSING)).summaryTitle())
        assertEquals(title(ResourceCategory.LIBRARIES, R.string.damaged), listOf(issue(ResourceCategory.LIBRARIES, ResourceProblemKind.CORRUPTED)).summaryTitle())
        assertEquals(title(ResourceCategory.MOD_LOADER, R.string.damaged), listOf(issue(ResourceCategory.MOD_LOADER, ResourceProblemKind.UNREADABLE)).summaryTitle())
        assertEquals(
            title(null, R.string.missing),
            listOf(
                issue(ResourceCategory.CLIENT, ResourceProblemKind.MISSING, "a"),
                issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "b"),
            ).summaryTitle(),
        )
        assertEquals(
            title(null, R.string.missing_or_damaged),
            listOf(
                issue(ResourceCategory.LIBRARIES, ResourceProblemKind.MISSING, "a"),
                issue(ResourceCategory.ASSETS, ResourceProblemKind.CORRUPTED, "b"),
            ).summaryTitle(),
        )

        assertEquals(
            appString(R.string.single_issue_summary, 2, ResourceCategory.ASSETS.label, ResourceProblemKind.MISSING.label),
            formatResourceIssueSummary(
                listOf(
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "a"),
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "b"),
                )
            ),
        )
        assertEquals(
            appString(R.string.category_issue_summary, 2, ResourceCategory.ASSETS.label,
                listOf(ResourceProblemKind.MISSING, ResourceProblemKind.CORRUPTED).joinToString(appString(R.string.list_separator)) {
                    appString(R.string.issue_kind_count, it.label, 1)
                }),
            formatResourceIssueSummary(
                listOf(
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.MISSING, "a"),
                    issue(ResourceCategory.ASSETS, ResourceProblemKind.CORRUPTED, "b"),
                )
            ),
        )
        assertEquals(
            appString(R.string.issue_summary, 3, listOf(
                appString(R.string.issue_category_count, ResourceCategory.LIBRARIES.label, 1),
                appString(R.string.issue_category_count, ResourceCategory.ASSETS.label, 2),
            ).joinToString(appString(R.string.list_separator))),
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
