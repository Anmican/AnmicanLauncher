package org.anmican.launcher.components.vulkan

import org.anmican.launcher.components.common.CheckState
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeOutcome
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.vulkan.VulkanProbe
import org.junit.Assert.*
import org.junit.Test

class VulkanOutcomeTest {
    private val caps = VulkanProbe.Caps(false, "GPU", "1.1", "", "",
        listOf(VulkanProbe.Requirement("1.2", "api", true, false)))

    @Test fun completedProbeIsDifferentFromExecutionError() {
        assertEquals(ProbeOutcome.INCOMPATIBLE, caps.toProbeResult().outcome)
        assertEquals(ProbeOutcome.FAILED, caps.copy(error = "无法读取").toProbeResult().outcome)
        assertEquals(ProbeOutcome.PASSED, caps.copy(ok = true, requirements = emptyList()).toProbeResult().outcome)
    }

    @Test fun oldAndNewReportsRemainUnselectable() {
        for (outcome in listOf(ProbeOutcome.FAILED, ProbeOutcome.INCOMPATIBLE)) {
            val record = ComponentRecord("system", "系统", VulkanDetails(VulkanSource.SYSTEM),
                probe = ProbeRecord(outcome, environment = "A", report = caps.report()))
            assertEquals(CheckState.INCOMPATIBLE, record.effectiveState("A"))
            assertEquals(CheckState.STALE, record.effectiveState("B"))
            assertFalse(record.canUse("A"))
        }
    }
}
