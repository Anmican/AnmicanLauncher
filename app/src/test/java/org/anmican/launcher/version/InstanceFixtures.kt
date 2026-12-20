package org.anmican.launcher.version

import java.nio.file.Files
import kotlinx.coroutines.runBlocking

internal fun InstanceManager.scan() = runBlocking { refresh() }

internal fun InstanceManager.installed() = scan().versions.filter { it.configurationError == null }

internal fun InstanceManager.installation(id: String) =
    runCatching { get(id) }.getOrNull()?.takeIf { it.configurationError == null }

internal fun InstanceManager.createEmpty(id: String) = runBlocking { create(id) {} }

internal fun InstanceManager.renameFixture(id: String, name: String) =
    runBlocking { rename(get(id), name) }

internal fun instanceFixture(id: String, valid: Boolean = true): GameInstance {
    val root = Files.createTempDirectory("game-instance")
    try {
        val instance = InstanceManager(root).createEmpty(id)
        if (valid) instance.save(checkNotNull(GameInstance::class.java.getResource("/version/26.3.json")).readText())
        return instance
    } finally {
        root.toFile().deleteRecursively()
    }
}
