package org.anmican.overlay.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ControlLayoutSerializerTest {
    @Test fun roundTripsDefaultOverlayLayout() {
        val original = DefaultOverlayLayout.create()
        val encoded = ControlLayoutSerializer.encode(original)
        val decoded = ControlLayoutSerializer.decode(encoded)
        assertEquals(original, decoded)
    }

    @Test fun bundledAssetLayoutJsonMatchesDefaultOverlayLayout() {
        val assetFile = listOf(
            java.io.File("src/main/assets/${DefaultOverlayLayout.DEFAULT_ASSET_DIR}/layout.json"),
            java.io.File("lib-overlay/src/main/assets/${DefaultOverlayLayout.DEFAULT_ASSET_DIR}/layout.json"),
        ).first { it.isFile }
        val decoded = ControlLayoutSerializer.decode(assetFile.readText(Charsets.UTF_8))
        assertEquals(DefaultOverlayLayout.create(), decoded)
    }

    @Test fun decodesZalithV12JsonWithLegacyHighColorAndOptionalIcon() {
        // Legacy shifted high-32 color: 0x80000000L shl 32 = -9223372036854775808L, use 0xFF112233L shl 32
        val legacyHighColor = 0xFF112233L shl 32
        val low32Color = 0x80ABCDEFuL.toLong()

        val rawJson = """
            {
              "info": {
                "name": {
                  "default": "Default",
                  "matchQueue": [
                    { "language_tag": "zh", "value": "預設" },
                    { "language_tag": "zh-CN", "value": "默认" }
                  ]
                },
                "author": { "default": "Test", "matchQueue": [] },
                "description": { "default": "", "matchQueue": [] },
                "versionCode": 2,
                "versionName": "2.0"
              },
              "layers": [
                {
                  "name": "hud",
                  "uuid": "layer-1",
                  "hide": false,
                  "hideWhenMouse": true,
                  "hideWhenGamepad": true,
                  "visibilityType": "in_game",
                  "normalButtons": [
                    {
                      "text": { "default": "Jump", "matchQueue": [] },
                      "uuid": "btn-1",
                      "position": { "x": 10000, "y": 5000 },
                      "buttonSize": {
                        "type": "percentage",
                        "widthDp": 50.0,
                        "heightDp": 50.0,
                        "widthPercentage": 1200,
                        "heightPercentage": 1200,
                        "widthReference": "screen_height",
                        "heightReference": "screen_height"
                      },
                      "buttonStyle": "style-1",
                      "textAlignment": "Center",
                      "visibilityType": "always",
                      "clickEvents": [
                        { "type": "key", "key": "GLFW_KEY_SPACE" },
                        { "type": "switch_layer", "key": "layer-1" }
                      ],
                      "isSwipple": false,
                      "isPenetrable": false,
                      "isToggleable": false,
                      "icon": "jump"
                    },
                    {
                      "text": { "default": "Chat", "matchQueue": [] },
                      "uuid": "btn-2",
                      "position": { "x": 0, "y": 0 },
                      "buttonSize": {
                        "type": "dp",
                        "widthDp": 44.0,
                        "heightDp": 44.0,
                        "widthPercentage": 1000,
                        "heightPercentage": 1000,
                        "widthReference": "screen_width",
                        "heightReference": "screen_height"
                      },
                      "visibilityType": "in_menu",
                      "clickEvents": [
                        { "type": "key", "key": "GLFW_KEY_T" }
                      ],
                      "isSwipple": false,
                      "isPenetrable": false,
                      "isToggleable": false
                    }
                  ],
                  "textBoxes": [
                    {
                      "text": { "default": "Hint", "matchQueue": [] },
                      "uuid": "txt-1",
                      "position": { "x": 5000, "y": 0 },
                      "buttonSize": {
                        "type": "wrap_content",
                        "widthDp": 50.0,
                        "heightDp": 50.0,
                        "widthPercentage": 1000,
                        "heightPercentage": 1000,
                        "widthReference": "screen_height",
                        "heightReference": "screen_height"
                      },
                      "visibilityType": "always"
                    }
                  ],
                  "joystickButtons": [
                    {
                      "uuid": "joy-1",
                      "position": { "x": 1000, "y": 9000 },
                      "sizeType": "percentage",
                      "sizeDp": 160.0,
                      "sizePercentage": 3000,
                      "visibilityType": "in_game",
                      "joystickStyleId": "jstyle-1",
                      "deadZoneRatio": 0.25,
                      "lockThreshold": 0.3,
                      "canLock": true,
                      "triggerMode": "touch",
                      "directionEvents": {
                        "north": [{ "type": "key", "key": "GLFW_KEY_W" }]
                      },
                      "lockEvents": [
                        { "type": "key", "key": "GLFW_KEY_LEFT_CONTROL" }
                      ]
                    }
                  ]
                }
              ],
              "styles": [
                {
                  "name": "s1",
                  "uuid": "style-1",
                  "animateSwap": false,
                  "commonStyle": true,
                  "lightStyle": {
                    "alpha": 1.0,
                    "pressedAlpha": 1.0,
                    "backgroundColor": $legacyHighColor,
                    "pressedBackgroundColor": $low32Color,
                    "contentColor": 4294967295,
                    "pressedContentColor": 4294967295,
                    "borderWidth": 2,
                    "pressedBorderWidth": 2,
                    "borderColor": 4294967295,
                    "pressedBorderColor": 4294967295,
                    "borderRadius": { "topStart": 4.0, "topEnd": 4.0, "bottomEnd": 4.0, "bottomStart": 4.0 },
                    "pressedBorderRadius": { "topStart": 4.0, "topEnd": 4.0, "bottomEnd": 4.0, "bottomStart": 4.0 }
                  },
                  "darkStyle": {
                    "alpha": 1.0,
                    "pressedAlpha": 1.0,
                    "backgroundColor": 2147483648,
                    "pressedBackgroundColor": 3012069512,
                    "contentColor": 4294967295,
                    "pressedContentColor": 4294967295,
                    "borderWidth": 0,
                    "pressedBorderWidth": 0,
                    "borderColor": 4294967295,
                    "pressedBorderColor": 4294967295,
                    "borderRadius": { "topStart": 0.0, "topEnd": 0.0, "bottomEnd": 0.0, "bottomStart": 0.0 },
                    "pressedBorderRadius": { "topStart": 0.0, "topEnd": 0.0, "bottomEnd": 0.0, "bottomStart": 0.0 }
                  }
                }
              ],
              "joystickStyles": [],
              "editorVersion": 12
            }
        """.trimIndent()

        val decoded = ControlLayoutSerializer.decode(rawJson)
        assertEquals(12, decoded.editorVersion)
        assertEquals("默认", decoded.info.name.resolve(Locale.SIMPLIFIED_CHINESE))
        assertEquals("預設", decoded.info.name.resolve(Locale.TRADITIONAL_CHINESE))
        assertEquals("Default", decoded.info.name.resolve(Locale.ENGLISH))

        val layer = decoded.layers.single()
        assertEquals(2, layer.normalButtons.size)
        assertEquals("jump", layer.normalButtons[0].icon)
        assertNull(layer.normalButtons[1].icon)
        assertEquals(ClickEvent.Type.SWITCH_LAYER, layer.normalButtons[0].clickEvents[1].type)
        assertEquals(1, layer.textBoxes.size)
        assertEquals(JoystickTriggerMode.TOUCH, layer.joystickButtons.single().triggerMode)

        val light = decoded.styles.single().lightStyle
        assertEquals(0xFF112233.toInt(), light.backgroundColor)
        assertEquals(0x80ABCDEF.toInt(), light.pressedBackgroundColor)
        assertTrue(decoded.styles.single().resolveConfig(darkTheme = true) == light)
    }

    @Test fun rejectsUnsupportedEditorVersion() {
        val rawJson = """
            {
              "info": { "name": { "default": "Old", "matchQueue": [] } },
              "layers": [],
              "editorVersion": 11
            }
        """.trimIndent()
        assertThrows(IllegalArgumentException::class.java) {
            ControlLayoutSerializer.decode(rawJson)
        }
    }
}
