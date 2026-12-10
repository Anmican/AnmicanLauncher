/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

enum class HotbarSizeRule {
    AUTO,
    CUSTOM,
}

data class HotbarConfig(
    val enabled: Boolean = true,
    val slotCount: Int = 9,
    val sizeRule: HotbarSizeRule = HotbarSizeRule.AUTO,
    val customWidthPermille: Int = 460,
    val customHeightPermille: Int = 120,
    val showInventoryButton: Boolean = true,
    val inventoryGapDp: Float = 4f,
)
