package org.anmican.launcher.game

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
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
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.natives.JnaMavenCentral
import org.anmican.launcher.components.natives.NativeComponentManager
import org.anmican.launcher.components.natives.NativePackageManifest
import org.anmican.launcher.components.natives.NativePackagesMissing
import org.anmican.launcher.version.metadata.NativeRequirements
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.game.launch.JvmArguments
import org.anmican.launcher.utils.FileLeaseBusyException
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.metadata.VersionJson
import org.junit.Assume.assumeTrue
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
        val missing = assertFailsWith<NativePackagesMissing> { storage.select(version.nativeRequirements) }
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

        val selection = storage.select(version.nativeRequirements)
        assertEquals(listOf(lwjglCore.id, freetype.id, jna.id), selection.ids)
        val loaded = storage.loadSelected(selection.ids)
        assertEquals(selection, loaded)
        val args = JvmArguments.forAndroid(loaded, Path.of("extract"), "apk!/lib/libanmican_sdl_input.so")
        assertTrue("-Dorg.lwjgl.librarypath=${lwjglCore.directory}:${freetype.directory}" in args)
        assertTrue(args.none { it.startsWith("-Dorg.lwjgl.freetype.libname=") })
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
        val selection = storage.select(version.nativeRequirements)
        assertEquals(lwjglCore.file, selection.libraryPath("org.lwjgl:lwjgl"))
        assertEquals(newFreetype.file, selection.libraryPath("org.lwjgl:lwjgl-freetype"))
        val loaded = storage.loadSelected(selection.ids)
        assertEquals(selection, loaded)
        val args = JvmArguments.forAndroid(loaded, Path.of("extract"), "apk!/lib/libanmican_sdl_input.so")
        assertTrue("-Dorg.lwjgl.librarypath=${lwjglCore.directory}:${newFreetype.directory}" in args)
        assertTrue(args.none { it.startsWith("-Dorg.lwjgl.freetype.libname=") })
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

    @Test fun bundledArchivesAreOnlyOpenedOnRequestAndCanBeRemoved() = runBlocking<Unit> {
        val root = temporary.root.toPath()
        val bundled = spec("Default", "org.lwjgl:lwjgl", "liblwjgl.so", listOf("3.4.3"), null, salt = 41)
        var opens = 0
        val storage = RuntimeNativePackages(root, 30, { listOf("core.zip") }) {
            opens++
            archive(listOf(bundled)).inputStream()
        }
        val manager = NativeComponentManager(storage, root.resolve("cache"), this)
        assertTrue(manager.state.first { !it.busy }.records.isEmpty())
        assertEquals(0, opens)
        manager.importBundled("core.zip").join()
        assertEquals(bundled.entry.sha256, manager.state.value.records.single().id)
        manager.remove(listOf(bundled.entry.sha256))
        assertTrue(storage.installed().isEmpty())
        assertEquals(1, opens)
        assertTrue(Files.notExists(root.resolve("bundled.json")))
    }

    @Test fun stagedBundlesCoverMinecraftAfterImport() = runBlocking<Unit> {
        val directory = System.getenv("ANMICAN_TEST_NATIVE_ASSETS") ?: return@runBlocking assumeTrue(false)
        val assets = Path.of(directory)
        val names = RuntimeNativePackages.bundledArchiveNames(assets.toFile().list())
        val storage = RuntimeNativePackages(temporary.root.toPath(), 30, { names }) {
            Files.newInputStream(assets.resolve(it))
        }
        val game = VersionJson.parse(checkNotNull(javaClass.getResource("/version/26.3.json")).readText())
        assertEquals(9, assertFailsWith<NativePackagesMissing> { storage.select(game.nativeRequirements) }.requirements.size)
        for (name in names) storage.openBundled(name).use(storage::importArchive)
        if (names.none { it.startsWith("jna-") }) {
            val missing = assertFailsWith<NativePackagesMissing> { storage.select(game.nativeRequirements) }
            assertEquals(listOf("net.java.dev.jna:jna:5.17.0"), missing.requirements)
            if (System.getenv("ANMICAN_TEST_JNA_CENTRAL") == "true") {
                JnaMavenCentral.install(
                    "5.17.0", storage, DownloadSession(temporary.root.toPath().resolve("cache")),
                    useAliyun = System.getenv("ANMICAN_TEST_JNA_ALIYUN") == "true",
                )
            } else {
                return@runBlocking
            }
        }
        val selected = storage.select(game.nativeRequirements)
        assertEquals(null, checkNotNull(selected.jna).record.group)
        assertEquals(8, selected.lwjglDirectories.size)
        assertEquals("libspirv-cross.so", selected.libraryPath("org.lwjgl:lwjgl-spvc").fileName.toString())
        val args = JvmArguments.forAndroid(selected, Path.of("extract"), "apk!/lib/libanmican_sdl_input.so")
        assertTrue(args.none { arg -> listOf("freetype", "openal", "shaderc", "spvc").any {
            arg.startsWith("-Dorg.lwjgl.$it.libname=")
        } })
        selected.all.forEach { storage.acquireForLaunch(it).close() }
        assertEquals(selected.ids, storage.loadSelected(selected.ids).ids)
    }

    @Test fun nativeManagerSharesSnapshotAndRefreshesAfterMutations() = runBlocking<Unit> {
        val root = temporary.root.toPath()
        val storage = RuntimeNativePackages(root.resolve("installed"), 30)
        val manager = NativeComponentManager(storage, root.resolve("cache"), this)
        val game = VersionJson(libraries = listOf(VersionJson.Library(name = "net.java.dev.jna:jna:5.19.1")))
        assertTrue(manager.state.first { !it.busy }.records.isEmpty())
        val entry = spec("JNA", NativeRequirements.JNA, "libjnidispatch.so", listOf("5.19.1"), null, salt = 50)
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

    @Test fun bundledArchiveNamesFilterAndSortZipEntries() {
        assertEquals(
            listOf("jna-5.19.1-android-arm64.zip", "lwjgl-3.4.3-android-arm64.zip"),
            RuntimeNativePackages.bundledArchiveNames(
                arrayOf("README.txt", "lwjgl-3.4.3-android-arm64.zip", "../escape.zip", "jna-5.19.1-android-arm64.zip", "dir/a.zip"),
            ),
        )
        assertTrue(RuntimeNativePackages.bundledArchiveNames(null).isEmpty())
    }

    @Test fun jnaCatalogResolvesAliasesAndRejectsUnmappedVersions() = runBlocking<Unit> {
        val root = temporary.root.toPath()
        val storage = RuntimeNativePackages(root.resolve("installed"), 30)
        val client = OkHttpClient.Builder().addInterceptor { error("Unexpected JNA request") }.build()
        val downloads = DownloadSession(root.resolve("cache"), engine = DownloadEngine(client, attempts = 1))
        val release = checkNotNull(JnaMavenCentral.releaseFor("5.19.1"))
        assertEquals("net.java.dev.jna:jna:5.19.1", release.maven)
        assertEquals("https://repo.maven.apache.org/maven2/net/java/dev/jna/jna/5.19.1/jna-5.19.1.aar", release.url(useAliyun = false))
        assertEquals("https://maven.aliyun.com/repository/central/net/java/dev/jna/jna/5.19.1/jna-5.19.1.aar",
            release.url(useAliyun = true))
        assertEquals(listOf("5.19.1"), JnaMavenCentral.upstreamVersions)
        assertEquals(listOf("5.17.0", "5.19.1", "5.19.1-mojang"), release.compatibleVersions)
        assertEquals(release, JnaMavenCentral.releaseFor("5.17.0"))
        assertEquals(release, JnaMavenCentral.releaseFor("5.19.1-mojang"))
        val missing = assertFailsWith<IllegalStateException> {
            JnaMavenCentral.install("5.99-mojang", storage, downloads)
        }
        assertTrue("尚无经过验证" in missing.message.orEmpty())
        assertTrue(Files.notExists(downloads.cacheDir))
    }

    @Test fun jnaInstallKeepsExistingZipMetadataForAnIdenticalBinary() {
        val root = temporary.root.toPath()
        val storage = RuntimeNativePackages(root.resolve("installed"), 30)
        val group = NativePackageManifest.Group("Custom", "1")
        val existing = spec(
            "Imported JNA", NativeRequirements.JNA, "libjnidispatch.so",
            listOf("5.99"), group, salt = 17,
        )
        val original = storage.importArchive(archive(listOf(existing)).inputStream()).imported.single()
        val staged = Files.write(root.resolve("downloaded.so"), existing.bytes)
        val library = existing.entry.copy(
            name = "Downloaded JNA", group = null, compatibleVersions = listOf("5.19.1", "5.19.1-mojang"),
        )
        val installed = storage.installMissingJna("5.19.1-mojang", library, 29, staged)
        assertEquals(original.id, installed.id)
        assertEquals(original.record.copy(compatibleVersions = listOf("5.99", "5.19.1", "5.19.1-mojang")), installed.record)
        val game = VersionJson(libraries = listOf(VersionJson.Library(name = "net.java.dev.jna:jna:5.99")))
        assertEquals(installed, storage.select(game.nativeRequirements).jna)
        assertEquals(listOf(installed), storage.installed())
    }

    @Test fun jnaDownloadRejectsHttpErrorsAndIncorrectAarBytes() = runBlocking<Unit> {
        val root = temporary.root.toPath()
        val storage = RuntimeNativePackages(root.resolve("installed"), 30)
        val release = checkNotNull(JnaMavenCentral.releaseFor("5.19.1"))
        // A compatible third-party build must not suppress a requested Maven download.
        val custom = spec("Custom JNA", NativeRequirements.JNA, "libjnidispatch.so",
            release.compatibleVersions, group = null, salt = 42)
        val imported = storage.importArchive(archive(listOf(custom)).inputStream()).imported
        for ((code, useAliyun) in listOf(503 to false, 200 to true)) {
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                assertEquals(release.url(useAliyun), chain.request().url.toString())
                val payload = if (code == 200) ByteArray(release.aar.size.toInt()) else byteArrayOf()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("Test response")
                    .body(payload.toResponseBody())
                    .build()
            }.build()
            val downloads = DownloadSession(root.resolve("cache"), engine = DownloadEngine(client, attempts = 1))
            val error = assertFailsWith<IllegalStateException> {
                JnaMavenCentral.install("5.19.1", storage, downloads, useAliyun)
            }
            assertTrue("下载或校验失败" in error.message.orEmpty())
            assertEquals(imported, storage.installed())
            assertTrue(Files.notExists(downloads.cacheDir.resolve("jna-maven-central").resolve(release.aarName)))
        }
    }

    @Test fun downloadsRealJnaAarAndSelectsItForMinecraft() = runBlocking<Unit> {
        assumeTrue(System.getenv("ANMICAN_TEST_JNA_CENTRAL") == "true")
        val root = temporary.root.toPath()
        val storage = RuntimeNativePackages(root.resolve("installed"), 30)
        val downloads = DownloadSession(root.resolve("cache"))
        val vanilla = VersionJson.parse(checkNotNull(javaClass.getResource("/version/26.3.json")).readText())
        val required = checkNotNull(vanilla.nativeRequirements.jna).version
        assertEquals("5.17.0", required)
        val jna = JnaMavenCentral.install(required, storage, downloads)
        assertEquals(null, jna.record.group)
        assertEquals(listOf("5.17.0", "5.19.1", "5.19.1-mojang"), jna.record.compatibleVersions)
        assertEquals("abc26e994517bcaa3309acdb0a27373864086c7569c89d3087b8626fada9ef06", jna.id)
        val cache = downloads.cacheDir.resolve("jna-maven-central")
        assertTrue(Files.isRegularFile(cache.resolve("jna-5.19.1.aar")))
        assertTrue(Files.notExists(cache.resolve("jna-5.17.0.aar")))
        storage.acquireForLaunch(jna).close()
        val offline = DownloadSession(root.resolve("offline"), engine = DownloadEngine(
            OkHttpClient.Builder().addInterceptor { error("Unexpected duplicate download") }.build(), attempts = 1,
        ))
        assertEquals(jna, JnaMavenCentral.install("5.19.1-mojang", storage, offline, useAliyun = true))
        assertEquals(listOf(jna), storage.installed())
        for (version in listOf(required, "5.19.1", "5.19.1-mojang")) {
            val jnaOnly = VersionJson(libraries = listOf(VersionJson.Library(name = "${NativeRequirements.JNA}:$version")))
            val selection = storage.select(jnaOnly.nativeRequirements)
            val args = JvmArguments.forAndroid(selection, Path.of("extract"), "apk!/lib/libanmican_sdl_input.so")
            assertEquals(listOf(jna.id), selection.ids)
            assertTrue("-Djna.boot.library.path=${jna.directory}" in args)
        }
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
