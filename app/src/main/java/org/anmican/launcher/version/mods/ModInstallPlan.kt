/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

internal suspend fun modInstallPlan(
    root: ModVersion,
    target: ModTarget,
    installed: Map<LocalMod, ModrinthFileMatch>,
    includeRequired: Boolean,
    versions: suspend (String) -> List<ModVersion>,
): List<ModVersion> {
    val selected = mutableMapOf<String, ModVersion>()
    val result = mutableListOf<ModVersion>()
    val local = installed.entries.groupBy { it.value.projectId }

    suspend fun visit(id: String, pin: String?, initial: ModVersion? = null) {
        val existing = local[id].orEmpty()
        if (existing.isNotEmpty()) {
            val match = existing.singleOrNull()
            check(match != null && (pin == null || match.value.id == pin)) {
                "实例已有其他版本或重复文件：${existing.joinToString { it.key.jarName }}"
            }
            check(match.key.enabled) { "请在模组管理中启用 ${match.key.jarName}" }
            if (initial == null || !includeRequired) return
        }
        selected[id]?.let {
            check(pin == null || pin == it.id) { "前置版本冲突：$id" }
            return
        }
        check(selected.size < 64) { "前置依赖过多，请检查模组声明" }
        val mod = initial ?: versions(id).firstOrNull {
            it.projectId == id && it.supports(target) && (pin == null || pin == it.id)
        } ?: error("找不到兼容的前置版本：$id")
        selected[id] = mod
        if (includeRequired) {
            for (dependency in mod.dependencies.filter { it.type == "required" }) {
                val project = checkNotNull(dependency.projectId) {
                    "无法自动解析前置：${dependency.fileName ?: dependency.versionId ?: mod.number}"
                }
                visit(project, dependency.versionId)
            }
        }
        if (existing.isEmpty()) result += mod
    }

    visit(root.projectId, root.id, root)
    return result
}
