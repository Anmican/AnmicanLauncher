package org.anmican.launcher.ui.settings

import org.anmican.vulkan.KnownVulkanDrivers

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DriverRiskPromptTest {
    @Test fun unknownDriverRequiresConfirmationForEachImport() = runBlocking {
        val prompt = DriverRiskPrompt()
        val driver = KnownVulkanDrivers.Identity("driver.so", "a".repeat(64), null)
        val importing = async(start = CoroutineStart.UNDISPATCHED) { prompt.approveImport(driver) }
        val importRequest = checkNotNull(prompt.request.value)
        assertFalse(importing.isCompleted)
        prompt.respond(importRequest, true)
        assertTrue(importing.await())

        val secondImport = async(start = CoroutineStart.UNDISPATCHED) { prompt.approveImport(driver) }
        val secondRequest = checkNotNull(prompt.request.value)
        prompt.respond(importRequest, true)
        assertFalse(secondImport.isCompleted)
        prompt.respond(secondRequest, false)
        assertFalse(secondImport.await())
        assertNull(prompt.request.value)
    }

    @Test fun knownDriverNeedsNoPrompt() = runBlocking {
        val prompt = DriverRiskPrompt()
        val driver = KnownVulkanDrivers.Identity("driver.so", "b".repeat(64), "source")
        assertTrue(prompt.approveImport(driver))
        assertNull(prompt.request.value)
    }
}
