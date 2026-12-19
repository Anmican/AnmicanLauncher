/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

const val ACL_SUPPORTED_FORMAT_VERSION = 1

data class AclLayoutInfo(
    val name: AclText,
    val author: AclText? = null,
    val description: AclText? = null,
    val version: String? = null,
)

data class AclAppearanceOverride(
    val backgroundColor: Int? = null,
    val cornerRadius: Float? = null,
    val borderColor: Int? = null,
    val borderWidth: Float? = null,
    val text: AclText? = null,
    val textColor: Int? = null,
    val fontSize: Float? = null,
    val icon: String? = null,
    val iconColor: Int? = null,
) {
    fun isEmpty(): Boolean =
        backgroundColor == null &&
            cornerRadius == null &&
            borderColor == null &&
            borderWidth == null &&
            text == null &&
            textColor == null &&
            fontSize == null &&
            icon == null &&
            iconColor == null

    fun mergedWith(higher: AclAppearanceOverride?): AclAppearanceOverride =
        if (higher == null) {
            this
        } else {
            AclAppearanceOverride(
                backgroundColor = higher.backgroundColor ?: backgroundColor,
                cornerRadius = higher.cornerRadius ?: cornerRadius,
                borderColor = higher.borderColor ?: borderColor,
                borderWidth = higher.borderWidth ?: borderWidth,
                text = higher.text ?: text,
                textColor = higher.textColor ?: textColor,
                fontSize = higher.fontSize ?: fontSize,
                icon = higher.icon ?: icon,
                iconColor = higher.iconColor ?: iconColor,
            )
        }
}

data class AclAppearanceSpec(
    val style: String? = null,
    val backgroundColor: Int? = null,
    val cornerRadius: Float? = null,
    val borderColor: Int? = null,
    val borderWidth: Float? = null,
    val text: AclText? = null,
    val textColor: Int? = null,
    val fontSize: Float? = null,
    val icon: String? = null,
    val iconColor: Int? = null,
    val pressed: AclAppearanceOverride? = null,
) {
    fun isEmpty(): Boolean =
        style == null &&
            backgroundColor == null &&
            cornerRadius == null &&
            borderColor == null &&
            borderWidth == null &&
            text == null &&
            textColor == null &&
            fontSize == null &&
            icon == null &&
            iconColor == null &&
            pressed == null
}

enum class AclScene {
    GAME,
    MENU,
}

data class AclVisibilityCondition(
    val scene: AclScene? = null,
    val keyboardConnected: Boolean? = null,
    val mouseConnected: Boolean? = null,
    val gamepadConnected: Boolean? = null,
    val textInputActive: Boolean? = null,
    val unsatisfiable: Boolean = false,
) {
    fun isUnconditional(): Boolean =
        !unsatisfiable &&
            scene == null &&
            keyboardConnected == null &&
            mouseConnected == null &&
            gamepadConnected == null &&
            textInputActive == null

    fun matches(state: OverlayUiState): Boolean {
        if (unsatisfiable) return false
        if (scene != null) {
            val currentScene = if (state.inGameplay) AclScene.GAME else AclScene.MENU
            if (scene != currentScene) return false
        }
        if (keyboardConnected != null && state.keyboardConnected != keyboardConnected) return false
        if (mouseConnected != null && state.mouseConnected != mouseConnected) return false
        if (gamepadConnected != null && state.gamepadConnected != gamepadConnected) return false
        if (textInputActive != null && state.textInputActive != textInputActive) return false
        return true
    }

    fun and(other: AclVisibilityCondition): AclVisibilityCondition {
        if (unsatisfiable || other.unsatisfiable) {
            return AclVisibilityCondition(unsatisfiable = true)
        }
        if (scene != null && other.scene != null && scene != other.scene) {
            return AclVisibilityCondition(unsatisfiable = true)
        }
        if (keyboardConnected != null && other.keyboardConnected != null && keyboardConnected != other.keyboardConnected) {
            return AclVisibilityCondition(unsatisfiable = true)
        }
        if (mouseConnected != null && other.mouseConnected != null && mouseConnected != other.mouseConnected) {
            return AclVisibilityCondition(unsatisfiable = true)
        }
        if (gamepadConnected != null && other.gamepadConnected != null && gamepadConnected != other.gamepadConnected) {
            return AclVisibilityCondition(unsatisfiable = true)
        }
        if (textInputActive != null && other.textInputActive != null && textInputActive != other.textInputActive) {
            return AclVisibilityCondition(unsatisfiable = true)
        }
        return AclVisibilityCondition(
            scene = scene ?: other.scene,
            keyboardConnected = keyboardConnected ?: other.keyboardConnected,
            mouseConnected = mouseConnected ?: other.mouseConnected,
            gamepadConnected = gamepadConnected ?: other.gamepadConnected,
            textInputActive = textInputActive ?: other.textInputActive,
            unsatisfiable = false,
        )
    }
}

sealed interface AclAction {
    data class Input(val key: String) : AclAction
}

sealed interface AclNode {
    data class Button(
        val layout: AclWidgetLayout = defaultLayout(),
        val appearance: AclAppearanceSpec? = null,
        val action: AclAction? = null,
        val visibleWhen: AclVisibilityCondition = AclVisibilityCondition(),
    ) : AclNode {
        companion object {
            fun defaultLayout(): AclWidgetLayout = AclWidgetLayout(
                space = AclCoordinateSpace.SCREEN,
                x = 0.5f,
                y = 0.5f,
                width = AclSize.Dp(48f),
                height = AclSize.Dp(48f),
            )
        }
    }

    data class Text(
        val layout: AclWidgetLayout = defaultLayout(),
        val appearance: AclAppearanceSpec? = null,
        val visibleWhen: AclVisibilityCondition = AclVisibilityCondition(),
    ) : AclNode {
        companion object {
            fun defaultLayout(): AclWidgetLayout = AclWidgetLayout(
                space = AclCoordinateSpace.SCREEN,
                x = 0.5f,
                y = 0.5f,
                width = AclSize.Wrap,
                height = AclSize.Wrap,
            )
        }
    }

    data class Group(
        val widgets: List<AclNode>,
        val appearance: AclAppearanceSpec? = null,
        val visibleWhen: AclVisibilityCondition = AclVisibilityCondition(),
    ) : AclNode
}

sealed interface ResolvedContent {
    data object None : ResolvedContent

    data class Text(
        val text: AclText,
        val textColor: Int,
        val fontSizeSp: Float,
    ) : ResolvedContent

    data class Icon(
        val assetPath: String,
        val iconColor: Int?,
    ) : ResolvedContent
}

data class ResolvedAppearanceState(
    val backgroundColor: Int,
    val cornerRadiusDp: Float,
    val borderColor: Int,
    val borderWidthDp: Float,
    val content: ResolvedContent,
)

sealed interface ResolvedAclWidget {
    val layout: AclWidgetLayout
    val visibleWhen: AclVisibilityCondition

    data class Button(
        val sourceId: String,
        override val layout: AclWidgetLayout,
        val normal: ResolvedAppearanceState,
        val pressed: ResolvedAppearanceState,
        val action: AclAction?,
        override val visibleWhen: AclVisibilityCondition,
    ) : ResolvedAclWidget

    data class Text(
        override val layout: AclWidgetLayout,
        val appearance: ResolvedAppearanceState,
        override val visibleWhen: AclVisibilityCondition,
    ) : ResolvedAclWidget
}

data class AclControlLayout(
    val formatVersion: Int = ACL_SUPPORTED_FORMAT_VERSION,
    val info: AclLayoutInfo,
    val styles: Map<String, AclAppearanceSpec> = emptyMap(),
    val widgets: List<AclNode> = emptyList(),
) {
    fun resolveWidgets(): List<ResolvedAclWidget> = AclLayoutResolver.resolve(this)
}
