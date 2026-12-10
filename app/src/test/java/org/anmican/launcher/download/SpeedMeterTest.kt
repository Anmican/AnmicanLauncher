package org.anmican.launcher.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 速度估计。
 *
 * 值得单测：它是**唯一**能看到"下载到底快不快"的东西。算错了不会报错，
 * 只会让界面上的数字骗人——而那正是调优时要看的东西。
 */
class SpeedMeterTest {

    @Test
    fun `两个采样点就能给出速度`() {
        val meter = SpeedMeter(windowMs = 3000)
        meter.sample(0, atMs = 0)
        meter.sample(1_000_000, atMs = 1000)
        // 1 MB / 1 s
        assertEquals(1_000_000, meter.bytesPerSecond)
        assertEquals(1_000_000, meter.lastBytes)
    }

    @Test
    fun `只有一个采样点时给 0 而不是崩掉`() {
        val meter = SpeedMeter()
        meter.sample(500)
        assertEquals(0, meter.bytesPerSecond)
        assertEquals(500, meter.lastBytes)
    }

    /**
     * 窗口之外的点要被丢掉——否则一次长停顿之后，速度会被很久以前的采样"平均"住，
     * 界面显示的还是老速度，而实际已经不动了。
     */
    @Test
    fun `窗口之外的旧采样被丢掉`() {
        val meter = SpeedMeter(windowMs = 1000)
        meter.sample(0, atMs = 0)
        meter.sample(10_000_000, atMs = 500)   // 这一段很快
        // 很久之后又来了一个点，但字节几乎没涨：说明卡住了。
        meter.sample(10_000_100, atMs = 100_000)
        // 如果旧点还在，速度会是 10_000_100 / 100 ≈ 100 KB/s（看起来还在动）；
        // 丢掉之后只剩 (500 → 100000) 这一段，速度 ≈ 1 B/ms × 1000 = 1000 B/s 上下。
        assertTrue(
            meter.bytesPerSecond < 100_000,
            "长停顿之后不该还报着原来的速度：${meter.bytesPerSecond}",
        )
    }

    @Test
    fun `reset 之后清空`() {
        val meter = SpeedMeter()
        meter.sample(0, atMs = 0)
        meter.sample(1_000_000, atMs = 1000)
        meter.reset()
        assertEquals(0, meter.bytesPerSecond)
        assertEquals(0, meter.lastBytes)
    }

    @Test
    fun `人类可读的格式化`() {
        assertEquals("512 B", formatByteCount(512))
        assertEquals("1 KB", formatByteCount(1024))
        assertEquals("1.5 MB", formatByteCount(1024L * 1024 * 3 / 2))
        assertEquals("2.00 GB", formatByteCount(2L * 1024 * 1024 * 1024))
        assertEquals("1.5 MB/s", formatTransferRate(1024L * 1024 * 3 / 2))
    }
}
