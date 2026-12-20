package org.anmican.launcher.version

import java.nio.file.Files
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.version.metadata.MinecraftJson
import org.anmican.launcher.version.metadata.VersionJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VersionJsonSerializerTest : StringResourceTest() {
    @get:Rule val temp = TemporaryFolder()

    @Test fun readAndSavePreservesFullRawJsonIncludingExtensions() {
        val source = javaClass.getResource("/version/26.3.json")!!.readText()
        val parsed = VersionJson.parseRaw(source)
        val extended = JsonObject(parsed + ("customExtension" to JsonPrimitive("keep-me")))
        val manager = InstanceManager(temp.root.toPath())
        val instance = manager.createEmpty("vanilla")
        instance.save(extended)
        assertEquals(extended, MinecraftJson.parseToJsonElement(Files.readString(instance.jsonPath)).jsonObject)
        assertEquals(extended, manager.get("vanilla").readVersionJson())
    }

    @Test fun versionJsonViewIsReadOnlyForArguments() {
        val version = VersionJson.parse(javaClass.getResource("/version/26.3.json")!!.readText())
        assertThrows(UnsupportedOperationException::class.java) {
            assertEquals("", MinecraftJson.encodeToString(VersionJson.serializer(), version))
        }
    }
}
