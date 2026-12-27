package org.anmican.launcher.game

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.natives.NativeComponentManager
import org.anmican.launcher.components.natives.NativePackageManifest
import org.anmican.launcher.components.natives.NativePackagesMissing
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.game.launch.JvmArguments
import org.anmican.launcher.version.metadata.VersionJson
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class RuntimeNativePackagesTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    private val version = VersionJson(
        libraries = listOf(
            VersionJson.Library(name = "org.lwjgl:lwjgl:3.4.3-mojang"),
            VersionJson.Library(name = "org.lwjgl:lwjgl:3.4.3:natives-linux"),
            VersionJson.Library(name = "org.lwjgl:lwjgl-freetype:3.4.3-mojang-2.15.0"),
            VersionJson.Library(name = "org.lwjgl:lwjgl-freetype:3.4.3-mojang-2.15.0:natives-linux"),
            VersionJson.Library(name = "net.java.dev.jna:jna:5.19.1-mojang"),
        ),
    )

    @Test fun matchesDeclaredArtifactsAndKeepsLibrariesLeasedDuringLaunch() {
        val storage = RuntimeNativePackages(temporary.root.toPath(), 30)
        val lwjglGroup = NativePackageManifest.Group("LWJGL", "3.4.3")
        val lwjglResult = storage.importArchive(
            archive(
                listOf(
                    spec("LWJGL Core 3.4.3", "org.lwjgl:lwjgl", "liblwjgl.so", listOf("3.4.3", "3.4.3-mojang"), lwjglGroup, salt = 1),
                    spec("FreeType 2.15.0", "org.lwjgl:lwjgl-freetype", "libfreetype.so", listOf("3.4.3", "3.4.3-mojang-2.15.0"), lwjglGroup, salt = 2),
                ),
            ).inputStream(),
        )
        val lwjglCore = lwjglResult.imported[0]
        val freetype = lwjglResult.imported[1]

        val selection = storage.select(version.nativeRequirements)
        assertEquals(listOf(lwjglCore.id, freetype.id), selection.ids)
        val loaded = storage.loadSelected(selection.ids)
        assertEquals(selection, loaded)
        val args = JvmArguments.nativePackageArguments(loaded, null)
        assertTrue("-Dorg.lwjgl.librarypath=${lwjglCore.directory}:${freetype.directory}" in args)
        assertTrue(args.none { it.startsWith("-Dorg.lwjgl.freetype.libname=") })
        assertTrue(args.none { it.startsWith("-Djna.boot.library.path=") })
        assertTrue(args.none { it.startsWith("-Dorg.lwjgl.shaderc.libname") })

        storage.verifyForLaunch(lwjglCore)
        storage.remove(lwjglCore.id)
        assertFailsWith<IllegalStateException> { storage.loadSelected(selection.ids) }
    }

    @Test fun partialGroupHotfixSuggestsObsoleteRemovalAndUpdatesSelection() {
        val storage = RuntimeNativePackages(temporary.root.toPath(), 30)
        val lwjglGroup = NativePackageManifest.Group("LWJGL", "3.4.3")
        val initial = storage.importArchive(
            archive(
                listOf(
                    spec("LWJGL Core 3.4.3", "org.lwjgl:lwjgl", "liblwjgl.so", listOf("3.4.3", "3.4.3-mojang"), lwjglGroup, salt = 10),
                    spec("FreeType 2.14.3", "org.lwjgl:lwjgl-freetype", "libfreetype.so", listOf("3.4.3"), lwjglGroup, salt = 11),
                ),
            ).inputStream(),
        )
        val lwjglCore = initial.imported[0]
        val oldFreetype = initial.imported[1]
        assertTrue(initial.replacements.isEmpty())

        val hotfix = storage.importArchive(
            archive(
                listOf(
                    spec(
                        name = "FreeType 2.15.0",
                        artifact = "org.lwjgl:lwjgl-freetype",
                        filename = "libfreetype.so",
                        compatibleVersions = listOf("3.4.3", "3.4.3-mojang-2.15.0"),
                        group = lwjglGroup,
                        replaces = NativePackageManifest.Replaces(
                            sha256 = listOf(oldFreetype.id),
                            reason = "FreeType 2.14.3 存在安全漏洞",
                        ),
                        salt = 13,
                    ),
                ),
            ).inputStream(),
        )
        val newFreetype = hotfix.imported.single()
        assertEquals(1, hotfix.replacements.size)
        val suggestion = hotfix.replacements.single()
        assertEquals(oldFreetype.id, suggestion.obsolete.id)
        assertEquals(newFreetype.id, suggestion.replacedBy.id)
        assertEquals("FreeType 2.14.3 存在安全漏洞", suggestion.reason)

        storage.remove(oldFreetype.id)
        val selection = storage.select(version.nativeRequirements)
        assertEquals(lwjglCore.file, selection.libraryPath("org.lwjgl:lwjgl"))
        assertEquals(newFreetype.file, selection.libraryPath("org.lwjgl:lwjgl-freetype"))
        val loaded = storage.loadSelected(selection.ids)
        assertEquals(selection, loaded)
        val args = JvmArguments.nativePackageArguments(loaded, null)
        assertTrue("-Dorg.lwjgl.librarypath=${lwjglCore.directory}:${newFreetype.directory}" in args)
        assertTrue(args.none { it.startsWith("-Dorg.lwjgl.freetype.libname=") })
        storage.verifyForLaunch(lwjglCore)
        storage.verifyForLaunch(newFreetype)
    }

    @Test fun reimportingSameBinaryRefreshesMetadataInPlace() {
        val storage = RuntimeNativePackages(temporary.root.toPath(), 30)
        val first = storage.importArchive(
            archive(
                listOf(spec("STB 3.4.3", "org.lwjgl:lwjgl-stb", "liblwjgl_stb.so", listOf("3.4.3"), group = null, salt = 21)),
            ).inputStream(),
        )
        val second = storage.importArchive(
            archive(
                listOf(spec("STB 3.4.3", "org.lwjgl:lwjgl-stb", "liblwjgl_stb.so", listOf("3.4.2", "3.4.3", "3.4.3-mojang"), group = null, salt = 21)),
            ).inputStream(),
        )
        assertEquals(1, storage.installed().size)
        assertEquals(first.imported.single().id, second.imported.single().id)
        assertEquals(listOf("3.4.2", "3.4.3", "3.4.3-mojang"), storage.installed().single().record.compatibleVersions)
    }

    @Test fun rejectsInvalidOrCorruptArchivesAtomically() {
        val storage = RuntimeNativePackages(temporary.root.toPath(), 30)
        val valid = spec("LWJGL Core 3.4.3", "org.lwjgl:lwjgl", "liblwjgl.so", listOf("3.4.3"), group = null, salt = 31)
        val stb = spec("STB 3.4.3", "org.lwjgl:lwjgl-stb", "liblwjgl_stb.so", listOf("3.4.3-mojang"), group = null, salt = 32)
        assertFailsWith<IllegalStateException> {
            storage.importArchive(archive(listOf(valid, stb), corruptIndex = 1).inputStream())
        }
        assertTrue(storage.installed().isEmpty())

        assertFailsWith<IllegalArgumentException> {
            storage.importArchive(
                archive(
                    listOf(
                        spec("Unknown", "com.example:bad:1", "libbad.so", listOf("1.0.0"), group = null, salt = 33),
                    ),
                ).inputStream(),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            storage.importArchive(
                archive(
                    listOf(
                        spec("Wrong Path", "org.lwjgl:lwjgl", "../libwrong.so", listOf("3.4.3"), group = null, salt = 34),
                    ),
                ).inputStream(),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            storage.importArchive(
                archive(
                    listOf(
                        spec(
                            "Empty Replaces",
                            "org.lwjgl:lwjgl-stb",
                            "liblwjgl_stb.so",
                            listOf("3.4.3"),
                            group = null,
                            replaces = NativePackageManifest.Replaces(emptyList(), "empty"),
                            salt = 35,
                        ),
                    ),
                ).inputStream(),
            )
        }
        assertTrue(storage.installed().isEmpty())
    }

    @Test fun newLwjglModuleIsRequiredEvenBeforeItsManifestIsImported() {
        val storage = RuntimeNativePackages(temporary.root.toPath(), 30)
        val extra = spec("Extra", "org.lwjgl:lwjgl-extra", "libcustom.so", listOf("1"), null, salt = 40)
        val game = VersionJson(libraries = listOf(
            VersionJson.Library(name = "org.lwjgl:lwjgl-extra:1:natives-linux"),
            VersionJson.Library(name = "org.lwjgl:lwjgl-vulkan:1"),
            VersionJson.Library(name = "net.java.dev.jna:jna-platform:1"),
        ))
        assertEquals(listOf("org.lwjgl:lwjgl-extra:1"),
            assertFailsWith<NativePackagesMissing> { storage.select(game.nativeRequirements) }.requirements)
        storage.importArchive(archive(listOf(extra)).inputStream())
        assertEquals("libcustom.so", storage.select(game.nativeRequirements).all.single().record.filename)
        val other = VersionJson(libraries = listOf(VersionJson.Library(name = "org.lwjgl:lwjgl-extra:2:natives-linux")))
        assertFailsWith<NativePackagesMissing> { storage.select(other.nativeRequirements) }
    }

    @Test fun bundledNativeArchivesSyncIncrementallyAndMarkBundled() = runBlocking<Unit> {
        val root = temporary.root.toPath()
        val userRoot = root.resolve("user")
        val bundledRoot = root.resolve("bundled")
        val bundled = spec("Default", "org.lwjgl:lwjgl", "liblwjgl.so", listOf("3.4.3"), null, salt = 41)
        val zipBytes = archive(listOf(bundled))
        var opens = 0
        val asset = org.anmican.launcher.components.bundled.BundledNativeAsset("core.zip", "natives/core.zip", "sha-1")
        val storage = RuntimeNativePackages(userRoot, 30, bundledRoot)
        val manager = NativeComponentManager(
            storage = storage,
            scope = this,
            bundledRoot = bundledRoot,
            bundledAssets = listOf(asset),
            openBundledAsset = {
                opens++
                zipBytes.inputStream()
            },
            deviceApi = 30,
        )
        val loaded = manager.state.first { !it.busy }.records
        assertEquals(1, loaded.size)
        assertEquals(bundled.entry.sha256, loaded.single().id)
        assertTrue(loaded.single().bundled)
        assertEquals(1, opens)
        assertEquals(listOf(bundled.entry.sha256), storage.loadSelected(listOf(bundled.entry.sha256)).ids)

        // Second startup with same manifest skips unpacking completely.
        val manager2 = NativeComponentManager(
            storage = storage,
            scope = this,
            bundledRoot = bundledRoot,
            bundledAssets = listOf(asset),
            openBundledAsset = {
                opens++
                zipBytes.inputStream()
            },
            deviceApi = 30,
        )
        assertEquals(1, manager2.state.first { !it.busy }.records.size)
        assertEquals(1, opens)
    }

    @Test fun nativeManagerSharesSnapshotAndRefreshesAfterMutations() = runBlocking<Unit> {
        val root = temporary.root.toPath()
        val storage = RuntimeNativePackages(root.resolve("installed"), 30)
        val manager = NativeComponentManager(storage, this)
        val game = VersionJson(libraries = listOf(VersionJson.Library(name = "org.lwjgl:lwjgl:3.4.3:natives-linux")))
        assertTrue(manager.state.first { !it.busy }.records.isEmpty())
        val entry = spec("LWJGL", "org.lwjgl:lwjgl", "liblwjgl.so", listOf("3.4.3"), null, salt = 50)
        manager.importArchive {
            assertTrue(manager.state.value.busy)
            archive(listOf(entry)).inputStream()
        }
        val snapshot = manager.state.value.records
        repeat(3) {
            assertTrue(snapshot === manager.state.first().records)
            assertEquals(entry.entry.sha256, snapshot.single().id)
            assertEquals(listOf(entry.entry.sha256), manager.prepareForLaunch(game.nativeRequirements).ids)
        }
        manager.remove(listOf(entry.entry.sha256))
        assertTrue(manager.state.value.records.isEmpty())
        assertFailsWith<NativePackagesMissing> { manager.prepareForLaunch(game.nativeRequirements) }
        assertFailsWith<IllegalStateException> { manager.importArchive { error("failed") } }
        assertTrue(!manager.state.value.busy)
    }

    @Test fun dispatchIsBundledAndCannotBeImported() {
        val storage = RuntimeNativePackages(temporary.root.toPath(), 30)
        val jna = spec("JNA", "net.java.dev.jna:jna", "libjnidispatch.so", listOf("5.19.1"), null, salt = 51)
        assertFailsWith<IllegalArgumentException> {
            storage.importArchive(archive(listOf(jna)).inputStream())
        }
        assertTrue(storage.installed().isEmpty())
        for ((version, major) in listOf("5.12.1" to 6, "5.13.0" to 6, "5.14.0" to 7, "5.19.1-mojang" to 7)) {
            val game = VersionJson(libraries = listOf(VersionJson.Library(name = "net.java.dev.jna:jna:$version")))
            val selection = storage.select(game.nativeRequirements)
            assertTrue(selection.ids.isEmpty())
            assertEquals(major, JnaDispatch.major(checkNotNull(game.jnaVersion)))
            val directory = temporary.root.toPath().resolve("jna/$major")
            val args = JvmArguments.nativePackageArguments(selection, directory)
            assertTrue("-Djna.boot.library.path=$directory" in args)
            assertTrue("-Djna.nosys=true" in args && "-Djna.noclasspath=true" in args)
        }
        assertFailsWith<IllegalArgumentException> { JnaDispatch.major("4.5.2") }
    }

    private data class EntrySpec(
        val entry: NativePackageManifest.Library,
        val bytes: ByteArray,
    )

    private fun spec(
        name: String,
        artifact: String,
        filename: String,
        compatibleVersions: List<String>,
        group: NativePackageManifest.Group?,
        replaces: NativePackageManifest.Replaces? = null,
        salt: Byte,
    ): EntrySpec {
        val elf = ByteArray(64)
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1).copyInto(elf)
        elf[16] = 3
        elf[18] = 0xb7.toByte()
        elf[60] = salt
        val hash = MessageDigest.getInstance("SHA-256").digest(elf).joinToString("") { "%02x".format(it) }
        return EntrySpec(
            entry = NativePackageManifest.Library(
                name = name,
                artifact = artifact,
                path = "arm64-v8a/$filename",
                compatibleVersions = compatibleVersions,
                size = elf.size.toLong(),
                sha256 = hash,
                group = group,
                replaces = replaces,
            ),
            bytes = elf,
        )
    }

    private fun archive(specs: List<EntrySpec>, corruptIndex: Int? = null): ByteArray {
        val manifest = NativePackageManifest(
            schemaVersion = 1,
            abi = "arm64-v8a",
            minAndroidApi = 29,
            libraries = specs.map { it.entry },
        )
        return ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(Json.encodeToString(NativePackageManifest.serializer(), manifest).encodeToByteArray())
                zip.closeEntry()
                specs.forEachIndexed { index, item ->
                    val payload = item.bytes.copyOf()
                    if (corruptIndex == index) payload[63] = (payload[63].toInt() xor 1).toByte()
                    zip.putNextEntry(ZipEntry(item.entry.path))
                    zip.write(payload)
                    zip.closeEntry()
                }
            }
        }.toByteArray()
    }
}
