/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.tasks.TaskRegistry
import org.junit.Test

class ModSessionTest : StringResourceTest() {
    private val target = ModTarget("26.4", "fabric")

    @Test
    fun cachedPagesAreScopedAndFailedRefreshKeepsResults() = runBlocking {
        var calls = 0
        val cache = ModSearchCache {
            calls++
            check(calls != 4)
            ModSearchPage(emptyList(), calls)
        }
        val key = ModQuery(target, "", 0)
        val page = cache.load(key)
        assertSame(page, cache.load(key))
        assertEquals(2, cache.load(key.copy(offset = 20)).total)
        assertEquals(3, cache.load(key, true).total)
        assertFailsWith<IllegalStateException> { cache.load(key, true) }
        assertEquals(3, cache.load(key).total)
        assertEquals(5, cache.load(key.copy(text = "iris")).total)
        assertEquals(6, cache.load(key.copy(target = target.copy(loader = "neoforge"))).total)
    }

    @Test
    fun temporaryTasksLeaveHistoryIntact() {
        val tasks = TaskRegistry(historyLimit = 1)
        val previous = tasks.start("previous")
        previous.succeed()
        var cancelled = false
        val active = tasks.startTemporary("mod") { cancelled = true }
        tasks.requestCancel(active.id)
        assertEquals(true, cancelled)
        active.cancelled()
        tasks.startTemporary("mod") {}.succeed()
        tasks.startTemporary("mod") {}.fail("failed")
        assertEquals(listOf(previous.id), tasks.tasks.value.map { it.id })
    }

    private fun version(project: String, id: String, vararg dependencies: ModDependency) = ModVersion(
        id, project, id, "release", "", listOf(target.minecraft), listOf(target.loader),
        files = listOf(ModDownload("$id.jar", "", 1, true, emptyMap())),
        dependencies = dependencies.toList(),
    )

    @Test
    fun resolvesPinnedAndTransitiveDependenciesOnce() = runBlocking {
        val root = version(
            "a", "a1",
            ModDependency("required", "b", "b1"),
            ModDependency("optional", "d"),
            ModDependency("required", "c"),
        )
        val plan = modInstallPlan(root, target, emptyMap(), true) {
            when (it) {
                "b" -> listOf(version("b", "b2"), version("b", "b1", ModDependency("required", "c")))
                "c" -> listOf(version("c", "c1", ModDependency("required", "a")))
                else -> error("Unexpected lookup")
            }
        }
        assertEquals(listOf("c1", "b1", "a1"), plan.toDownload.map { it.id })
        assertTrue(plan.toEnable.isEmpty())
        assertTrue(plan.toDisable.isEmpty())
        assertEquals(
            listOf(root),
            modInstallPlan(root, target, emptyMap(), false) { error("unexpected") }.toDownload,
        )
    }

    @Test
    fun switchesRootAndHandlesDisabledOrOutdatedDependencies() = runBlocking {
        val rootV2 = version("a", "a2", ModDependency("required", "b", "b2"))

        // Root has an older enabled version; dependency has an older enabled version.
        val upgradePlan = modInstallPlan(
            rootV2,
            target,
            mapOf(
                LocalMod("a-1.jar") to ModrinthFileMatch("a", "a1", "1"),
                LocalMod("b-1.jar") to ModrinthFileMatch("b", "b1", "1"),
            ),
            includeRequired = true,
        ) { id ->
            if (id == "b") listOf(version("b", "b2")) else emptyList()
        }
        assertEquals(listOf("b2", "a2"), upgradePlan.toDownload.map { it.id })
        assertEquals(setOf("a-1.jar", "b-1.jar"), upgradePlan.toDisable.map { it.filename }.toSet())
        assertTrue(upgradePlan.toEnable.isEmpty())

        // Exact root and dependency versions already exist locally but are disabled.
        val reenablePlan = modInstallPlan(
            rootV2,
            target,
            mapOf(
                LocalMod("a-2.jar.disabled") to ModrinthFileMatch("a", "a2", "2"),
                LocalMod("a-1.jar") to ModrinthFileMatch("a", "a1", "1"),
                LocalMod("b-2.jar.disabled") to ModrinthFileMatch("b", "b2", "2"),
                LocalMod("b-1.jar") to ModrinthFileMatch("b", "b1", "1"),
            ),
            includeRequired = true,
        ) { error("should not fetch") }
        assertTrue(reenablePlan.toDownload.isEmpty())
        assertEquals(setOf("a-2.jar.disabled", "b-2.jar.disabled"), reenablePlan.toEnable.map { it.filename }.toSet())
        assertEquals(setOf("a-1.jar", "b-1.jar"), reenablePlan.toDisable.map { it.filename }.toSet())

        // Already-enabled compatible dependency is reused untouched.
        val reuseDepPlan = modInstallPlan(
            rootV2,
            target,
            mapOf(LocalMod("b-2.jar") to ModrinthFileMatch("b", "b2", "2")),
            includeRequired = true,
        ) { error("should not fetch") }
        assertEquals(listOf("a2"), reuseDepPlan.toDownload.map { it.id })
        assertTrue(reuseDepPlan.toEnable.isEmpty())
        assertTrue(reuseDepPlan.toDisable.isEmpty())
    }
}
