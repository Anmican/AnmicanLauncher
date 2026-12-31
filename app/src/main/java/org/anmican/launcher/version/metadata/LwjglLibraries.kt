/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.metadata

internal object LwjglLibraries {
    private const val CENTRAL = "https://repo.maven.apache.org/maven2/"
    private val versions = mapOf("3.3" to "3.3.3", "3.4" to "3.4.3")
    private val jni = setOf("lwjgl", "lwjgl-opengl", "lwjgl-stb", "lwjgl-tinyfd")

    // Download metadata only. Java bindings in the same series must use the same Core.
    private data class Jar(val size: Long, val sha1: String, val repository: String? = null)

    private val jars = mapOf(
        "lwjgl:3.3.3" to Jar(785029, "29589b5f87ed335a6c7e7ee6a5775f81f97ecb84"),
        "lwjgl-freetype:3.3.3" to Jar(450896, "a0db6c84a8becc8ca05f9dbfa985edc348a824c7"),
        "lwjgl-glfw:3.3.3" to Jar(135546, "efa1eb78c5ccd840e9f329717109b5e892d72f8e"),
        "lwjgl-jemalloc:3.3.3" to Jar(43896, "b543467b7ff3c6920539a88ee602d34098628be5"),
        "lwjgl-openal:3.3.3" to Jar(110586, "daada81ceb5fc0c291fbfdd4433cb8d9423577f2"),
        "lwjgl-opengl:3.3.3" to Jar(929192, "02f6b0147078396a58979125a4c947664e98293a"),
        "lwjgl-stb:3.3.3" to Jar(120283, "25dd6161988d7e65f71d5065c99902402ee32746"),
        "lwjgl-tinyfd:3.3.3" to Jar(13400, "82d755ca94b102e9ca77283b9e2dc46d1b15fbe5"),
        "lwjgl:3.4.3" to Jar(1255440, "7ab5265a73d8a959ed62332d546536ae6be2f0d5"),
        "lwjgl-freetype:3.4.3" to Jar(468438, "d2b12961d44f92860fb1ab501f9c69b7a2975236"),
        "lwjgl-glfw:3.4.3" to Jar(152633, "06ef4a0ab443924a1efb5dd6afdaa7bb25d36b44", CENTRAL),
        "lwjgl-jemalloc:3.4.3" to Jar(48061, "350f317eaf5295b1e53f6664ef5fdeeaaa7dcbf0"),
        "lwjgl-openal:3.4.3" to Jar(154573, "32b52cda5af6937a4e4bd321bdb83082025cb332"),
        "lwjgl-opengl:3.4.3" to Jar(953649, "b81769ee48050f8c71e70839505f350bf9219d90"),
        "lwjgl-sdl:3.4.3" to Jar(989769, "c02146735d6ff70d070c73532b435e5c893a346b"),
        "lwjgl-shaderc:3.4.3" to Jar(153441, "ba9fbc8fc4d50b3e4b436cc958ddb4abdb05867c"),
        "lwjgl-spvc:3.4.3" to Jar(150189, "98e5b5ef5159100b26a169a9aed6c24e820e3eaa"),
        "lwjgl-stb:3.4.3" to Jar(143041, "cdce54785bd3758e44a81f345d6260774d921c78"),
        "lwjgl-tinyfd:3.4.3" to Jar(15925, "6ca8a0675eb70bf5b0bc200e320bfdfb5a3d8139", CENTRAL),
        "lwjgl-vma:3.4.3" to Jar(110265, "816a6ac87f1e447e5346ca0e7a1078353f51fbd6"),
        "lwjgl-vulkan:3.4.3" to Jar(8866042, "ffdaf1898192059f059d66f9fa37e3debcac10e0"),
    )

    val shared = mapOf(
        "lwjgl-openal" to ("openal" to "libopenal.so"),
        "lwjgl-freetype" to ("freetype" to "libfreetype.so"),
        "lwjgl-shaderc" to ("shaderc" to "libshaderc.so"),
        "lwjgl-spvc" to ("spvc" to "libspirv-cross.so"),
        "lwjgl-jemalloc" to ("system.jemalloc" to "libjemalloc.so"),
    )

    private fun series(coordinate: MavenLibrary) =
        coordinate.version.substringBefore('-').substringBeforeLast('.')

    fun resolve(coordinate: MavenLibrary): MavenLibrary {
        if (coordinate.group != "org.lwjgl" || coordinate.extension != "jar") return coordinate
        if (coordinate.artifact != "lwjgl" && !coordinate.artifact.startsWith("lwjgl-")) return coordinate
        val unsafeCore = coordinate.artifact == "lwjgl" && coordinate.classifier == "unsafe"
        if (coordinate.classifier != null && !unsafeCore) return coordinate
        val series = series(coordinate)
        val version = versions[series] ?: return coordinate
        // Keep matching 3.4 JARs and their metadata, including -mojang-2.15.0 for FreeType.
        if (!unsafeCore && series == "3.4" && coordinate.version.substringBefore('-') == version) return coordinate
        return coordinate.copy(version = version, classifier = null)
    }

    fun replacement(original: VersionJson.Library, resolved: MavenLibrary): VersionJson.Library {
        val jar = jars["${resolved.artifact}:${resolved.version}"]
        // Additional modules use the launcher's standard Maven checksum resolution.
        return VersionJson.Library(
            name = "${resolved.key}:${resolved.version}",
            rules = original.rules,
            url = if (jar == null) CENTRAL else jar.repository,
            size = jar?.size,
            sha1 = jar?.sha1,
        )
    }

    fun inApk(coordinate: MavenLibrary): Boolean {
        if (coordinate.group != "org.lwjgl" || coordinate.extension != "jar") return false
        val series = series(coordinate)
        return coordinate.artifact in shared || (series in versions && coordinate.artifact in jni) ||
            (series == "3.4" && coordinate.artifact == "lwjgl-vma")
    }

    fun provided(coordinate: MavenLibrary) = inApk(coordinate) ||
        coordinate.artifact in setOf("lwjgl-glfw", "lwjgl-sdl", "lwjgl-vulkan")
}
