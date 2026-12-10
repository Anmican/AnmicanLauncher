/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import org.anmican.launcher.game.launch.JvmMemory
import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Parcelize
@Serializable
data class GameSettingsData(
    val memory: MemoryPolicy = MemoryPolicy.Auto,
    val garbageCollector: GarbageCollector = GarbageCollector.VERSION,
    val preTouch: PreTouchPolicy = PreTouchPolicy.Version,
    val sidePaddingPx: Int? = null,
    val autoShowKeyboard: Boolean = false,
    val renderScale: Float = DisplayTuning.DEFAULT_RENDER_SCALE,
) : Parcelable

/** Display resolution scaling bounds; stored values are clamped on use. */
object DisplayTuning {
    const val DEFAULT_RENDER_SCALE = 1.0f
    const val RENDER_SCALE_STEP = 0.05f
    val renderScaleRange = 0.5f..1.0f
}

internal val GameSettingsData.effectiveRenderScale: Float
    get() = if (renderScale.isFinite()) {
        renderScale.coerceIn(DisplayTuning.renderScaleRange)
    } else {
        DisplayTuning.DEFAULT_RENDER_SCALE
    }

@Serializable
data class InstanceGameSettingsData(
    val memory: MemoryPolicy? = null,
    val garbageCollector: GarbageCollector? = null,
    val preTouch: PreTouchPolicy? = null,
    val customJvmArgs: String? = null,
)

@Serializable
sealed interface MemoryPolicy : Parcelable {
    @Parcelize
    @Serializable @SerialName("auto")
    data object Auto : MemoryPolicy
    @Parcelize
    @Serializable @SerialName("fixed")
    data class Fixed(val mib: Int) : MemoryPolicy {
        init { require(mib >= JvmMemory.MINIMUM_MB) }
    }
}

@Serializable
enum class GarbageCollector {
    VERSION, G1GC, ZGC
}

@Serializable
enum class PreTouchPolicy(val enabled: Boolean?) {
    Version(null), On(true), Off(false)
}
