/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.anmican.overlay.io.LayoutResourcePath

/**
 * Strict parser and canonical encoder for ACL 1.0 `layout.json` files.
 */
object AclLayoutSerializer {
    private val json = Json {
        isLenient = false
        prettyPrint = true
    }

    fun decode(rawJson: String): AclControlLayout {
        val cleaned = rawJson.removePrefix("\uFEFF")
        val rootElement = try {
            json.parseToJsonElement(cleaned)
        } catch (error: SerializationException) {
            throw AclParseException("Malformed ACL JSON: ${error.message}", error)
        }
        val root = rootElement as? JsonObject
            ?: throw AclParseException("ACL layout root must be a JSON object")

        val formatVersion = parseFormatVersion(root["formatVersion"])
        if (formatVersion != ACL_SUPPORTED_FORMAT_VERSION) {
            throw AclParseException(
                "Unsupported ACL formatVersion: $formatVersion (expected $ACL_SUPPORTED_FORMAT_VERSION)",
            )
        }

        val info = parseInfo(root["info"])
        val styles = parseStyles(root["styles"])
        val widgetsElement = root["widgets"]
            ?: throw AclParseException("Missing required 'widgets' array")
        val widgetsArray = widgetsElement as? JsonArray
            ?: throw AclParseException("'widgets' must be a JSON array")
        val widgets = widgetsArray.mapIndexed { index, element ->
            parseNode(element, path = "widgets[$index]")
        }

        val layout = AclControlLayout(
            formatVersion = formatVersion,
            info = info,
            styles = styles,
            widgets = widgets,
        )
        // Fail fast on unknown shared style references or conflicting resolved appearances.
        AclLayoutResolver.resolve(layout)
        return layout
    }

    fun encode(layout: AclControlLayout): String {
        val root = buildJsonObject {
            put("formatVersion", layout.formatVersion)
            put("info", encodeInfo(layout.info))
            if (layout.styles.isNotEmpty()) {
                put("styles", buildJsonObject {
                    for ((name, spec) in layout.styles) {
                        put(name, encodeAppearance(spec))
                    }
                })
            }
            put("widgets", buildJsonArray {
                layout.widgets.forEach { add(encodeNode(it)) }
            })
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    private fun parseFormatVersion(element: JsonElement?): Int {
        if (element == null) {
            throw AclParseException("Missing required 'formatVersion' integer")
        }
        val primitive = element as? JsonPrimitive
            ?: throw AclParseException("'formatVersion' must be an integer")
        if (primitive.isString || primitive.booleanOrNull != null) {
            throw AclParseException("'formatVersion' must be an integer, got ${primitive.content}")
        }
        val longVal = primitive.longOrNull
            ?: throw AclParseException("'formatVersion' must be an integer, got ${primitive.content}")
        if (longVal < Int.MIN_VALUE || longVal > Int.MAX_VALUE) {
            throw AclParseException("'formatVersion' out of range: $longVal")
        }
        return longVal.toInt()
    }

    private fun parseInfo(element: JsonElement?): AclLayoutInfo {
        val obj = element as? JsonObject
            ?: throw AclParseException("Missing or invalid 'info' object")
        val nameElement = obj["name"]
            ?: throw AclParseException("Missing required 'info.name'")
        val name = parseText(nameElement, "info.name")
        val author = obj["author"]?.let { parseText(it, "info.author") }
        val description = obj["description"]?.let { parseText(it, "info.description") }
        val version = obj["version"]?.let { parseStrictString(it, "info.version") }
        return AclLayoutInfo(
            name = name,
            author = author,
            description = description,
            version = version,
        )
    }

    private fun parseText(element: JsonElement, field: String): AclText = when (element) {
        is JsonPrimitive -> {
            if (!element.isString) {
                throw AclParseException("$field must be a string or localized object")
            }
            AclText.Plain(element.content)
        }
        is JsonObject -> {
            if (element.isEmpty()) {
                throw AclParseException("$field localized Text object must not be empty")
            }
            val map = LinkedHashMap<String, String>(element.size)
            for ((tag, value) in element) {
                map[tag] = parseStrictString(value, "$field.$tag")
            }
            AclText.Localized(map)
        }
        else -> throw AclParseException("$field must be a string or localized object")
    }

    private fun parseStyles(element: JsonElement?): Map<String, AclAppearanceSpec> {
        if (element == null) return emptyMap()
        val obj = element as? JsonObject
            ?: throw AclParseException("'styles' must be a JSON object")
        val styles = LinkedHashMap<String, AclAppearanceSpec>(obj.size)
        for ((name, value) in obj) {
            if (name.isBlank()) throw AclParseException("Style name must not be blank")
            styles[name] = parseAppearance(
                element = value,
                field = "styles.$name",
                allowStyleRef = false,
                allowPressed = true,
                allowIcon = true,
            )
        }
        return styles
    }

    private fun parseNode(element: JsonElement, path: String): AclNode {
        val obj = element as? JsonObject
            ?: throw AclParseException("$path must be a JSON object")
        val typeElement = obj["type"]
        val type = when {
            typeElement == null -> {
                if (obj["widgets"] is JsonArray) {
                    "group"
                } else {
                    throw AclParseException("$path must declare 'type' or be a group with a 'widgets' array")
                }
            }
            else -> parseStrictString(typeElement, "$path.type")
        }

        return when (type) {
            "group" -> {
                val childrenEl = obj["widgets"]
                    ?: throw AclParseException("$path group must contain a 'widgets' array")
                val childrenArray = childrenEl as? JsonArray
                    ?: throw AclParseException("$path.widgets must be a JSON array")
                val children = childrenArray.mapIndexed { idx, child ->
                    parseNode(child, "$path.widgets[$idx]")
                }
                val appearance = obj["appearance"]?.let {
                    parseAppearance(
                        element = it,
                        field = "$path.appearance",
                        allowStyleRef = true,
                        allowPressed = true,
                        allowIcon = true,
                    )
                }
                val visibleWhen = parseVisibleWhen(obj["visibleWhen"], "$path.visibleWhen")
                AclNode.Group(widgets = children, appearance = appearance, visibleWhen = visibleWhen)
            }

            "button" -> {
                val defaultLayout = AclNode.Button.defaultLayout()
                val layout = obj["layout"]?.let { parseLayout(it, defaultLayout, "$path.layout") } ?: defaultLayout
                val appearance = obj["appearance"]?.let {
                    parseAppearance(
                        element = it,
                        field = "$path.appearance",
                        allowStyleRef = true,
                        allowPressed = true,
                        allowIcon = true,
                    )
                }
                val action = obj["action"]?.let { parseAction(it, "$path.action") }
                val visibleWhen = parseVisibleWhen(obj["visibleWhen"], "$path.visibleWhen")
                AclNode.Button(
                    layout = layout,
                    appearance = appearance,
                    action = action,
                    visibleWhen = visibleWhen,
                )
            }

            "text" -> {
                if (obj.containsKey("action")) {
                    throw AclParseException("$path text widget does not support 'action'")
                }
                val defaultLayout = AclNode.Text.defaultLayout()
                val layout = obj["layout"]?.let { parseLayout(it, defaultLayout, "$path.layout") } ?: defaultLayout
                val appearance = obj["appearance"]?.let {
                    parseAppearance(
                        element = it,
                        field = "$path.appearance",
                        allowStyleRef = true,
                        allowPressed = false,
                        allowIcon = false,
                    )
                }
                val visibleWhen = parseVisibleWhen(obj["visibleWhen"], "$path.visibleWhen")
                AclNode.Text(
                    layout = layout,
                    appearance = appearance,
                    visibleWhen = visibleWhen,
                )
            }

            else -> throw AclParseException("Unknown widget type '$type' at $path")
        }
    }

    private fun parseLayout(
        element: JsonElement,
        defaults: AclWidgetLayout,
        field: String,
    ): AclWidgetLayout {
        val obj = element as? JsonObject
            ?: throw AclParseException("$field must be a JSON object")
        val space = obj["space"]?.let {
            when (val raw = parseStrictString(it, "$field.space")) {
                "screen" -> AclCoordinateSpace.SCREEN
                "game" -> AclCoordinateSpace.GAME
                else -> throw AclParseException("Invalid coordinate space '$raw' at $field.space")
            }
        } ?: defaults.space
        val x = obj["x"]?.let { parseUnitRatio(it, "$field.x") } ?: defaults.x
        val y = obj["y"]?.let { parseUnitRatio(it, "$field.y") } ?: defaults.y
        val width = obj["width"]?.let { parseSize(it, "$field.width") } ?: defaults.width
        val height = obj["height"]?.let { parseSize(it, "$field.height") } ?: defaults.height
        return AclWidgetLayout(space = space, x = x, y = y, width = width, height = height)
    }

    private fun parseSize(element: JsonElement, field: String): AclSize = when (element) {
        is JsonPrimitive -> {
            if (element.isString) {
                if (element.content == "wrap") {
                    AclSize.Wrap
                } else {
                    throw AclParseException("Invalid size string '${element.content}' at $field (expected 'wrap')")
                }
            } else {
                val num = parseFiniteFloat(element, field)
                if (num < 0f) throw AclParseException("Size at $field must be non-negative: $num")
                AclSize.Dp(num)
            }
        }
        is JsonObject -> {
            val valEl = element["value"] ?: throw AclParseException("Missing 'value' in relative size at $field")
            val axisEl = element["relativeTo"] ?: throw AclParseException("Missing 'relativeTo' in relative size at $field")
            val ratio = parseUnitRatio(valEl, "$field.value")
            val axis = when (val raw = parseStrictString(axisEl, "$field.relativeTo")) {
                "width" -> AclRelativeAxis.WIDTH
                "height" -> AclRelativeAxis.HEIGHT
                else -> throw AclParseException("Invalid relativeTo '$raw' at $field.relativeTo")
            }
            AclSize.Relative(ratio, axis)
        }
        else -> throw AclParseException("Invalid size at $field")
    }

    private fun parseAppearance(
        element: JsonElement,
        field: String,
        allowStyleRef: Boolean,
        allowPressed: Boolean,
        allowIcon: Boolean,
    ): AclAppearanceSpec {
        val obj = element as? JsonObject
            ?: throw AclParseException("$field must be a JSON object")
        val styleRef = obj["style"]?.let {
            if (!allowStyleRef) {
                throw AclParseException("$field must not contain 'style'")
            }
            parseStrictString(it, "$field.style").also { s ->
                if (s.isBlank()) throw AclParseException("$field.style must not be blank")
            }
        }
        if (!allowPressed && obj.containsKey("pressed")) {
            throw AclParseException("$field does not support 'pressed'")
        }
        if (!allowIcon && (obj.containsKey("icon") || obj.containsKey("iconColor"))) {
            throw AclParseException("$field does not support icon properties")
        }

        val pressed = obj["pressed"]?.let { parseAppearanceOverride(it, "$field.pressed") }
        return AclAppearanceSpec(
            style = styleRef,
            backgroundColor = obj["backgroundColor"]?.let { AclColor.parse(parseStrictString(it, "$field.backgroundColor")) },
            cornerRadius = obj["cornerRadius"]?.let { parseNonNegativeFloat(it, "$field.cornerRadius") },
            borderColor = obj["borderColor"]?.let { AclColor.parse(parseStrictString(it, "$field.borderColor")) },
            borderWidth = obj["borderWidth"]?.let { parseNonNegativeFloat(it, "$field.borderWidth") },
            text = obj["text"]?.let { parseText(it, "$field.text") },
            textColor = obj["textColor"]?.let { AclColor.parse(parseStrictString(it, "$field.textColor")) },
            fontSize = obj["fontSize"]?.let { parsePositiveFloat(it, "$field.fontSize") },
            icon = obj["icon"]?.let { parseSvgIconPath(it, "$field.icon") },
            iconColor = obj["iconColor"]?.let { AclColor.parse(parseStrictString(it, "$field.iconColor")) },
            pressed = pressed,
        )
    }

    private fun parseAppearanceOverride(element: JsonElement, field: String): AclAppearanceOverride {
        val obj = element as? JsonObject
            ?: throw AclParseException("$field must be a JSON object")
        if (obj.containsKey("style")) {
            throw AclParseException("$field must not contain 'style'")
        }
        if (obj.containsKey("pressed")) {
            throw AclParseException("$field must not contain nested 'pressed'")
        }
        return AclAppearanceOverride(
            backgroundColor = obj["backgroundColor"]?.let { AclColor.parse(parseStrictString(it, "$field.backgroundColor")) },
            cornerRadius = obj["cornerRadius"]?.let { parseNonNegativeFloat(it, "$field.cornerRadius") },
            borderColor = obj["borderColor"]?.let { AclColor.parse(parseStrictString(it, "$field.borderColor")) },
            borderWidth = obj["borderWidth"]?.let { parseNonNegativeFloat(it, "$field.borderWidth") },
            text = obj["text"]?.let { parseText(it, "$field.text") },
            textColor = obj["textColor"]?.let { AclColor.parse(parseStrictString(it, "$field.textColor")) },
            fontSize = obj["fontSize"]?.let { parsePositiveFloat(it, "$field.fontSize") },
            icon = obj["icon"]?.let { parseSvgIconPath(it, "$field.icon") },
            iconColor = obj["iconColor"]?.let { AclColor.parse(parseStrictString(it, "$field.iconColor")) },
        )
    }

    private fun parseSvgIconPath(element: JsonElement, field: String): String {
        val raw = parseStrictString(element, field)
        val segments = LayoutResourcePath.normalizeRelativePath(raw)
            ?: throw AclParseException("Invalid icon asset path '$raw' at $field")
        val normalized = segments.joinToString("/")
        if (!normalized.endsWith(".svg", ignoreCase = true)) {
            throw AclParseException("ACL 1.0 icon asset '$raw' at $field must be an SVG file")
        }
        return normalized
    }

    private fun parseAction(element: JsonElement, field: String): AclAction {
        val obj = element as? JsonObject
            ?: throw AclParseException("$field must be a JSON object")
        val type = obj["type"]?.let { parseStrictString(it, "$field.type") } ?: "input"
        if (type != "input") {
            throw AclParseException("Unsupported action type '$type' at $field (expected 'input')")
        }
        val keyElement = obj["key"] ?: throw AclParseException("Missing required '$field.key'")
        val key = parseStrictString(keyElement, "$field.key")
        if (key.isBlank() || key.any { it.isWhitespace() }) {
            throw AclParseException("'$field.key' must be a non-empty identifier without whitespace")
        }
        return AclAction.Input(key = key)
    }

    private fun parseVisibleWhen(element: JsonElement?, field: String): AclVisibilityCondition {
        if (element == null) return AclVisibilityCondition()
        val obj = element as? JsonObject
            ?: throw AclParseException("$field must be a JSON object")
        if (obj.isEmpty()) return AclVisibilityCondition()

        var scene: AclScene? = null
        var keyboardConnected: Boolean? = null
        var mouseConnected: Boolean? = null
        var gamepadConnected: Boolean? = null
        var textInputActive: Boolean? = null
        var unsatisfiable = false

        for ((key, value) in obj) {
            when (key) {
                "scene" -> {
                    val prim = value as? JsonPrimitive
                    when {
                        prim != null && prim.isString && prim.content == "game" -> scene = AclScene.GAME
                        prim != null && prim.isString && prim.content == "menu" -> scene = AclScene.MENU
                        else -> unsatisfiable = true
                    }
                }
                "keyboardConnected" -> {
                    val boolVal = (value as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
                    if (boolVal != null) keyboardConnected = boolVal else unsatisfiable = true
                }
                "mouseConnected" -> {
                    val boolVal = (value as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
                    if (boolVal != null) mouseConnected = boolVal else unsatisfiable = true
                }
                "gamepadConnected" -> {
                    val boolVal = (value as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
                    if (boolVal != null) gamepadConnected = boolVal else unsatisfiable = true
                }
                "textInputActive" -> {
                    val boolVal = (value as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
                    if (boolVal != null) textInputActive = boolVal else unsatisfiable = true
                }
                else -> {
                    // Per ACL 1.0 Section 9.1: unrecognized conditions evaluate as not satisfied.
                    unsatisfiable = true
                }
            }
        }
        return AclVisibilityCondition(
            scene = scene,
            keyboardConnected = keyboardConnected,
            mouseConnected = mouseConnected,
            gamepadConnected = gamepadConnected,
            textInputActive = textInputActive,
            unsatisfiable = unsatisfiable,
        )
    }

    private fun parseStrictString(element: JsonElement, field: String): String {
        val prim = element as? JsonPrimitive
            ?: throw AclParseException("$field must be a string")
        if (!prim.isString || element === JsonNull) {
            throw AclParseException("$field must be a string")
        }
        return prim.content
    }

    private fun parseFiniteFloat(element: JsonElement, field: String): Float {
        val prim = element as? JsonPrimitive
            ?: throw AclParseException("$field must be a number")
        if (prim.isString || prim.booleanOrNull != null) {
            throw AclParseException("$field must be a number, got ${prim.content}")
        }
        val num = prim.doubleOrNull
            ?: throw AclParseException("$field must be a number, got ${prim.content}")
        if (!num.isFinite()) {
            throw AclParseException("$field must be finite, got $num")
        }
        return num.toFloat()
    }

    private fun parseUnitRatio(element: JsonElement, field: String): Float {
        val value = parseFiniteFloat(element, field)
        if (value < 0f || value > 1f) {
            throw AclParseException("$field must be between 0 and 1, got $value")
        }
        return value
    }

    private fun parseNonNegativeFloat(element: JsonElement, field: String): Float {
        val value = parseFiniteFloat(element, field)
        if (value < 0f) {
            throw AclParseException("$field must be non-negative, got $value")
        }
        return value
    }

    private fun parsePositiveFloat(element: JsonElement, field: String): Float {
        val value = parseFiniteFloat(element, field)
        if (value <= 0f) {
            throw AclParseException("$field must be greater than 0, got $value")
        }
        return value
    }

    private fun encodeInfo(info: AclLayoutInfo): JsonObject = buildJsonObject {
        put("name", encodeText(info.name))
        info.author?.let { put("author", encodeText(it)) }
        info.description?.let { put("description", encodeText(it)) }
        info.version?.let { put("version", it) }
    }

    private fun encodeText(text: AclText): JsonElement = when (text) {
        is AclText.Plain -> JsonPrimitive(text.value)
        is AclText.Localized -> buildJsonObject {
            for ((tag, value) in text.translations) put(tag, value)
        }
    }

    private fun encodeNode(node: AclNode): JsonObject = buildJsonObject {
        when (node) {
            is AclNode.Button -> {
                put("type", "button")
                put("layout", encodeLayout(node.layout))
                node.appearance?.takeIf { !it.isEmpty() }?.let { put("appearance", encodeAppearance(it)) }
                node.action?.let { put("action", encodeAction(it)) }
                if (!node.visibleWhen.isUnconditional()) {
                    put("visibleWhen", encodeVisibleWhen(node.visibleWhen))
                }
            }
            is AclNode.Text -> {
                put("type", "text")
                put("layout", encodeLayout(node.layout))
                node.appearance?.takeIf { !it.isEmpty() }?.let { put("appearance", encodeAppearance(it)) }
                if (!node.visibleWhen.isUnconditional()) {
                    put("visibleWhen", encodeVisibleWhen(node.visibleWhen))
                }
            }
            is AclNode.Group -> {
                put("type", "group")
                node.appearance?.takeIf { !it.isEmpty() }?.let { put("appearance", encodeAppearance(it)) }
                if (!node.visibleWhen.isUnconditional()) {
                    put("visibleWhen", encodeVisibleWhen(node.visibleWhen))
                }
                put("widgets", buildJsonArray {
                    node.widgets.forEach { add(encodeNode(it)) }
                })
            }
        }
    }

    private fun encodeLayout(layout: AclWidgetLayout): JsonObject = buildJsonObject {
        put("space", if (layout.space == AclCoordinateSpace.GAME) "game" else "screen")
        put("x", layout.x)
        put("y", layout.y)
        put("width", encodeSize(layout.width))
        put("height", encodeSize(layout.height))
    }

    private fun encodeSize(size: AclSize): JsonElement = when (size) {
        is AclSize.Dp -> JsonPrimitive(size.value)
        AclSize.Wrap -> JsonPrimitive("wrap")
        is AclSize.Relative -> buildJsonObject {
            put("value", size.value)
            put("relativeTo", if (size.relativeTo == AclRelativeAxis.WIDTH) "width" else "height")
        }
    }

    private fun encodeAppearance(spec: AclAppearanceSpec): JsonObject = buildJsonObject {
        spec.style?.let { put("style", it) }
        spec.backgroundColor?.let { put("backgroundColor", AclColor.format(it)) }
        spec.cornerRadius?.let { put("cornerRadius", it) }
        spec.borderColor?.let { put("borderColor", AclColor.format(it)) }
        spec.borderWidth?.let { put("borderWidth", it) }
        spec.text?.let { put("text", encodeText(it)) }
        spec.textColor?.let { put("textColor", AclColor.format(it)) }
        spec.fontSize?.let { put("fontSize", it) }
        spec.icon?.let { put("icon", it) }
        spec.iconColor?.let { put("iconColor", AclColor.format(it)) }
        spec.pressed?.takeIf { !it.isEmpty() }?.let { pressed ->
            put("pressed", buildJsonObject {
                pressed.backgroundColor?.let { put("backgroundColor", AclColor.format(it)) }
                pressed.cornerRadius?.let { put("cornerRadius", it) }
                pressed.borderColor?.let { put("borderColor", AclColor.format(it)) }
                pressed.borderWidth?.let { put("borderWidth", it) }
                pressed.text?.let { put("text", encodeText(it)) }
                pressed.textColor?.let { put("textColor", AclColor.format(it)) }
                pressed.fontSize?.let { put("fontSize", it) }
                pressed.icon?.let { put("icon", it) }
                pressed.iconColor?.let { put("iconColor", AclColor.format(it)) }
            })
        }
    }

    private fun encodeAction(action: AclAction): JsonObject = when (action) {
        is AclAction.Input -> buildJsonObject {
            put("type", "input")
            put("key", action.key)
        }
    }

    private fun encodeVisibleWhen(condition: AclVisibilityCondition): JsonObject = buildJsonObject {
        condition.scene?.let { put("scene", if (it == AclScene.GAME) "game" else "menu") }
        condition.keyboardConnected?.let { put("keyboardConnected", it) }
        condition.mouseConnected?.let { put("mouseConnected", it) }
        condition.gamepadConnected?.let { put("gamepadConnected", it) }
        condition.textInputActive?.let { put("textInputActive", it) }
    }
}
