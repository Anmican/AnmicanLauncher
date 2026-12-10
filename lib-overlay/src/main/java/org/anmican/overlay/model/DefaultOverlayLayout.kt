/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

object DefaultOverlayLayout {
    const val BEDROCK_BUTTON_STYLE_ID = "anmican-bedrock-circle"
    const val BEDROCK_JOYSTICK_STYLE_ID = "anmican-bedrock-stick"
    const val DEFAULT_GAMEPLAY_LAYER_ID = "gameplay-default"
    const val DEFAULT_ASSET_DIR = "default_control_layout"
    const val ICON_JUMP_PATH = "icons/jump.svg"
    const val ICON_SNEAK_PATH = "icons/sneak.svg"

    val DEFAULT_SVG_ICONS: Map<String, String> = mapOf(
        ICON_JUMP_PATH to """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="24" height="24" fill="none">
              <path d="M12 5.5L18 12.5H14.2V16.5H9.8V12.5H6Z" fill="currentColor" fill-opacity="0.24" stroke="currentColor" stroke-width="2" stroke-linejoin="miter" />
              <path d="M7.5 19.5H16.5" stroke="currentColor" stroke-width="2" stroke-linecap="square" />
            </svg>
        """.trimIndent() + "\n",
        ICON_SNEAK_PATH to """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="24" height="24" fill="none">
              <path d="M12 5L19 12L12 19L5 12Z" stroke="currentColor" stroke-width="2" stroke-linejoin="miter" />
              <path d="M12 9.2L14.8 12L12 14.8L9.2 12Z" fill="currentColor" />
            </svg>
        """.trimIndent() + "\n",
    )

    val FallbackButtonStyle = ButtonStyle.StyleConfig(
        alpha = 1f,
        pressedAlpha = 1f,
        backgroundColor = 0x5C18181A,
        pressedBackgroundColor = 0x47FFFFFF,
        contentColor = 0xE6FFFFFF.toInt(),
        pressedContentColor = 0xFFFFFFFF.toInt(),
        fontSize = 13,
        pressedFontSize = 13,
        borderWidth = 2,
        pressedBorderWidth = 2,
        borderColor = 0x57FFFFFF,
        pressedBorderColor = 0xE6FFFFFF.toInt(),
        borderRadius = ButtonShape(999f, 999f, 999f, 999f),
        pressedBorderRadius = ButtonShape(999f, 999f, 999f, 999f),
    )

    val FallbackJoystickStyle = JoystickStyle.StyleConfig(
        alpha = 1f,
        backgroundColor = 0x5218181A,
        joystickColor = 0x52EBEBEE,
        joystickCanLockColor = 0x66FFFFFF,
        joystickLockedColor = 0x66FFFFFF,
        lockMarkColor = 0xE6FFFFFF.toInt(),
        borderWidthRatio = 2,
        borderColor = 0x57FFFFFF,
        backgroundShape = 50,
        joystickShape = 50,
        joystickSize = 0.42f,
    )

    fun create(): ControlLayout {
        val buttonStyle = ButtonStyle(
            name = "Bedrock Circle",
            uuid = BEDROCK_BUTTON_STYLE_ID,
            animateSwap = false,
            commonStyle = true,
            lightStyle = FallbackButtonStyle,
            darkStyle = FallbackButtonStyle,
        )
        val joystickStyle = JoystickStyle(
            name = "Bedrock Stick",
            uuid = BEDROCK_JOYSTICK_STYLE_ID,
            commonStyle = true,
            lightStyle = FallbackJoystickStyle,
            darkStyle = FallbackJoystickStyle,
        )
        val gameplayLayer = ControlLayer(
            name = "Gameplay",
            uuid = DEFAULT_GAMEPLAY_LAYER_ID,
            hide = false,
            hideWhenMouse = true,
            hideWhenGamepad = true,
            visibilityType = VisibilityType.IN_GAME,
            normalButtons = listOf(
                NormalButtonData(
                    text = TranslatableString("LMB", listOf(LocalizedString("zh", "左键"))),
                    uuid = "btn-left-click",
                    position = ButtonPosition(9050, 6300),
                    buttonSize = ButtonSize(
                        type = ButtonSize.Type.DP,
                        widthDp = 56f,
                        heightDp = 56f,
                    ),
                    buttonStyle = BEDROCK_BUTTON_STYLE_ID,
                    textAlignment = TextAlignment.Center,
                    visibilityType = VisibilityType.IN_GAME,
                    clickEvents = listOf(ClickEvent(ClickEvent.Type.KEY, "MOUSE_LEFT")),
                    isSwipple = false,
                    isPenetrable = false,
                    isToggleable = false,
                    icon = null,
                ),
                NormalButtonData(
                    text = TranslatableString("Jump", listOf(LocalizedString("zh", "跳跃"))),
                    uuid = "btn-jump",
                    position = ButtonPosition(9350, 8650),
                    buttonSize = ButtonSize(
                        type = ButtonSize.Type.DP,
                        widthDp = 56f,
                        heightDp = 56f,
                    ),
                    buttonStyle = BEDROCK_BUTTON_STYLE_ID,
                    textAlignment = TextAlignment.Center,
                    visibilityType = VisibilityType.IN_GAME,
                    clickEvents = listOf(ClickEvent(ClickEvent.Type.KEY, "SPACE")),
                    isSwipple = false,
                    isPenetrable = false,
                    isToggleable = false,
                    icon = ICON_JUMP_PATH,
                ),
                NormalButtonData(
                    text = TranslatableString("Sneak", listOf(LocalizedString("zh", "潜行"))),
                    uuid = "btn-sneak",
                    position = ButtonPosition(8350, 9200),
                    buttonSize = ButtonSize(
                        type = ButtonSize.Type.DP,
                        widthDp = 48f,
                        heightDp = 48f,
                    ),
                    buttonStyle = BEDROCK_BUTTON_STYLE_ID,
                    textAlignment = TextAlignment.Center,
                    visibilityType = VisibilityType.IN_GAME,
                    clickEvents = listOf(ClickEvent(ClickEvent.Type.KEY, "LSHIFT")),
                    isSwipple = false,
                    isPenetrable = false,
                    isToggleable = true,
                    icon = ICON_SNEAK_PATH,
                ),
            ),
            joystickButtons = listOf(
                JoystickData(
                    uuid = "joy-move",
                    position = ButtonPosition(550, 9100),
                    sizeType = ButtonSize.Type.PERCENTAGE,
                    sizePercentage = 3600,
                    visibilityType = VisibilityType.IN_GAME,
                    joystickStyleId = BEDROCK_JOYSTICK_STYLE_ID,
                    deadZoneRatio = 0.22f,
                    lockThreshold = 0.28f,
                    canLock = true,
                    triggerMode = JoystickTriggerMode.DRAG,
                    directionEvents = defaultJoystickDirections(),
                    lockEvents = defaultJoystickLockEvents(),
                ),
            ),
        )
        return ControlLayout(
            info = LayoutInfo(
                name = TranslatableString("Bedrock Minimal", listOf(LocalizedString("zh", "基岩极简"))),
                author = TranslatableString("Anmican"),
                description = TranslatableString(
                    "Default understated HUD preset for Minecraft Java",
                    listOf(LocalizedString("zh", "默认基岩风格精简控制布局")),
                ),
                versionCode = 1,
                versionName = "1.0",
            ),
            layers = listOf(gameplayLayer),
            styles = listOf(buttonStyle),
            joystickStyles = listOf(joystickStyle),
            editorVersion = SUPPORTED_EDITOR_VERSION,
        )
    }
}
