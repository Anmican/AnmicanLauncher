package org.anmican.overlay.model

import java.io.File
import java.util.Locale
import org.anmican.overlay.io.DEFAULT_CONTROL_LAYOUT_ASSET_DIR
import org.anmican.overlay.io.DirectoryControlPackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AclLayoutSerializerTest {
    private fun defaultPackSource(): DirectoryControlPackSource {
        val dir = listOf(
            File("src/main/assets/$DEFAULT_CONTROL_LAYOUT_ASSET_DIR"),
            File("lib-overlay/src/main/assets/$DEFAULT_CONTROL_LAYOUT_ASSET_DIR"),
        ).first { it.isDirectory }
        return DirectoryControlPackSource(dir)
    }

    @Test fun loadsAndRoundTripsBundledDefaultControlPack() {
        val source = defaultPackSource()
        val files = source.listFiles()
        assertEquals(
            setOf("layout.json", "assets/attack.svg", "assets/jump.svg", "assets/sneak.svg"),
            files.toSet(),
        )
        val raw = source.open("layout.json")!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val decoded = AclLayoutSerializer.decode(raw)
        assertEquals("Bedrock Minimal", decoded.info.name.resolve(Locale.ENGLISH))
        assertEquals("基岩极简", decoded.info.name.resolve(Locale.SIMPLIFIED_CHINESE))
        // Every referenced icon exists inside the control pack source and uses screen coordinates
        val resolved = decoded.resolveWidgets()
        assertEquals(4, resolved.size)
        resolved.forEach { widget ->
            assertTrue(widget is ResolvedAclWidget.Button)
            assertEquals(AclCoordinateSpace.SCREEN, widget.layout.space)
        }
        resolved.filterIsInstance<ResolvedAclWidget.Button>().forEach { btn ->
            val icon = btn.normal.content as? ResolvedContent.Icon
            if (icon != null) {
                assertNotNull("Missing icon ${icon.assetPath}", source.open(icon.assetPath)?.use { it.readBytes() })
            }
        }

        // Canonical encode -> decode round-trip
        val reDecoded = AclLayoutSerializer.decode(AclLayoutSerializer.encode(decoded))
        assertEquals(decoded, reDecoded)
    }

    @Test fun bundledBackButtonRemainsAvailableInMenusWithoutAKeyboard() {
        val layout = defaultPackSource().open("layout.json")!!.use {
            AclLayoutSerializer.decode(it.reader().readText())
        }
        val back = layout.resolveWidgets().filterIsInstance<ResolvedAclWidget.Button>().single {
            it.action == AclAction.Input("ESCAPE")
        }
        val menu = OverlayUiState(mouseConnected = true, gamepadConnected = true)
        assertTrue(back.visibleWhen.matches(menu))
        assertFalse(back.visibleWhen.matches(menu.copy(keyboardConnected = true)))
        assertFalse(back.visibleWhen.matches(menu.copy(inGameplay = true)))
    }

    @Test fun textFiveTierFallbackAndValidation() {
        val text = AclText.Localized(
            mapOf(
                "fr-CA" to "Sauter CA",
                "fr-BE" to "Sauter BE",
                "fr" to "Sauter",
                "es-MX" to "Saltar MX",
                "es-ES" to "Saltar ES",
                "en-GB" to "Jump UK",
                "en" to "Jump",
                "zh-TW" to "跳躍",
                "zh" to "跳跃",
            ),
        )
        // Tier 1: exact match (case-insensitive)
        assertEquals("Sauter CA", text.resolve("FR-ca"))
        // Tier 2a: bare primary tag
        assertEquals("Sauter", text.resolve("fr-FR"))
        // Tier 2b: sorted same-primary when bare primary missing
        assertEquals("Saltar ES", text.resolve("es-AR"))
        // Tier 3: English fallback (prefer bare 'en')
        assertEquals("Jump", text.resolve("de-DE"))

        val englishRegional = AclText.Localized(mapOf("en-US" to "US", "en-GB" to "UK", "ja" to "JA"))
        assertEquals("UK", englishRegional.resolve("ko-KR"))

        // Tier 4: Chinese fallback (prefer bare 'zh', then sorted 'zh-*')
        val chineseOnly = AclText.Localized(mapOf("zh-TW" to "TW", "zh-CN" to "CN", "ja" to "JA"))
        assertEquals("CN", chineseOnly.resolve("ko-KR"))
        val chineseBare = AclText.Localized(mapOf("zh-CN" to "CN", "zh" to "ZH", "ja" to "JA"))
        assertEquals("ZH", chineseBare.resolve("ko-KR"))

        // Tier 5: sorted lowercase key fallback
        val otherOnly = AclText.Localized(mapOf("pt-BR" to "BR", "de-DE" to "DE", "ko" to "KO"))
        assertEquals("DE", otherOnly.resolve("ru-RU"))

        // Reject invalid Text values
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":{}},"widgets":[]}""")
        }
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":{"en":"A","EN":"B"}},"widgets":[]}""")
        }
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":{"en":123}},"widgets":[]}""")
        }
    }

    @Test fun colorStrictlyParsesRgbAndRgbaAndRejectsOtherFormats() {
        assertEquals(0xFF112233.toInt(), AclColor.parse("#112233"))
        assertEquals(0x66112233, AclColor.parse("#11223366"))
        assertEquals(0xAABBCCDD.toInt(), AclColor.parse("#bbccddaa"))
        assertEquals("#112233", AclColor.format(0xFF112233.toInt()))
        assertEquals("#11223366", AclColor.format(0x66112233))

        for (bad in listOf("#FFF", "#FFFF", "112233", "white", "#1122334455", "#GGGGGG", " #112233")) {
            assertThrows("Expected rejection for '$bad'", AclParseException::class.java) {
                AclColor.parse(bad)
            }
        }
    }

    @Test fun supportsSizesAndRejectsInvalidRanges() {
        val raw = """
            {
              "formatVersion": 1,
              "info": { "name": "Sizes" },
              "widgets": [
                {
                  "type": "button",
                  "layout": {
                    "space": "game",
                    "x": 0.25,
                    "y": 0.75,
                    "width": { "value": 0.15, "relativeTo": "width" },
                    "height": "wrap"
                  },
                  "appearance": { "text": "Go" }
                }
              ]
            }
        """.trimIndent()
        val btn = AclLayoutSerializer.decode(raw).resolveWidgets().single() as ResolvedAclWidget.Button
        assertEquals(AclCoordinateSpace.GAME, btn.layout.space)
        assertEquals(AclSize.Relative(0.15f, AclRelativeAxis.WIDTH), btn.layout.width)
        assertEquals(AclSize.Wrap, btn.layout.height)

        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"X"},"widgets":[{"type":"button","layout":{"x":1.1}}]}""")
        }
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"X"},"widgets":[{"type":"button","layout":{"width":-5}}]}""")
        }
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"X"},"widgets":[{"type":"button","layout":{"width":{"value":1.5,"relativeTo":"height"}}}]}""")
        }
    }

    @Test fun resolvesThreePhaseAppearanceInheritanceAndNestedGroups() {
        val raw = """
            {
              "formatVersion": 1,
              "info": { "name": "Inherit" },
              "styles": {
                "base": {
                  "backgroundColor": "#10101080",
                  "cornerRadius": 12,
                  "borderColor": "#FFFFFF40",
                  "borderWidth": 2,
                  "pressed": {
                    "backgroundColor": "#202020CC",
                    "borderColor": "#FFFFFFFF"
                  }
                }
              },
              "widgets": [
                {
                  "appearance": {
                    "style": "base",
                    "cornerRadius": 20,
                    "textColor": "#00FF00",
                    "fontSize": 15,
                    "pressed": {
                      "fontSize": 17
                    }
                  },
                  "visibleWhen": { "scene": "game" },
                  "widgets": [
                    {
                      "type": "group",
                      "appearance": {
                        "borderWidth": 3
                      },
                      "visibleWhen": { "keyboardConnected": false },
                      "widgets": [
                        {
                          "type": "button",
                          "appearance": {
                            "text": "A",
                            "pressed": { "text": "A!" }
                          },
                          "action": { "key": "A" }
                        },
                        {
                          "type": "text",
                          "appearance": {
                            "text": "Label"
                          }
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val resolved = AclLayoutSerializer.decode(raw).resolveWidgets()
        assertEquals(2, resolved.size)

        val btn = resolved[0] as ResolvedAclWidget.Button
        assertEquals("acl:btn:0", btn.sourceId)
        assertEquals(0x80101010.toInt(), btn.normal.backgroundColor)
        assertEquals(20f, btn.normal.cornerRadiusDp, 0.001f)
        assertEquals(3f, btn.normal.borderWidthDp, 0.001f)
        val normalText = btn.normal.content as ResolvedContent.Text
        assertEquals("A", normalText.text.resolve(Locale.ENGLISH))
        assertEquals(0xFF00FF00.toInt(), normalText.textColor)
        assertEquals(15f, normalText.fontSizeSp, 0.001f)

        assertEquals(0xCC202020.toInt(), btn.pressed.backgroundColor)
        assertEquals(0xFFFFFFFF.toInt(), btn.pressed.borderColor)
        val pressedText = btn.pressed.content as ResolvedContent.Text
        assertEquals("A!", pressedText.text.resolve(Locale.ENGLISH))
        assertEquals(17f, pressedText.fontSizeSp, 0.001f)

        // Text widget ignores inherited pressed state and inherits group condition
        val text = resolved[1] as ResolvedAclWidget.Text
        assertEquals("Label", (text.appearance.content as ResolvedContent.Text).text.resolve(Locale.ENGLISH))
        assertTrue(text.visibleWhen.matches(OverlayUiState(inGameplay = true, keyboardConnected = false)))
        assertFalse(text.visibleWhen.matches(OverlayUiState(inGameplay = true, keyboardConnected = true)))
        assertFalse(text.visibleWhen.matches(OverlayUiState(inGameplay = false, keyboardConnected = false)))
    }

    @Test fun enforcesStyleAndContentValidityRules() {
        // Nested style inside styles object rejected
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"styles":{"a":{"style":"b"}},"widgets":[]}""")
        }
        // Unknown style reference rejected
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"button","appearance":{"style":"missing"}}]}""")
        }
        // style inside pressed rejected
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"button","appearance":{"pressed":{"style":"x"}}}]}""")
        }
        // Both text and icon in resolved normal state rejected
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"button","appearance":{"text":"Hi","icon":"assets/a.svg"}}]}""")
        }
        // Both text and icon in resolved pressed state rejected
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"button","appearance":{"text":"Hi","pressed":{"icon":"assets/a.svg"}}}]}""")
        }
        // Orphan textColor/fontSize/iconColor ignored cleanly when neither text nor icon exists
        val orphan = AclLayoutSerializer.decode(
            """{"formatVersion":1,"info":{"name":"Orphan"},"widgets":[{"type":"button","appearance":{"textColor":"#FFFFFF","fontSize":16,"iconColor":"#FF0000"}}]}""",
        ).resolveWidgets().single() as ResolvedAclWidget.Button
        assertEquals(ResolvedContent.None, orphan.normal.content)

        // Direct action, pressed, or icon on text widget rejected
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"text","action":{"key":"SPACE"}}]}""")
        }
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"text","appearance":{"text":"Hi","pressed":{"textColor":"#000000"}}}]}""")
        }
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"text","appearance":{"icon":"assets/a.svg"}}]}""")
        }
    }

    @Test fun handlesUnrecognizedAndConflictingVisibilityConditionsAsUnsatisfied() {
        val raw = """
            {
              "formatVersion": 1,
              "info": { "name": "Cond" },
              "widgets": [
                {
                  "type": "button",
                  "visibleWhen": { "futureState": true },
                  "appearance": { "text": "Future" }
                },
                {
                  "type": "group",
                  "visibleWhen": { "scene": "game" },
                  "widgets": [
                    {
                      "type": "button",
                      "visibleWhen": { "scene": "menu" },
                      "appearance": { "text": "Conflict" }
                    }
                  ]
                },
                {
                  "type": "button",
                  "visibleWhen": {},
                  "appearance": { "text": "Always" }
                }
              ]
            }
        """.trimIndent()
        val resolved = AclLayoutSerializer.decode(raw).resolveWidgets()
        val state = OverlayUiState(inGameplay = true)
        assertFalse(resolved[0].visibleWhen.matches(state))
        assertFalse(resolved[1].visibleWhen.matches(state))
        assertTrue(resolved[2].visibleWhen.matches(state))
    }

    @Test fun rejectsLegacyV12WrongFormatVersionAndUnsafeIconPaths() {
        // Legacy Zalith v12 JSON (missing formatVersion)
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"info":{"name":{"default":"Old"}},"layers":[],"editorVersion":12}""")
        }
        // Wrong formatVersion
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":2,"info":{"name":"Future"},"widgets":[]}""")
        }
        // Non-integer formatVersion
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1.5,"info":{"name":"Float"},"widgets":[]}""")
        }
        // Unsafe or non-SVG icon paths
        for (badPath in listOf("../evil.svg", "/abs/a.svg", "https://example.com/a.svg", "assets/a.png")) {
            assertThrows("Expected rejection for '$badPath'", AclParseException::class.java) {
                AclLayoutSerializer.decode(
                    """{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"button","appearance":{"icon":"$badPath"}}]}""",
                )
            }
        }
        // Whitespace in localized language tag or action.key rejected
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":{"en US":"Hi"}},"widgets":[]}""")
        }
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"button","action":{"key":"   "}}]}""")
        }
        assertThrows(AclParseException::class.java) {
            AclLayoutSerializer.decode("""{"formatVersion":1,"info":{"name":"Bad"},"widgets":[{"type":"button","action":{"key":"LEFT SHIFT"}}]}""")
        }
    }

    @Test fun doubleStyleInheritanceAndTextIgnoringInheritedPressedAndIconColor() {
        val raw = """
            {
              "formatVersion": 1,
              "info": { "name": "DoubleStyle" },
              "styles": {
                "groupStyle": {
                  "backgroundColor": "#11111180",
                  "cornerRadius": 10,
                  "borderColor": "#FFFFFF20",
                  "borderWidth": 1,
                  "iconColor": "#00FF00",
                  "pressed": {
                    "backgroundColor": "#FFFFFF44",
                    "textColor": "#000000"
                  }
                },
                "childStyle": {
                  "backgroundColor": "#223344CC",
                  "textColor": "#DDEEFF",
                  "fontSize": 16
                }
              },
              "widgets": [
                {
                  "type": "group",
                  "appearance": { "style": "groupStyle" },
                  "widgets": [
                    {
                      "type": "button",
                      "appearance": {
                        "style": "childStyle",
                        "text": "Play"
                      },
                      "action": { "key": "RETURN" }
                    },
                    {
                      "type": "text",
                      "appearance": {
                        "style": "childStyle",
                        "text": "Info"
                      }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val resolved = AclLayoutSerializer.decode(raw).resolveWidgets()
        assertEquals(2, resolved.size)

        val btn = resolved[0] as ResolvedAclWidget.Button
        // childStyle overrides groupStyle's backgroundColor while preserving groupStyle's cornerRadius & pressed
        assertEquals(0xCC223344.toInt(), btn.normal.backgroundColor)
        assertEquals(10f, btn.normal.cornerRadiusDp, 0.001f)
        assertEquals(0x44FFFFFF, btn.pressed.backgroundColor)
        val btnNormalText = btn.normal.content as ResolvedContent.Text
        assertEquals(0xFFDDEEFF.toInt(), btnNormalText.textColor)
        assertEquals(16f, btnNormalText.fontSizeSp, 0.001f)
        val btnPressedText = btn.pressed.content as ResolvedContent.Text
        assertEquals(0xFF000000.toInt(), btnPressedText.textColor)

        // Text inherits common appearance & text color/fontSize, safely ignores inherited pressed & iconColor
        val text = resolved[1] as ResolvedAclWidget.Text
        assertEquals(0xCC223344.toInt(), text.appearance.backgroundColor)
        assertEquals(10f, text.appearance.cornerRadiusDp, 0.001f)
        val txtContent = text.appearance.content as ResolvedContent.Text
        assertEquals("Info", txtContent.text.resolve(Locale.ENGLISH))
        assertEquals(0xFFDDEEFF.toInt(), txtContent.textColor)
    }
}
