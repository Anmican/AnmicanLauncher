package org.anmican.launcher.version

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.anmican.launcher.version.files.AssetIndex
import org.anmican.launcher.version.metadata.MinecraftJson
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionManifest

class MinecraftJsonTest : org.anmican.launcher.StringResourceTest() {
    @Test
    fun `版本清单忽略未知字段并接受缺失和空字段`() {
        val manifest = MinecraftJson.decodeFromString(
            VersionManifest.serializer(),
            """{
                "future": true,
                "latest": {"release": "26.3", "future": []},
                "versions": [{"id": "26.3", "url": null, "time": "ignored"}]
            }""",
        )
        assertEquals("26.3", manifest.latest?.release)
        assertNull(manifest.latest?.snapshot)
        val version = manifest.versions!!.single()
        assertEquals("26.3", version.id)
        assertNull(version.url)
        assertNull(version.sha1)
    }

    @Test
    fun `版本嵌套库规则和资源索引使用生成的序列化器`() {
        val version = MinecraftJson.decodeFromString(
            VersionJson.serializer(),
            """{"id":"26.3","libraries":[{
                "name":"example:lib:1", "future":{},
                "downloads":{"artifact":{"path":"lib.jar","size":123,"future":true}},
                "rules":[{"action":"allow","os":{"name":"linux","future":0},
                          "features":{"is_demo_user":false},"future":null}]
            }]}""",
        )
        val library = version.libraries!!.single()
        assertEquals(123L, library.downloads?.artifact?.size)
        assertEquals("linux", library.rules?.single()?.os?.name)
        assertEquals(false, library.rules?.single()?.features?.get("is_demo_user"))
        val index = MinecraftJson.decodeFromString(
            AssetIndex.serializer(),
            """{"objects":{"sound.ogg":{"hash":"abc","size":456,"future":0}},"future":true}""",
        )
        assertEquals(AssetIndex.AssetObject("abc", 456L), index.objects?.get("sound.ogg"))
    }

    @Test
    fun `本地版本保留原文且损坏文件返回空`() {
        val dir = Files.createTempDirectory("anmican-json-test")
        try {
            val text = checkNotNull(javaClass.getResource("/version/26.3.json")).readText()
                .replaceFirst("{", """{ "future": { "keep": true },""")
            InstanceManager(dir).createEmpty("26.3").save(text)
            assertEquals(text, Files.readString(InstanceManager(dir).get("26.3").jsonPath))
            assertEquals("26.3", InstanceManager(dir).get("26.3").requireVersion().id)
            assertNull(InstanceManager(dir).installation("missing"))
            Files.writeString(InstanceManager(dir).get("26.3").jsonPath, "{")
            assertNull(InstanceManager(dir).installation("26.3"))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
