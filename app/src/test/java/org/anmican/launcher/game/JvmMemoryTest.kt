package org.anmican.launcher.game

import kotlin.test.*
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.game.launch.JvmArguments
import org.anmican.launcher.game.launch.JvmMemory
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.utils.DeviceMemory
import org.anmican.launcher.version.metadata.VersionJson
import org.junit.Test

class JvmMemoryTest : StringResourceTest() {
    @Test fun launchSummaryDistinguishesDefaultsAndOverrides() {
        assertEquals("GC=JVM default, PreTouch=JVM default", JvmArguments.memoryOptionsSummary(emptyList()))
        val args = listOf("-XX:+UseZGC", "-XX:+AlwaysPreTouch", "-XX:-UseZGC", "-XX:+UseG1GC", "-XX:-AlwaysPreTouch")
        assertEquals("GC=-XX:+UseG1GC, PreTouch=-XX:-AlwaysPreTouch", JvmArguments.memoryOptionsSummary(args))
    }

    @Test fun onlyAutomaticHeapReadsSwap() {
        val ram = DeviceMemory.Ram(5632, 1800, 300, lowMemory = false)
        val fixed = JvmMemory.resolve(MemoryPolicy.Fixed(3072), ram) { error("unexpected swap read") }
        assertEquals(3072, fixed.maximumMb)
        val auto = JvmMemory.resolve(MemoryPolicy.Auto, ram) { 1024 }
        assertEquals(JvmMemory.heapBudget(ram, 1024).totalMb, auto.budgetMb)
    }

    @Test fun totalSystemBytesAreConvertedWithoutRoundingUp() {
        assertEquals(5632, DeviceMemory.toMiB(5632L * 1024 * 1024 + 1024 * 1024 - 1))
        assertEquals(65536, DeviceMemory.toMiB(64L * 1024 * 1024 * 1024))
        assertEquals(0, DeviceMemory.toMiB(0))
    }

    @Test fun automaticHeapFollowsPclBandsAndRespectsTheVersionFloor() {
        assertEquals(2048, JvmMemory.recommend(2048, 2048))
        assertEquals(2252, JvmMemory.recommend(2560, 2048))
        assertEquals(3025, JvmMemory.recommend(4162, 2048))
        assertFailsWith<IllegalArgumentException> { JvmMemory.recommend(2047, 2048) }
    }

    @Test fun automaticHeapCreditsFreeSwapWhileKeepingRamInReserve() {
        val freeSwap = DeviceMemory.parseSwapFreeMb(sequenceOf(
            "SwapTotal:     4194304 kB",
            "SwapFree:      2097152 kB",
        ))
        assertEquals(2048, freeSwap)
        assertEquals(0, DeviceMemory.parseSwapFreeMb(sequenceOf("SwapTotal: 4194304 kB")))
        assertEquals(0, DeviceMemory.parseSwapFreeMb(sequenceOf("SwapFree: unknown kB")))

        val memory = DeviceMemory.Ram(5632, 1800, 300, lowMemory = false)
        assertEquals(1500, JvmMemory.heapBudget(memory, 0).totalMb)
        val budget = JvmMemory.heapBudget(memory, freeSwap)
        assertEquals(2524, budget.totalMb)
        assertEquals(2227, JvmMemory.recommend(budget.totalMb, minimumMb = 2048))
        assertEquals(3000, JvmMemory.heapBudget(memory, 8192).totalMb)
        assertEquals(5332, JvmMemory.heapBudget(memory.copy(availableMb = 5500), freeSwap).totalMb)
        assertEquals(0, JvmMemory.heapBudget(memory.copy(lowMemory = true), freeSwap).totalMb)
        assertEquals(5120, JvmMemory.manualLimitMb(memory.totalMb, memory.lowMemoryThresholdMb))
    }

    @Test fun manualLaunchKeepsVersionInitialHeapAndValidatesTheThresholdAdjustedLimit() {
        val version = VersionJson.parse(javaClass.getResource("/version/26.3.json")!!.readText())
        val request = ResolvedGameVersion(version, org.anmican.launcher.version.metadata.VersionRuleContext.ANDROID_ARM64,
            "shared/versions/26.3", "shared/assets", "private/natives", listOf("client.jar"), instanceId = "26.3")
        fun build(maximum: Int) = testPlan(request, heap = JvmMemory.Heap(maximum, 5632, 300, null),
            extraJvmArgs = listOf("-Xms4G", "-Xmx32G"))
        val plan = build(3072)
        assertEquals(listOf("-Xms2048M", "-Xmx3072M"),
            plan.jvmArgs.filter { it.startsWith("-Xms") || it.startsWith("-Xmx") })
        assertFailsWith<IllegalArgumentException> { build(1792) }
        assertFailsWith<IllegalArgumentException> { build(3073) }
        assertFailsWith<IllegalArgumentException> { build(5376) }
        val upperBound = build(5120)
        assertTrue("-Xmx5120M" in upperBound.jvmArgs)
    }

    @Test fun automaticLaunchUsesTheMemoryBudgetAndExplicitGcReplacesOtherCollectors() {
        val version = VersionJson.parse(javaClass.getResource("/version/26.3.json")!!.readText())
        val request = ResolvedGameVersion(version, org.anmican.launcher.version.metadata.VersionRuleContext.ANDROID_ARM64,
            "shared/versions/26.3", "shared/assets", "private/natives", listOf("client.jar"), instanceId = "26.3")
        val args = testPlan(request, heap = JvmMemory.Heap(null, 5632, 0, 2560),
            settings = GameSettingsData(garbageCollector = GarbageCollector.G1GC),
            extraJvmArgs = listOf("-XX:+UseParallelGC", "-XX:-UseNUMA", "-XX:SoftMaxHeapSize=3G")).jvmArgs
        assertTrue("-Xms2048M" in args)
        assertTrue("-Xmx2252M" in args)
        assertTrue("-XX:+UseG1GC" in args)
        assertTrue("-XX:-UseNUMA" in args)
        assertFalse("-XX:+UseZGC" in args)
        assertFalse("-XX:+UseParallelGC" in args)
        assertFalse("-XX:SoftMaxHeapSize=3G" in args)
    }

    @Test fun manualLaunchUsesTheSelectedMaximumEvenWhenAutomaticMemoryCannotLaunch() {
        val version = VersionJson.parse(javaClass.getResource("/version/26.3.json")!!.readText())
        val request = ResolvedGameVersion(version, org.anmican.launcher.version.metadata.VersionRuleContext.ANDROID_ARM64,
            "shared/versions/26.3", "shared/assets", "private/natives", listOf("client.jar"), instanceId = "26.3")
        fun build(maximum: Int?) = testPlan(request, heap = JvmMemory.Heap(maximum, 5632, 300, 0))
        val manual = build(4096)
        assertTrue("-Xms2048M" in manual.jvmArgs)
        assertTrue("-Xmx4096M" in manual.jvmArgs)
        assertFailsWith<IllegalArgumentException> { build(null) }
    }

    @Test fun launchReplacesMinecraft26_4HeapErgonomicsWithLauncherSizes() {
        val version = VersionJson.parse(
            """
            {
              "id": "26.4",
              "mainClass": "net.minecraft.client.main.Main",
              "arguments": {
                "default-user-jvm": [{
                  "value": ["-XX:ErgoHeapSizeLimit=4G", "-XX:MaxRAMPercentage=25", "-XX:+AlwaysPreTouch"]
                }]
              }
            }
            """.trimIndent(),
        )
        val files = ResolvedGameVersion(
            version, org.anmican.launcher.version.metadata.VersionRuleContext.ANDROID_ARM64,
            "shared/versions/26.4", "shared/assets", "private/natives", listOf("client.jar"), instanceId = "26.4",
        )
        fun build(heap: JvmMemory.Heap) = testPlan(
            files,
            heap = heap,
            extraJvmArgs = listOf("-Xms4G", "-Xmx8G", "-XX:ErgoHeapSizeLimit=8G", "-XX:MaxRAMPercentage=90"),
        ).jvmArgs
        fun heapOptions(args: List<String>) = args.filter {
            it.startsWith("-Xms") || it.startsWith("-Xmx") ||
                    it.startsWith("-XX:ErgoHeapSizeLimit=") || it.startsWith("-XX:MaxRAMPercentage=")
        }

        val automatic = build(JvmMemory.Heap(null, 5632, 300, 2560))
        assertEquals(listOf("-Xms256M", "-Xmx2252M"), heapOptions(automatic))
        assertTrue("-XX:+AlwaysPreTouch" in automatic)

        val manual = build(JvmMemory.Heap(3072, 5632, 300, null))
        assertEquals(listOf("-Xms256M", "-Xmx3072M"), heapOptions(manual))
    }
}
