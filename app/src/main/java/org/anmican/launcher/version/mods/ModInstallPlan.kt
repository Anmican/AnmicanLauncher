/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import org.anmican.launcher.R
import org.anmican.launcher.appString

internal data class ModInstallPlan(
    val toDownload: List<ModVersion>,
    val toEnable: List<LocalMod>,
    val toDisable: List<LocalMod>,
)

internal suspend fun modInstallPlan(
    root: ModVersion,
    target: ModTarget,
    installed: Map<LocalMod, ModrinthFileMatch>,
    includeRequired: Boolean,
    versions: suspend (String) -> List<ModVersion>,
): ModInstallPlan {
    val selected = mutableMapOf<String, ModVersion>()
    val toDownload = mutableListOf<ModVersion>()
    val toEnable = linkedMapOf<String, LocalMod>()
    val toDisable = linkedMapOf<String, LocalMod>()
    val local = installed.entries.groupBy { it.value.projectId }

    fun markDisable(mods: Iterable<Map.Entry<LocalMod, ModrinthFileMatch>>, exceptFilename: String? = null) {
        for ((mod, _) in mods) {
            if (mod.enabled && mod.filename != exceptFilename) {
                toDisable.putIfAbsent(mod.filename, mod)
            }
        }
    }

    suspend fun visit(id: String, pin: String?, initial: ModVersion? = null) {
        val existing = local[id].orEmpty()
        if (initial != null) {
            val exact = existing.firstOrNull { it.value.id == initial.id }
            if (exact != null) {
                if (!exact.key.enabled) {
                    toEnable.putIfAbsent(exact.key.filename, exact.key)
                    markDisable(existing, exceptFilename = exact.key.filename)
                }
                if (!includeRequired) return
                selected[id] = initial
                for (dependency in initial.dependencies.filter { it.type == "required" }) {
                    val project = checkNotNull(dependency.projectId) {
                        appString(
                            R.string.mod_dependency_unresolved,
                            dependency.fileName ?: dependency.versionId ?: initial.number,
                        )
                    }
                    visit(project, dependency.versionId)
                }
                return
            }
            markDisable(existing)
        } else if (existing.isNotEmpty()) {
            val compatible = existing.filter { pin == null || it.value.id == pin }
            val enabledCompatible = compatible.firstOrNull { it.key.enabled }
            if (enabledCompatible != null) return
            val disabledCompatible = compatible.firstOrNull { !it.key.enabled }
            if (disabledCompatible != null) {
                toEnable.putIfAbsent(disabledCompatible.key.filename, disabledCompatible.key)
                markDisable(existing, exceptFilename = disabledCompatible.key.filename)
                return
            }
            markDisable(existing)
        }

        selected[id]?.let {
            check(pin == null || pin == it.id) { appString(R.string.mod_dependency_conflict, id) }
            return
        }
        check(selected.size < 64) { appString(R.string.mod_too_many_dependencies) }
        val mod = initial ?: versions(id).firstOrNull {
            it.projectId == id && it.supports(target) && (pin == null || pin == it.id)
        } ?: error(appString(R.string.mod_dependency_not_found, id))
        selected[id] = mod
        if (includeRequired) {
            for (dependency in mod.dependencies.filter { it.type == "required" }) {
                val project = checkNotNull(dependency.projectId) {
                    appString(
                        R.string.mod_dependency_unresolved,
                        dependency.fileName ?: dependency.versionId ?: mod.number,
                    )
                }
                visit(project, dependency.versionId)
            }
        }
        toDownload += mod
    }

    visit(root.projectId, root.id, root)
    return ModInstallPlan(
        toDownload = toDownload,
        toEnable = toEnable.values.toList(),
        toDisable = toDisable.values.toList(),
    )
}
