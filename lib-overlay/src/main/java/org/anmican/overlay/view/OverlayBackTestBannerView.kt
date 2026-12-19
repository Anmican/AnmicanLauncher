/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt
import org.anmican.overlay.R

/**
 * Compact frosted top-center banner for guided Back = ESC testing with clear visual hierarchy.
 */
@SuppressLint("ViewConstructor")
internal class OverlayBackTestBannerView(
    context: Context,
    private var usesCallback: Boolean,
    onModeChanged: (Boolean) -> Unit,
    onSave: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) : LinearLayout(context) {

    private val statusDot = View(context)
    private val titleView = TextView(context).apply {
        textSize = 13f
        setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
        setTypeface(typeface, Typeface.BOLD)
    }
    private val messageView = TextView(context).apply {
        textSize = 11.5f
        setTextColor(OverlayStyle.TEXT_SECONDARY_COLOR)
        setPadding(0, dp(3f), 0, dp(8f))
    }
    private val switchButton = ghostChip("") {
        usesCallback = !usesCallback
        onModeChanged(usesCallback)
        render(triggered = false)
    }
    private val saveButton = TextView(context).apply {
        text = context.getString(R.string.overlay_works_save)
        textSize = 11.5f
        setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
        isFocusable = false
        isClickable = true
        setPadding(dp(12f), dp(5.5f), dp(12f), dp(5.5f))
        setOnClickListener {
            if (this@OverlayBackTestBannerView.isEnabled) {
                onSave(usesCallback)
                onDismiss()
            }
        }
    }

    init {
        orientation = VERTICAL
        isClickable = true
        isFocusable = false
        setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        background = GradientDrawable().apply {
            cornerRadius = OverlayStyle.dp(context, 14f)
            setColor(OverlayStyle.PANEL_BG_COLOR)
            setStroke(dp(OverlayStyle.BORDER_WIDTH_DP).coerceAtLeast(1), OverlayStyle.PANEL_BORDER_COLOR)
        }

        val dotSize = dp(8f)
        val titleRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(statusDot, LayoutParams(dotSize, dotSize).apply { marginEnd = dp(7f) })
            addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }

        val buttonRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(switchButton)
            addView(saveButton, spacedParams())
            addView(ghostChip(context.getString(R.string.overlay_close), onDismiss), spacedParams())
        }

        addView(titleRow)
        addView(messageView)
        addView(buttonRow)
        render(triggered = false)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxW = (context.resources.displayMetrics.widthPixels - dp(48f)).coerceAtMost(dp(500f))
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST),
            heightMeasureSpec,
        )
    }

    fun applyInsets(insets: WindowInsets?) {
        val safeTop = insets?.getInsetsIgnoringVisibility(
            WindowInsets.Type.displayCutout() or WindowInsets.Type.systemBars(),
        )?.top ?: 0
        val params = layoutParams as FrameLayout.LayoutParams
        val topMargin = dp(10f) + safeTop
        if (params.topMargin != topMargin) {
            params.topMargin = topMargin
            layoutParams = params
        }
    }

    fun showTriggered() {
        if (isEnabled) render(triggered = true)
    }

    private fun render(triggered: Boolean) {
        val modeName = if (usesCallback) {
            context.getString(R.string.overlay_new_callback)
        } else {
            context.getString(R.string.overlay_legacy_back_key)
        }
        val switchLabel = if (usesCallback) {
            context.getString(R.string.overlay_use_legacy_back)
        } else {
            context.getString(R.string.overlay_use_new_callback)
        }
        titleView.text = if (triggered) {
            context.getString(R.string.overlay_back_received, modeName)
        } else {
            context.getString(R.string.overlay_test_back_mapping, modeName)
        }
        messageView.text = if (triggered) {
            context.getString(R.string.overlay_back_test_success)
        } else {
            context.getString(R.string.overlay_back_test_instructions)
        }
        switchButton.text = switchLabel

        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (triggered) OverlayStyle.SUCCESS_COLOR else OverlayStyle.ACCENT_BORDER_COLOR)
        }
        saveButton.background = GradientDrawable().apply {
            cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
            setColor(if (triggered) OverlayStyle.SUCCESS_COLOR else OverlayStyle.ACCENT_PRIMARY_COLOR)
        }
    }

    private fun ghostChip(label: CharSequence, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 11.5f
        setTextColor(OverlayStyle.TEXT_SECONDARY_COLOR)
        isFocusable = false
        isClickable = true
        setPadding(dp(10f), dp(5.5f), dp(10f), dp(5.5f))
        background = GradientDrawable().apply {
            cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
            setColor(OverlayStyle.SUBCARD_BG_COLOR)
            setStroke(dp(1f).coerceAtLeast(1), OverlayStyle.SUBCARD_BORDER_COLOR)
        }
        setOnClickListener {
            if (this@OverlayBackTestBannerView.isEnabled) onClick()
        }
    }

    private fun spacedParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        marginStart = dp(8f)
    }

    private fun dp(value: Float) = OverlayStyle.dp(context, value).roundToInt()
}
