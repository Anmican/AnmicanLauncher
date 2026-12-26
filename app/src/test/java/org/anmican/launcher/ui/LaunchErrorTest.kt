package org.anmican.launcher.ui

import java.nio.file.Path
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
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

    @Test fun accountAndInstanceFailuresUseTheirResourceKeys() {
        val account = LaunchError.from("game", InvalidState(R.string.account_removed)) as LaunchError.General
        assertEquals(appString(R.string.account_removed), account.detail)
        val conflict = org.anmican.launcher.version.InstanceManager.NameOccupiedException()
        assertEquals(appString(R.string.name_already_in_use), conflict.userMessage())
        val failure = InvalidState(R.string.manifest_missing_version, "test-id")
        assertEquals(appString(R.string.manifest_missing_version, "test-id"), failure.userMessage())
    }

    @Test fun generalErrorKeepsFullDetailWithoutParsingIt() {
        val message = "First line\nSecond line"
        assertEquals(LaunchError.General(appString(R.string.launch_preparation_failed), message), LaunchError.from("game", Exception(message)))
    }
}
