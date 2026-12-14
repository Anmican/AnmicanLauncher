package org.anmican.launcher.version

import org.anmican.launcher.ui.versions.VersionInstallUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstanceOperationTest {
    @Test fun installationAndBothRenameTargetsAreBusy() {
        val state = VersionInstallUiState(activeInstance = "install", managingInstances = setOf("old", "new"))
        assertTrue(state.isBusy("Install"))
        assertTrue(state.isBusy("OLD"))
        assertTrue(state.isBusy("new"))
        assertFalse(state.isBusy("other"))
        assertFalse(state.copy(managingInstances = emptySet()).isBusy("old"))
    }
}
