package org.anmican.launcher.ui

import java.nio.file.Path
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.natives.NativePackagesMissing
import org.anmican.launcher.version.files.ResourceCategory
import org.anmican.launcher.version.files.ResourceProblemKind
import org.anmican.launcher.version.files.ResourceVerificationException
import org.anmican.launcher.version.files.ResourceVerificationIssue
import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchErrorTest : StringResourceTest() {
    @Test fun repairRetainsInstanceAndAllVerificationIssues() {
        val issues = listOf(ResourceCategory.CLIENT, ResourceCategory.MOD_LOADER).map {
            ResourceVerificationIssue(it, ResourceProblemKind.MISSING, Path.of(it.name), it.name, "missing")
        }
        val error = LaunchError.from("game", ResourceVerificationException(issues)) as LaunchError.ResourceVerification
        assertEquals("game", error.instanceId)
        assertEquals(issues, error.issues)
    }

    @Test fun missingNativePackagesKeepTheirImportRequirements() {
        val required = listOf("org.lwjgl:lwjgl:3.4.3")
        assertEquals(LaunchError.NativePackages(required), LaunchError.from("game", NativePackagesMissing(required)))
    }

    @Test fun generalErrorKeepsFullDetailAndSummarizesFirstLine() {
        val message = "First line\nSecond line"
        assertEquals(LaunchError.General("First line", message), LaunchError.from("game", Exception(message)))
    }
}
