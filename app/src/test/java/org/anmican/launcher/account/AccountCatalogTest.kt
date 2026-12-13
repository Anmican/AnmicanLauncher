package org.anmican.launcher.account

import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AccountCatalogTest {
    @Test fun selectionSurvivesRenamingAndClearsWhenSelectedAccountIsRemoved() {
        val accounts = AccountCatalog().saveOffline(null, "Alex").saveOffline(null, "Steve")
        val (alex, steve) = accounts.entries
        assertNotEquals(alex.id, steve.id)
        assertNull(accounts.selected)

        val selected = accounts.select(alex.id).saveOffline(alex.id, " Alex2 ")
        assertEquals(alex.copy(name = "Alex2"), selected.selected)
        assertEquals(steve, selected.select(steve.id).selected)
        assertEquals(selected.selected, selected.remove(steve.id).selected)
        assertNull(selected.remove(alex.id).selected)
    }

    @Test fun pendingCleanupSurvivesReloadAndIsCancelledByNewLogin() {
        val account = LauncherAccount("a".repeat(32), "Alex", AccountType.MICROSOFT)
        val removed = AccountCatalog().saveMicrosoft(account).select(account.id).remove(account.id)
        val json = kotlinx.serialization.json.Json
        val restored = json.decodeFromString<AccountCatalog>(json.encodeToString(removed))
        assertNull(restored.selected)
        assertEquals(emptyList<LauncherAccount>(), restored.entries)
        assertEquals(setOf(account.id), restored.remove(account.id).pendingCredentialDeletes)
        assertEquals(emptySet<String>(), restored.saveMicrosoft(account).pendingCredentialDeletes)
    }

    @Test fun rejectsBlankAndDuplicateNames() {
        val accounts = AccountCatalog().saveOffline(null, "Alex")
        assertThrows(IllegalArgumentException::class.java) { accounts.saveOffline(null, " ") }
        assertThrows(IllegalArgumentException::class.java) { accounts.saveOffline(null, " Alex ") }
        val missing = assertThrows(InvalidInput::class.java) { accounts.select("missing") }
        assertEquals(R.string.account_does_not_exist, missing.reason)
        assertEquals(R.string.duplicate_offline_name, accounts.offlineNameError(null, "Alex"))
        assertEquals(R.string.enter_a_valid_player_name, accounts.offlineNameError(null, " "))
    }
}
