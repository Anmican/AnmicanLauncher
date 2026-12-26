package org.anmican.launcher.version

import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.R
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.StringResourceTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.*

class InstanceManagerTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun directoryDefinesIdentityAndRenameInvalidatesOldReferences() = runBlocking {
        val manager = InstanceManager(temporary.root.toPath())
        assertNull(manager.instances.value)
        manager.refresh()
        assertEquals(emptyList(), manager.instances.value)
        val old = manager.create("Z") {}
        assertFalse(old.launchable)
        assertNotNull(old.configurationError)
        assertSame(old, manager.get("Z"))
        manager.create("B") {}
        val renamed = manager.rename(old, "A")
        assertEquals(listOf("A", "B"), manager.instances.value!!.map { it.id })
        assertSame(renamed, manager.get("A"))
        assertNotSame(old, renamed)
        val replacement = manager.create("Z") {}
        assertFailsWith<IllegalStateException> { manager.delete(old) }
        assertFailsWith<IllegalStateException> { manager.rename(old, "X") }
        assertFailsWith<IllegalStateException> { old.settings.updateData { it } }
        assertFailsWith<IllegalStateException> { old.readVersionJson() }
        assertFailsWith<IllegalStateException> { old.save("{}") }
        assertSame(replacement, manager.get("Z"))
        manager.delete(renamed)
        assertFailsWith<IllegalStateException> { renamed.settings.data.first() }
        assertFalse(Files.exists(renamed.directory))
    }

    @Test fun refreshReplacesInactiveInstancesAndIncludesDirectoriesWithInvalidNames() = runBlocking {
        val manager = InstanceManager(temporary.root.toPath())
        val previous = manager.create("test") {}
        Files.createDirectory(manager.versions.resolve(" leading"))
        manager.refresh()
        assertNotSame(previous, manager.get("test"))
        assertFailsWith<IllegalStateException> { previous.settings.data.first() }
        val invalid = manager.get(" leading")
        assertFalse(invalid.launchable)
        assertNotNull(invalid.configurationError)
        manager.delete(invalid)
        assertFalse(Files.exists(invalid.directory))
    }

    @Test fun installingIsHiddenUntilCompleteAndFailedCreationRollsBack() = runBlocking {
        val manager = InstanceManager(temporary.root.toPath())
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val installation = async {
            manager.create("pending") {
                started.complete(Unit)
                finish.await()
            }
        }
        started.await()
        manager.refresh()
        assertTrue(manager.instances.value!!.isEmpty())
        assertFailsWith<InstanceManager.NameOccupiedException> { manager.create("PENDING") {} }
        finish.complete(Unit)
        assertSame(installation.await(), manager.get("pending"))
        assertFailsWith<IllegalArgumentException> {
            manager.create("failed") {
                Files.writeString(it.directory.resolve("partial"), "partial")
                throw IllegalArgumentException("failed")
            }
        }
        assertFalse(Files.exists(manager.instanceDir("failed")))
        assertEquals(listOf("pending"), manager.instances.value!!.map { it.id })
    }

    @Test fun corruptVanillaDoesNotFallBackToLegacyOrMaskItsErrorWithLoaderConflicts() = runBlocking {
        val manager = InstanceManager(temporary.root.toPath())
        val instance = manager.create("broken") {
            Files.writeString(it.jsonPath, checkNotNull(javaClass.getResource("/version/26.3.json")).readText())
            Files.writeString(it.directory.resolve("vanilla.json"), "{")
            Files.createFile(it.directory.resolve("fabric.json"))
            Files.createFile(it.directory.resolve("neoforge.json"))
        }
        assertFalse(instance.launchable)
        assertNotNull(instance.configurationError)
        assertNotEquals(R.string.multiple_loader_configs, (instance.configurationError as? InvalidInput)?.reason)
    }
}
