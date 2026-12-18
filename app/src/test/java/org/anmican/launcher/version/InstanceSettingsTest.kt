package org.anmican.launcher.version

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.game.GameSettingsData
import org.anmican.launcher.game.GarbageCollector
import org.anmican.launcher.game.InstanceGameSettingsData
import org.anmican.launcher.game.MemoryPolicy
import org.anmican.launcher.game.PreTouchPolicy
import org.anmican.launcher.settings.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstanceSettingsTest : StringResourceTest() {
    @get:Rule val temp = TemporaryFolder()

    private class Source<T>(initial: T) : DataStore<T> {
        override val data = MutableStateFlow(initial)
        override suspend fun updateData(transform: suspend (T) -> T): T =
            transform(data.value).also { data.value = it }
    }

    @Test fun followsChangesIndependentlyEvenWhenValuesMatch() = runBlocking {
        val global = Source(SettingsData())
        val local = Source(InstanceSettingsData(game = InstanceGameSettingsData(memory = MemoryPolicy.Auto)))
        val instance = InstanceSettings(local)
        // Supply the application store without Android initialization in this JVM test.
        val store = Settings::class.java.getDeclaredField("dataStore").apply { isAccessible = true }
        val previous = store.get(null)
        store.set(null, global)
        val changes = GameSettings(instance).data.produceIn(this)
        try {
            assertEquals(MemoryPolicy.Auto, changes.receive().memory)
            global.updateData { it.copy(game = GameSettingsData(
                MemoryPolicy.Fixed(4096), GarbageCollector.G1GC, PreTouchPolicy.On)) }
            val updated = changes.receive()
            assertEquals(MemoryPolicy.Auto, updated.memory)
            assertEquals(GarbageCollector.G1GC, updated.garbageCollector)
            assertEquals(PreTouchPolicy.On, updated.preTouch)
            instance.updateData { it.copy(game = it.game.copy(memory = null, preTouch = PreTouchPolicy.Version)) }
            val cleared = changes.receive()
            assertNull(instance.data.first().game.memory)
            assertEquals(MemoryPolicy.Fixed(4096), cleared.memory)
            assertEquals(PreTouchPolicy.Version, cleared.preTouch)
            instance.updateData { it.copy(game = InstanceGameSettingsData()) }
            assertEquals(InstanceSettingsData(), instance.data.first())
            assertEquals(global.data.value.game, changes.receive())
        } finally {
            changes.cancel()
            store.set(null, previous)
        }
    }

    @Test fun resolvingDoesNotModifyEitherInput() {
        val game = GameSettingsData(memory = MemoryPolicy.Fixed(4096),
            autoShowKeyboard = true, sidePaddingPx = 80)
        val local = InstanceGameSettingsData(preTouch = PreTouchPolicy.Off)
        assertEquals(game.copy(preTouch = PreTouchPolicy.Off), GameSettings.resolve(local, game))
        assertNull(local.memory)
        assertEquals(PreTouchPolicy.Version, game.preTouch)
    }

    @Test fun failedTransformPropagatesAndKeepsOverrides() = runBlocking {
        val local = Source(InstanceSettingsData(game = InstanceGameSettingsData(memory = MemoryPolicy.Auto)))
        val instance = InstanceSettings(local)
        val failure = java.io.IOException("failed")
        val result = runCatching { instance.updateData { throw failure } }
        assertSame(failure, result.exceptionOrNull())
        assertEquals(MemoryPolicy.Auto, instance.data.first().game.memory)
    }

    @Test fun instanceStoreLeavesOnlyJsonAfterRepeatedOpens() = runBlocking {
        val dir = temp.newFolder()
        val path = dir.toPath()
        val explicit = InstanceSettingsData(game = InstanceGameSettingsData(memory = MemoryPolicy.Auto))
        try {
            val store = InstanceSettings.get(path)
            assertEquals(InstanceSettingsData(), store.data.first())
            assertTrue(dir.list()!!.isEmpty())
            store.updateData { explicit }
            repeat(2) {
                InstanceSettings.close(path)
                assertEquals(explicit, InstanceSettings.get(path).data.first())
                assertEquals(listOf(".anmican.json"), dir.list()!!.toList())
            }
        } finally {
            InstanceSettings.close(path)
        }
    }

    @Test fun missingFileInheritsAndExplicitDefaultsSurviveRename() = runBlocking {
        val dir = temp.newFolder()
        val file = dir.resolve(".anmican.json")
        val job = SupervisorJob()
        val store = DataStoreFactory.create(serializer = InstanceSerializer,
            scope = CoroutineScope(Dispatchers.IO + job)) { file }
        val explicit = InstanceSettingsData(game = InstanceGameSettingsData(MemoryPolicy.Auto, GarbageCollector.VERSION, PreTouchPolicy.Version))
        try {
            assertEquals(InstanceSettingsData(), store.data.first())
            store.updateData { explicit }
        } finally {
            job.cancelAndJoin()
        }
        val renamed = temp.root.resolve("renamed")
        assertTrue(dir.renameTo(renamed))
        renamed.resolve(file.name).inputStream().use { assertEquals(explicit, InstanceSerializer.readFrom(it)) }
    }

    @Test fun onlyExplicitGameOverridesAreSerialized() = runBlocking {
        val value = InstanceSettingsData(game = InstanceGameSettingsData(memory = MemoryPolicy.Auto))
        val output = java.io.ByteArrayOutputStream()
        InstanceSerializer.writeTo(value, output)
        assertEquals("""{"game":{"memory":{"type":"auto"}}}""", output.toString("UTF-8"))
        assertEquals(value, InstanceSerializer.readFrom(output.toByteArray().inputStream()))
    }

    @Test fun customJvmArgsSerializeUnderGameAndResetWithInstanceDefaults() = runBlocking {
        val value = InstanceSettingsData(
            game = InstanceGameSettingsData(customJvmArgs = "-Djdk.lang.Process.launchMechanism=FORK"),
        )
        val output = java.io.ByteArrayOutputStream()
        InstanceSerializer.writeTo(value, output)
        assertEquals(
            """{"game":{"customJvmArgs":"-Djdk.lang.Process.launchMechanism=FORK"}}""",
            output.toString("UTF-8"),
        )
        assertEquals(value, InstanceSerializer.readFrom(output.toByteArray().inputStream()))
        val reset = InstanceGameSettingsData()
        assertNull(reset.memory)
        assertNull(reset.garbageCollector)
        assertNull(reset.preTouch)
        assertNull(reset.customJvmArgs)
    }

    @Test fun onlyAnExplicitlyDisabledVanillaCheckNeedsToBeSerialized() = runBlocking {
        val value = InstanceSettingsData(autoCheckVanillaUpdates = false)
        val output = java.io.ByteArrayOutputStream()
        InstanceSerializer.writeTo(value, output)
        assertEquals("""{"autoCheckVanillaUpdates":false}""", output.toString("UTF-8"))
        assertEquals(value, InstanceSerializer.readFrom(output.toByteArray().inputStream()))
        assertTrue(InstanceSerializer.readFrom("{}".byteInputStream()).autoCheckVanillaUpdates)
    }

    @Test fun landscapeReferenceIsOptionalAndPreservesOtherInstanceSettings() = runBlocking {
        val legacy = """{"autoCheckVanillaUpdates":false,"jreId":"java21"}"""
        val before = InstanceSerializer.readFrom(legacy.byteInputStream())
        assertNull(before.landscapeImageId)

        val customized = before.copy(landscapeImageId = "530ee751-d8b1-4d49-954d-2b82f51aa60b")
        val output = java.io.ByteArrayOutputStream()
        InstanceSerializer.writeTo(customized, output)
        val reopened = InstanceSerializer.readFrom(output.toByteArray().inputStream())
        assertEquals(customized, reopened)
        output.reset()
        InstanceSerializer.writeTo(reopened.copy(landscapeImageId = null), output)
        assertEquals(legacy, output.toString("UTF-8"))
    }

    @Test fun emptyAndInvalidConfigurations() = runBlocking {
        val output = java.io.ByteArrayOutputStream()
        InstanceSerializer.writeTo(InstanceSettingsData(), output)
        assertEquals("{}", output.toString("UTF-8"))
        val global = SettingsSerializer.readFrom("""{"game":{}}""".byteInputStream())
        assertEquals(GameSettingsData(), global.game)
        for (bad in listOf("{", """{"game":{"memory":{"type":"fixed","mib":-1}}}""")) {
            try {
                InstanceSerializer.readFrom(bad.byteInputStream())
                fail("Invalid settings accepted")
            } catch (_: CorruptionException) { }
        }
    }
}
