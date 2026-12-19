/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import android.graphics.Color
import org.anmican.overlay.view.OverlayStyle

/**
 * Resolves an [AclControlLayout] into a flat, pre-order list of [ResolvedAclWidget] instances
 * following ACL 1.0 Section 7.3 (shared style expansion -> group inheritance -> pressed override)
 * and Section 9 (conjunctive visibility conditions).
 */
internal object AclLayoutResolver {
    private const val DEFAULT_BUTTON_FONT_SIZE_SP = 13f
    private const val DEFAULT_TEXT_FONT_SIZE_SP = 14f

    private data class MergedAppearance(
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
        fun merge(higher: MergedAppearance): MergedAppearance = MergedAppearance(
            backgroundColor = higher.backgroundColor ?: backgroundColor,
            cornerRadius = higher.cornerRadius ?: cornerRadius,
            borderColor = higher.borderColor ?: borderColor,
            borderWidth = higher.borderWidth ?: borderWidth,
            text = higher.text ?: text,
            textColor = higher.textColor ?: textColor,
            fontSize = higher.fontSize ?: fontSize,
            icon = higher.icon ?: icon,
            iconColor = higher.iconColor ?: iconColor,
            pressed = when {
                pressed == null -> higher.pressed
                higher.pressed == null -> pressed
                else -> pressed.mergedWith(higher.pressed)
            },
        )
    }

    fun resolve(layout: AclControlLayout): List<ResolvedAclWidget> {
        val result = mutableListOf<ResolvedAclWidget>()
        var buttonIndex = 0

        fun visit(
            nodes: List<AclNode>,
            inheritedAppearance: MergedAppearance,
            inheritedCondition: AclVisibilityCondition,
        ) {
            for (node in nodes) {
                when (node) {
                    is AclNode.Group -> {
                        val expanded = expandStyle(node.appearance, layout.styles)
                        val nextAppearance = inheritedAppearance.merge(expanded)
                        val nextCondition = inheritedCondition.and(node.visibleWhen)
                        visit(node.widgets, nextAppearance, nextCondition)
                    }

                    is AclNode.Button -> {
                        val expanded = expandStyle(node.appearance, layout.styles)
                        val merged = inheritedAppearance.merge(expanded)
                        val normal = resolveButtonState(merged)
                        val pressed = resolveButtonPressedState(merged)
                        result += ResolvedAclWidget.Button(
                            sourceId = "acl:btn:${buttonIndex++}",
                            layout = node.layout,
                            normal = normal,
                            pressed = pressed,
                            action = node.action,
                            visibleWhen = inheritedCondition.and(node.visibleWhen),
                        )
                    }

                    is AclNode.Text -> {
                        val expanded = expandStyle(node.appearance, layout.styles)
                        val merged = inheritedAppearance.merge(expanded)
                        val appearance = resolveTextState(merged)
                        result += ResolvedAclWidget.Text(
                            layout = node.layout,
                            appearance = appearance,
                            visibleWhen = inheritedCondition.and(node.visibleWhen),
                        )
                    }
                }
            }
        }

        visit(layout.widgets, MergedAppearance(), AclVisibilityCondition())
        return result
    }

    private fun expandStyle(
        spec: AclAppearanceSpec?,
        styles: Map<String, AclAppearanceSpec>,
    ): MergedAppearance {
        if (spec == null) return MergedAppearance()
        val own = spec.toMerged()
        val styleName = spec.style ?: return own
        val referenced = styles[styleName]
            ?: throw AclParseException("Unknown shared style '$styleName'")
        if (referenced.style != null) {
            throw AclParseException("Shared style '$styleName' must not reference another style")
        }
        return referenced.toMerged().merge(own)
    }

    private fun AclAppearanceSpec.toMerged(): MergedAppearance = MergedAppearance(
        backgroundColor = backgroundColor,
        cornerRadius = cornerRadius,
        borderColor = borderColor,
        borderWidth = borderWidth,
        text = text,
        textColor = textColor,
        fontSize = fontSize,
        icon = icon,
        iconColor = iconColor,
        pressed = pressed,
    )

    private fun resolveButtonState(merged: MergedAppearance): ResolvedAppearanceState {
        val content = resolveContent(
            text = merged.text,
            textColor = merged.textColor,
            fontSize = merged.fontSize,
            icon = merged.icon,
            iconColor = merged.iconColor,
            defaultTextColor = OverlayStyle.TEXT_PRIMARY_COLOR,
            defaultFontSizeSp = DEFAULT_BUTTON_FONT_SIZE_SP,
            contextLabel = "button normal",
        )
        return ResolvedAppearanceState(
            backgroundColor = merged.backgroundColor ?: OverlayStyle.BASE_FILL_COLOR,
            cornerRadiusDp = merged.cornerRadius ?: OverlayStyle.RADIUS_CONTROL_DP,
            borderColor = merged.borderColor ?: OverlayStyle.OUTER_BORDER_COLOR,
            borderWidthDp = merged.borderWidth ?: OverlayStyle.BORDER_WIDTH_DP,
            content = content,
        )
    }

    private fun resolveButtonPressedState(merged: MergedAppearance): ResolvedAppearanceState {
        val override = merged.pressed
        val pressedMerged = if (override == null) {
            merged
        } else {
            MergedAppearance(
                backgroundColor = override.backgroundColor ?: merged.backgroundColor,
                cornerRadius = override.cornerRadius ?: merged.cornerRadius,
                borderColor = override.borderColor ?: merged.borderColor,
                borderWidth = override.borderWidth ?: merged.borderWidth,
                text = override.text ?: merged.text,
                textColor = override.textColor ?: merged.textColor,
                fontSize = override.fontSize ?: merged.fontSize,
                icon = override.icon ?: merged.icon,
                iconColor = override.iconColor ?: merged.iconColor,
            )
        }
        val content = resolveContent(
            text = pressedMerged.text,
            textColor = pressedMerged.textColor,
            fontSize = pressedMerged.fontSize,
            icon = pressedMerged.icon,
            iconColor = pressedMerged.iconColor,
            defaultTextColor = OverlayStyle.TEXT_PRIMARY_COLOR,
            defaultFontSizeSp = DEFAULT_BUTTON_FONT_SIZE_SP,
            contextLabel = "button pressed",
        )
        return ResolvedAppearanceState(
            backgroundColor = pressedMerged.backgroundColor ?: OverlayStyle.BASE_FILL_COLOR,
            cornerRadiusDp = pressedMerged.cornerRadius ?: OverlayStyle.RADIUS_CONTROL_DP,
            borderColor = pressedMerged.borderColor ?: OverlayStyle.OUTER_BORDER_COLOR,
            borderWidthDp = pressedMerged.borderWidth ?: OverlayStyle.BORDER_WIDTH_DP,
            content = content,
        )
    }

    private fun resolveTextState(merged: MergedAppearance): ResolvedAppearanceState {
        if (merged.icon != null) {
            throw AclParseException("text widget does not support icon content (icon='${merged.icon}')")
        }
        val content = resolveContent(
            text = merged.text,
            textColor = merged.textColor,
            fontSize = merged.fontSize,
            icon = null,
            iconColor = null,
            defaultTextColor = OverlayStyle.TEXT_PRIMARY_COLOR,
            defaultFontSizeSp = DEFAULT_TEXT_FONT_SIZE_SP,
            contextLabel = "text",
        )
        return ResolvedAppearanceState(
            backgroundColor = merged.backgroundColor ?: Color.TRANSPARENT,
            cornerRadiusDp = merged.cornerRadius ?: 0f,
            borderColor = merged.borderColor ?: Color.TRANSPARENT,
            borderWidthDp = merged.borderWidth ?: 0f,
            content = content,
        )
    }

    private fun resolveContent(
        text: AclText?,
        textColor: Int?,
        fontSize: Float?,
        icon: String?,
        iconColor: Int?,
        defaultTextColor: Int,
        defaultFontSizeSp: Float,
        contextLabel: String,
    ): ResolvedContent {
        if (text != null && icon != null) {
            throw AclParseException("Resolved $contextLabel appearance must not contain both text and icon")
        }
        return when {
            text != null -> ResolvedContent.Text(
                text = text,
                textColor = textColor ?: defaultTextColor,
                fontSizeSp = fontSize ?: defaultFontSizeSp,
            )
            icon != null -> ResolvedContent.Icon(
                assetPath = icon,
                iconColor = iconColor,
            )
            else -> ResolvedContent.None
        }
    }
}
