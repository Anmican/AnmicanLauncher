package org.anmican.launcher.game

import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.natives.NativePackageManifest
import org.anmican.launcher.components.natives.NativePackagesMissing
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.game.launch.JvmArguments
import org.anmican.launcher.utils.FileLeaseBusyException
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
        val missing = assertFailsWith<NativePackagesMissing> { storage.select(version) }
        assertEquals(listOf("net.java.dev.jna:jna:5.19.1-mojang"), missing.requirements)

        val jnaResult = storage.importArchive(
            archive(
                listOf(
                    spec("JNA 5.19.1", "net.java.dev.jna:jna", "libjnidispatch.so", listOf("5.17.0", "5.19.1", "5.19.1-mojang"), group = null, salt = 3),
                ),
            ).inputStream(),
        )
        val lwjglCore = lwjglResult.imported[0]
        val freetype = lwjglResult.imported[1]
        val jna = jnaResult.imported.single()

        val selection = storage.select(version)
        assertEquals(listOf(lwjglCore.id, freetype.id, jna.id), selection.ids)
        val loaded = storage.loadSelected(selection.ids)
        assertEquals(selection, loaded)
        val args = JvmArguments.forAndroid(loaded, Path.of("extract"), "apk!/lib/libanmican_sdl_input.so")
        assertTrue("-Dorg.lwjgl.librarypath=${lwjglCore.directory}:${freetype.directory}" in args)
        assertTrue("-Dorg.lwjgl.freetype.libname=${freetype.file}" in args)
        assertTrue("-Djna.boot.library.path=${jna.directory}" in args)
        assertTrue(args.none { it.startsWith("-Dorg.lwjgl.shaderc.libname") })

        storage.acquireForLaunch(jna).use {
            assertFailsWith<FileLeaseBusyException> { storage.remove(jna.id) }
        }
        storage.remove(jna.id)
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
                    spec("JNA 5.19.1", "net.java.dev.jna:jna", "libjnidispatch.so", listOf("5.19.1-mojang"), group = null, salt = 12),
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
        val selection = storage.select(version)
        assertEquals(lwjglCore.file, selection.libraryPath("org.lwjgl:lwjgl"))
        assertEquals(newFreetype.file, selection.libraryPath("org.lwjgl:lwjgl-freetype"))
        val loaded = storage.loadSelected(selection.ids)
        assertEquals(selection, loaded)
        val args = JvmArguments.forAndroid(loaded, Path.of("extract"), "apk!/lib/libanmican_sdl_input.so")
        assertTrue("-Dorg.lwjgl.librarypath=${lwjglCore.directory}:${newFreetype.directory}" in args)
        assertTrue("-Dorg.lwjgl.freetype.libname=${newFreetype.file}" in args)
        storage.acquireForLaunch(lwjglCore).close()
        storage.acquireForLaunch(newFreetype).close()
    }

    @Test fun reimportingSameBinaryRefreshesMetadataInPlace() {
        val storage = RuntimeNativePackages(temporary.root.toPath(), 30)
        val first = storage.importArchive(
            archive(
                listOf(spec("JNA 5.19.1", "net.java.dev.jna:jna", "libjnidispatch.so", listOf("5.19.1"), group = null, salt = 21)),
            ).inputStream(),
        )
        val second = storage.importArchive(
            archive(
                listOf(spec("JNA 5.19.1", "net.java.dev.jna:jna", "libjnidispatch.so", listOf("5.17.0", "5.19.1", "5.19.1-mojang"), group = null, salt = 21)),
            ).inputStream(),
        )
        assertEquals(1, storage.installed().size)
        assertEquals(first.imported.single().id, second.imported.single().id)
        assertEquals(listOf("5.17.0", "5.19.1", "5.19.1-mojang"), storage.installed().single().record.compatibleVersions)
    }

    @Test fun rejectsInvalidOrCorruptArchivesAtomically() {
        val storage = RuntimeNativePackages(temporary.root.toPath(), 30)
        val valid = spec("LWJGL Core 3.4.3", "org.lwjgl:lwjgl", "liblwjgl.so", listOf("3.4.3"), group = null, salt = 31)
        val jna = spec("JNA 5.19.1", "net.java.dev.jna:jna", "libjnidispatch.so", listOf("5.19.1-mojang"), group = null, salt = 32)
        assertFailsWith<IllegalStateException> {
            storage.importArchive(archive(listOf(valid, jna), corruptIndex = 1).inputStream())
        }
        assertTrue(storage.installed().isEmpty())

        assertFailsWith<IllegalArgumentException> {
            storage.importArchive(
                archive(
                    listOf(
                        spec("Unknown", "com.example:bad", "libbad.so", listOf("1.0.0"), group = null, salt = 33),
                    ),
                ).inputStream(),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            storage.importArchive(
                archive(
                    listOf(
                        spec("Wrong Path", "org.lwjgl:lwjgl", "libwrong.so", listOf("3.4.3"), group = null, salt = 34),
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
                            "net.java.dev.jna:jna",
                            "libjnidispatch.so",
                            listOf("5.19.1"),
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

    @Test fun bundledArchiveNamesFilterAndSortZipEntries() {
        assertEquals(
            listOf("jna-5.19.1-android-arm64.zip", "lwjgl-3.4.3-android-arm64.zip"),
            RuntimeNativePackages.bundledArchiveNames(
                arrayOf("README.txt", "lwjgl-3.4.3-android-arm64.zip", "../escape.zip", "jna-5.19.1-android-arm64.zip", "dir/a.zip"),
            ),
        )
        assertTrue(RuntimeNativePackages.bundledArchiveNames(null).isEmpty())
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
