package org.anmican.launcher.version

import java.security.MessageDigest
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.utils.FileLease
import org.anmican.launcher.utils.FileLeaseBusyException
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstanceLockTest : StringResourceTest() {
    @get:Rule val temp = TemporaryFolder()

    @Test fun instanceLockHonorsExistingKey() {
        val dir = temp.root.toPath()
        val key = MessageDigest.getInstance("SHA-256").digest("version:test".toByteArray())
            .joinToString("") { "%02x".format(it) }
        FileLease.acquire(dir.resolve("component-locks/$key"), false, "busy").use {
            val error = runCatching { acquireInstanceLock(dir, "test").close() }.exceptionOrNull()
            assertTrue(error is FileLeaseBusyException)
            acquireInstanceLock(dir, "other").close()
        }
        acquireInstanceLock(dir, "test").close()
    }
}
