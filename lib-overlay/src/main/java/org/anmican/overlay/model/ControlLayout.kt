/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.util.Locale

const val SUPPORTED_EDITOR_VERSION = 12

/**
 * Serializes Android ARGB [Int] colors as unsigned 32-bit [Long] values while also accepting
 * legacy shifted high-32-bit ARGB [Long] values found in older v12 layouts.
 */
object ArgbLongSerializer : KSerializer<Int> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ArgbColorAsLong", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Int) {
        encoder.encodeLong(value.toLong() and 0xFFFFFFFFL)
    }

    override fun deserialize(decoder: Decoder): Int {
        val raw = decoder.decodeLong()
        val high32 = (raw ushr 32) and 0xFFFFFFFFL
        return if (high32 != 0L) high32.toInt() else raw.toInt()
    }
}

@Serializable
data class ControlLayout(
    @SerialName("info")
    val info: LayoutInfo,
    @SerialName("layers")
    val layers: List<ControlLayer> = emptyList(),
    @SerialName("styles")
    val styles: List<ButtonStyle> = emptyList(),
    @SerialName("joystickStyles")
    val joystickStyles: List<JoystickStyle> = emptyList(),
    @SerialName("editorVersion")
    val editorVersion: Int = SUPPORTED_EDITOR_VERSION,
)

@Serializable
data class LayoutInfo(
    @SerialName("name")
    val name: TranslatableString,
    @SerialName("author")
    val author: TranslatableString = TranslatableString(""),
    @SerialName("description")
    val description: TranslatableString = TranslatableString(""),
    @SerialName("versionCode")
    val versionCode: Int = 0,
    @SerialName("versionName")
    val versionName: String = "1.0",
)

@Serializable
data class TranslatableString(
    @SerialName("default")
    val default: String = "",
    @SerialName("matchQueue")
    val matchQueue: List<LocalizedString> = emptyList(),
) {
    /**
     * Matches exact BCP-47 tag first, then primary language code (case-insensitive), else [default].
     */
    fun resolve(locale: Locale = Locale.getDefault()): String {
        if (matchQueue.isEmpty()) return default
        val targetTag = locale.toLanguageTag().replace('_', '-').lowercase(Locale.ROOT)
        matchQueue.firstOrNull { entry ->
            entry.languageTag.trim().replace('_', '-').lowercase(Locale.ROOT) == targetTag
        }?.let { return it.value }

        val targetLang = locale.language.lowercase(Locale.ROOT)
        if (targetLang.isNotEmpty()) {
            matchQueue.firstOrNull { entry ->
                val normalized = entry.languageTag.trim().replace('_', '-').lowercase(Locale.ROOT)
                normalized == targetLang || normalized.substringBefore('-') == targetLang
            }?.let { return it.value }
        }
        return default
    }
}

@Serializable
data class LocalizedString(
    @SerialName("language_tag")
    val languageTag: String,
    @SerialName("value")
    val value: String,
)

@Serializable
data class ControlLayer(
    @SerialName("name")
    val name: String,
    @SerialName("uuid")
    val uuid: String,
    @SerialName("hide")
    val hide: Boolean = false,
    @SerialName("hideWhenMouse")
    val hideWhenMouse: Boolean = true,
    @SerialName("hideWhenGamepad")
    val hideWhenGamepad: Boolean = true,
    @SerialName("visibilityType")
    val visibilityType: VisibilityType = VisibilityType.ALWAYS,
    @SerialName("normalButtons")
    val normalButtons: List<NormalButtonData> = emptyList(),
    @SerialName("textBoxes")
    val textBoxes: List<TextBoxData> = emptyList(),
    @SerialName("joystickButtons")
    val joystickButtons: List<JoystickData> = emptyList(),
)

@Serializable
enum class VisibilityType {
    @SerialName("always")
    ALWAYS,

    @SerialName("in_game")
    IN_GAME,

    @SerialName("in_menu")
    IN_MENU,
}

@Serializable
data class ButtonPosition(
    @SerialName("x")
    val x: Int,
    @SerialName("y")
    val y: Int,
)

@Serializable
data class ButtonSize(
    @SerialName("type")
    val type: Type,
    @SerialName("widthDp")
    val widthDp: Float = 50f,
    @SerialName("heightDp")
    val heightDp: Float = 50f,
    @SerialName("widthPercentage")
    val widthPercentage: Int = 1400,
    @SerialName("heightPercentage")
    val heightPercentage: Int = 1400,
    @SerialName("widthReference")
    val widthReference: Reference = Reference.SCREEN_HEIGHT,
    @SerialName("heightReference")
    val heightReference: Reference = Reference.SCREEN_HEIGHT,
) {
    @Serializable
    enum class Type {
        @SerialName("dp")
        DP,

        @SerialName("percentage")
        PERCENTAGE,

        @SerialName("wrap_content")
        WRAP_CONTENT,
    }

    @Serializable
    enum class Reference {
        @SerialName("screen_width")
        SCREEN_WIDTH,

        @SerialName("screen_height")
        SCREEN_HEIGHT,
    }
}

@Serializable
data class ButtonShape(
    @SerialName("topStart")
    val topStart: Float = 0f,
    @SerialName("topEnd")
    val topEnd: Float = 0f,
    @SerialName("bottomEnd")
    val bottomEnd: Float = 0f,
    @SerialName("bottomStart")
    val bottomStart: Float = 0f,
)

@Serializable
enum class TextAlignment {
    Left,
    Center,
    Right,
}

@Serializable
data class ButtonStyle(
    @SerialName("name")
    val name: String,
    @SerialName("uuid")
    val uuid: String,
    @SerialName("animateSwap")
    val animateSwap: Boolean = false,
    @SerialName("commonStyle")
    val commonStyle: Boolean = true,
    @SerialName("lightStyle")
    val lightStyle: StyleConfig,
    @SerialName("darkStyle")
    val darkStyle: StyleConfig,
) {
    @Serializable
    data class StyleConfig(
        @SerialName("alpha")
        val alpha: Float = 1f,
        @SerialName("pressedAlpha")
        val pressedAlpha: Float = 1f,
        @SerialName("backgroundColor")
        @Serializable(with = ArgbLongSerializer::class)
        val backgroundColor: Int,
        @SerialName("pressedBackgroundColor")
        @Serializable(with = ArgbLongSerializer::class)
        val pressedBackgroundColor: Int,
        @SerialName("contentColor")
        @Serializable(with = ArgbLongSerializer::class)
        val contentColor: Int,
        @SerialName("pressedContentColor")
        @Serializable(with = ArgbLongSerializer::class)
        val pressedContentColor: Int,
        @SerialName("fontSize")
        val fontSize: Int? = null,
        @SerialName("pressedFontSize")
        val pressedFontSize: Int? = null,
        @SerialName("borderWidth")
        val borderWidth: Int = 0,
        @SerialName("pressedBorderWidth")
        val pressedBorderWidth: Int = 0,
        @SerialName("borderColor")
        @Serializable(with = ArgbLongSerializer::class)
        val borderColor: Int,
        @SerialName("pressedBorderColor")
        @Serializable(with = ArgbLongSerializer::class)
        val pressedBorderColor: Int,
        @SerialName("borderRadius")
        val borderRadius: ButtonShape = ButtonShape(),
        @SerialName("pressedBorderRadius")
        val pressedBorderRadius: ButtonShape = ButtonShape(),
    )

    fun resolveConfig(darkTheme: Boolean): StyleConfig =
        if (commonStyle || !darkTheme) lightStyle else darkStyle
}

@Serializable
data class JoystickStyle(
    @SerialName("name")
    val name: String,
    @SerialName("uuid")
    val uuid: String,
    @SerialName("commonStyle")
    val commonStyle: Boolean = true,
    @SerialName("lightStyle")
    val lightStyle: StyleConfig,
    @SerialName("darkStyle")
    val darkStyle: StyleConfig,
) {
    @Serializable
    data class StyleConfig(
        @SerialName("alpha")
        val alpha: Float = 1f,
        @SerialName("backgroundColor")
        @Serializable(with = ArgbLongSerializer::class)
        val backgroundColor: Int,
        @SerialName("joystickColor")
        @Serializable(with = ArgbLongSerializer::class)
        val joystickColor: Int,
        @SerialName("joystickCanLockColor")
        @Serializable(with = ArgbLongSerializer::class)
        val joystickCanLockColor: Int,
        @SerialName("joystickLockedColor")
        @Serializable(with = ArgbLongSerializer::class)
        val joystickLockedColor: Int,
        @SerialName("lockMarkColor")
        @Serializable(with = ArgbLongSerializer::class)
        val lockMarkColor: Int,
        @SerialName("borderWidthRatio")
        val borderWidthRatio: Int = 0,
        @SerialName("borderColor")
        @Serializable(with = ArgbLongSerializer::class)
        val borderColor: Int,
        @SerialName("backgroundShape")
        val backgroundShape: Int = 50,
        @SerialName("joystickShape")
        val joystickShape: Int = 50,
        @SerialName("joystickSize")
        val joystickSize: Float = 0.5f,
    )

    fun resolveConfig(darkTheme: Boolean): StyleConfig =
        if (commonStyle || !darkTheme) lightStyle else darkStyle
}

@Serializable
data class ClickEvent(
    @SerialName("type")
    val type: Type,
    @SerialName("key")
    val key: String,
) {
    @Serializable
    enum class Type {
        @SerialName("key")
        KEY,

        @SerialName("launcher_event")
        LAUNCHER_EVENT,

        @SerialName("switch_layer")
        SWITCH_LAYER,

        @SerialName("show_layer")
        SHOW_LAYER,

        @SerialName("hide_layer")
        HIDE_LAYER,

        @SerialName("send_text")
        SEND_TEXT,
    }
}

@Serializable
data class NormalButtonData(
    @SerialName("text")
    val text: TranslatableString,
    @SerialName("uuid")
    val uuid: String,
    @SerialName("position")
    val position: ButtonPosition,
    @SerialName("buttonSize")
    val buttonSize: ButtonSize,
    @SerialName("buttonStyle")
    val buttonStyle: String? = null,
    @SerialName("textAlignment")
    val textAlignment: TextAlignment = TextAlignment.Center,
    @SerialName("textBold")
    val textBold: Boolean = false,
    @SerialName("textItalic")
    val textItalic: Boolean = false,
    @SerialName("textUnderline")
    val textUnderline: Boolean = false,
    @SerialName("visibilityType")
    val visibilityType: VisibilityType = VisibilityType.ALWAYS,
    @SerialName("clickEvents")
    val clickEvents: List<ClickEvent> = emptyList(),
    @SerialName("isSwipple")
    val isSwipple: Boolean = false,
    @SerialName("isPenetrable")
    val isPenetrable: Boolean = false,
    @SerialName("isToggleable")
    val isToggleable: Boolean = false,
    @SerialName("icon")
    val icon: String? = null,
)

@Serializable
data class TextBoxData(
    @SerialName("text")
    val text: TranslatableString,
    @SerialName("uuid")
    val uuid: String,
    @SerialName("position")
    val position: ButtonPosition,
    @SerialName("buttonSize")
    val buttonSize: ButtonSize,
    @SerialName("buttonStyle")
    val buttonStyle: String? = null,
    @SerialName("textAlignment")
    val textAlignment: TextAlignment = TextAlignment.Left,
    @SerialName("textBold")
    val textBold: Boolean = false,
    @SerialName("textItalic")
    val textItalic: Boolean = false,
    @SerialName("textUnderline")
    val textUnderline: Boolean = false,
    @SerialName("visibilityType")
    val visibilityType: VisibilityType = VisibilityType.ALWAYS,
)

@Serializable
enum class JoystickDirection {
    @SerialName("east")
    EAST,

    @SerialName("north_east")
    NORTH_EAST,

    @SerialName("north")
    NORTH,

    @SerialName("north_west")
    NORTH_WEST,

    @SerialName("west")
    WEST,

    @SerialName("south_west")
    SOUTH_WEST,

    @SerialName("south")
    SOUTH,

    @SerialName("south_east")
    SOUTH_EAST,

    @SerialName("none")
    NONE,
}

@Serializable
enum class JoystickTriggerMode {
    @SerialName("drag")
    DRAG,

    @SerialName("touch")
    TOUCH,
}

@Serializable
data class JoystickData(
    @SerialName("uuid")
    val uuid: String,
    @SerialName("position")
    val position: ButtonPosition,
    @SerialName("sizeType")
    val sizeType: ButtonSize.Type = ButtonSize.Type.PERCENTAGE,
    @SerialName("sizeDp")
    val sizeDp: Float = 160f,
    @SerialName("sizePercentage")
    val sizePercentage: Int = 3600,
    @SerialName("visibilityType")
    val visibilityType: VisibilityType = VisibilityType.IN_GAME,
    @SerialName("joystickStyleId")
    val joystickStyleId: String? = null,
    @SerialName("deadZoneRatio")
    val deadZoneRatio: Float = 0.2f,
    @SerialName("lockThreshold")
    val lockThreshold: Float = 0.3f,
    @SerialName("canLock")
    val canLock: Boolean = true,
    @SerialName("triggerMode")
    val triggerMode: JoystickTriggerMode = JoystickTriggerMode.DRAG,
    @SerialName("directionEvents")
    val directionEvents: Map<JoystickDirection, List<ClickEvent>> = defaultJoystickDirections(),
    @SerialName("lockEvents")
    val lockEvents: List<ClickEvent> = defaultJoystickLockEvents(),
)

fun defaultJoystickDirections(): Map<JoystickDirection, List<ClickEvent>> {
    val forward = ClickEvent(ClickEvent.Type.KEY, "W")
    val back = ClickEvent(ClickEvent.Type.KEY, "S")
    val left = ClickEvent(ClickEvent.Type.KEY, "A")
    val right = ClickEvent(ClickEvent.Type.KEY, "D")
    return mapOf(
        JoystickDirection.NORTH to listOf(forward),
        JoystickDirection.NORTH_EAST to listOf(forward, right),
        JoystickDirection.NORTH_WEST to listOf(forward, left),
        JoystickDirection.SOUTH to listOf(back),
        JoystickDirection.SOUTH_EAST to listOf(back, right),
        JoystickDirection.SOUTH_WEST to listOf(back, left),
        JoystickDirection.EAST to listOf(right),
        JoystickDirection.WEST to listOf(left),
    )
}

fun defaultJoystickLockEvents(): List<ClickEvent> =
    listOf(ClickEvent(ClickEvent.Type.KEY, "LCTRL"))
