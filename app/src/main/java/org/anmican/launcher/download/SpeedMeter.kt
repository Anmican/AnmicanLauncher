/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

/**
 * 下载速度的估计。
 *
 * 要的是**瞬时速度**而不是"总字节 ÷ 总耗时"：平均值会把限流、卡住、重试盖住，
 * 界面上的数字反而平稳得像一切正常。
 *
 * 算法：留最近 [windowMs] 毫秒内的采样点，速度 = `(最新字节 - 最旧字节) / 时间差`。
 * 用时间窗而不是固定条数，因为采样是事件驱动的（每次回调来一个点）：
 * 固定条数会让回调密集时窗口很短、稀疏时窗口很长。
 */
internal class SpeedMeter(private val windowMs: Long = 3000) {

    private val times = ArrayDeque<Long>()
    private val bytes = ArrayDeque<Long>()

    /** 当前估计，字节/秒。样本不足时给 0（而不是 null：调用方总要显示点什么）。 */
    var bytesPerSecond: Long = 0
        private set

    /** 最近一次采样时的累计字节数（调用方拿它显示"已下载多少"）。 */
    var lastBytes: Long = 0
        private set

    /**
     * 记一个采样点。
     *
     * @param totalBytes 累计已下载字节（单调不减）
     * @param atMs 采样时刻，测试里可以自己给
     */
    fun sample(totalBytes: Long, atMs: Long = System.currentTimeMillis()) {
        lastBytes = totalBytes
        times.addLast(atMs)
        bytes.addLast(totalBytes)
        // 丢掉窗口之外的旧点，但要**至少留两个**：只有一个点算不出斜率。
        while (times.size > 2 && atMs - times.first() > windowMs) {
            times.removeFirst()
            bytes.removeFirst()
        }
        val span = times.last() - times.first()
        bytesPerSecond = if (span > 0) {
            ((bytes.last() - bytes.first()) * 1000 / span).coerceAtLeast(0)
        } else {
            0
        }
    }

    fun reset() {
        times.clear()
        bytes.clear()
        bytesPerSecond = 0
        lastBytes = 0
    }
}
