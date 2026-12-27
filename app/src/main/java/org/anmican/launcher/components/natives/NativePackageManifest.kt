/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.natives

import kotlinx.serialization.Serializable
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.version.metadata.JNA_ARTIFACT

@Serializable
internal data class NativePackageManifest(
    val schemaVersion: Int,
    val abi: String,
    val minAndroidApi: Int,
    val libraries: List<Library>,
) {
    @Serializable
    data class Library(
        val name: String,
        val artifact: String,
        val path: String,
        val compatibleVersions: List<String>,
        val size: Long,
        val sha256: String,
        val group: Group? = null,
        val replaces: Replaces? = null,
    )

    @Serializable
    data class Group(val name: String, val version: String)

    @Serializable
    data class Replaces(val sha256: List<String>, val reason: String)

    fun validate(deviceApi: Int) {
        require(schemaVersion == SCHEMA_VERSION && abi == ABI && minAndroidApi in MIN_API..deviceApi) {
            appString(R.string.incompatible_native_zip)
        }
        if (libraries.isEmpty()) throw InvalidInput(R.string.no_libraries_in_zip)
        require(libraries.distinctBy { it.artifact }.size == libraries.size &&
            libraries.distinctBy { it.sha256 }.size == libraries.size &&
            libraries.distinctBy { it.path }.size == libraries.size) {
            appString(R.string.duplicate_library_coordinates_in_zip)
        }
        for (library in libraries) {
            validateLibraryFields(
                name = library.name,
                artifact = library.artifact,
                expectedPath = library.path,
                compatibleVersions = library.compatibleVersions,
                size = library.size,
                sha256 = library.sha256,
                group = library.group,
                replaces = library.replaces,
            )
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val ABI = "arm64-v8a"
        const val MIN_API = 21
        const val MAX_LIBRARY = 128L * 1024 * 1024
        private val ARTIFACT = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,149}:[A-Za-z0-9][A-Za-z0-9_.-]{0,149}")
        private val LIBRARY_PATH = Regex("$ABI/lib[A-Za-z0-9_+.-]{1,150}[.]so")
        val VERSION = Regex("[A-Za-z0-9][A-Za-z0-9_.+-]{0,99}")
        val SHA256 = Regex("[a-f0-9]{64}")

        fun validateLibraryFields(
            name: String,
            artifact: String,
            expectedPath: String,
            compatibleVersions: List<String>,
            size: Long,
            sha256: String,
            group: Group?,
            replaces: Replaces?,
        ) {
            if (name.isBlank() || name.length > 160)
                throw InvalidInput(R.string.invalid_native_library_name)
            if (!ARTIFACT.matches(artifact) || artifact == JNA_ARTIFACT ||
                expectedPath == "$ABI/libjnidispatch.so"
            ) throw InvalidInput(R.string.unsupported_native_library_coordinates, artifact)
            if (!LIBRARY_PATH.matches(expectedPath))
                throw InvalidInput(R.string.library_path_does_not_match_coordinates, expectedPath)
            require(compatibleVersions.isNotEmpty() && compatibleVersions.all(VERSION::matches)) {
                appString(R.string.invalid_compatibility_version_in_zip)
            }
            if (size !in 64..MAX_LIBRARY || !SHA256.matches(sha256))
                throw InvalidInput(R.string.invalid_library_size_or_digest, artifact)
            group?.let {
                require(it.name.isNotBlank() && it.name.length <= 80 && it.version.isNotBlank() && it.version.length <= 80) {
                    appString(R.string.invalid_library_group)
                }
            }
            replaces?.let {
                if (it.sha256.isEmpty() || !it.sha256.all(SHA256::matches))
                    throw InvalidInput(R.string.invalid_retirement_list)
                if (it.reason.isBlank() || it.reason.length > 500)
                    throw InvalidInput(R.string.invalid_library_retirement_reason)
            }
        }
    }
}

@Serializable
internal data class InstalledLibraryRecord(
    val schemaVersion: Int,
    val abi: String,
    val minAndroidApi: Int,
    val name: String,
    val artifact: String,
    val filename: String,
    val compatibleVersions: List<String>,
    val size: Long,
    val sha256: String,
    val group: NativePackageManifest.Group? = null,
    val replaces: NativePackageManifest.Replaces? = null,
    val installedAt: Long,
) {
    fun validate(expectedId: String, deviceApi: Int) {
        check(
            schemaVersion == NativePackageManifest.SCHEMA_VERSION &&
                abi == NativePackageManifest.ABI &&
                minAndroidApi in NativePackageManifest.MIN_API..deviceApi,
        ) { appString(R.string.installed_libraries_incompatible_with_this_device) }
        if (sha256 != expectedId) throw InvalidState(R.string.library_record_id_mismatch_import_again)
        NativePackageManifest.validateLibraryFields(
            name = name,
            artifact = artifact,
            expectedPath = "$abi/$filename",
            compatibleVersions = compatibleVersions,
            size = size,
            sha256 = sha256,
            group = group,
            replaces = replaces,
        )
    }
}
