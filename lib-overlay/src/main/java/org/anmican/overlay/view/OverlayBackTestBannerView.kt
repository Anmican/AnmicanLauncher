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
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt
import org.anmican.overlay.R

@SuppressLint("ViewConstructor")
internal class OverlayBackTestBannerView(
    context: Context,
    private var usesCallback: Boolean,
    onModeChanged: (Boolean) -> Unit,
    onSave: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) : LinearLayout(context) {
    private val titleView = TextView(context).apply {
        textSize = 13f
        setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
    }
    private val messageView = TextView(context).apply {
        textSize = 12f
        setTextColor(0xD9FFFFFF.toInt())
        setPadding(0, dp(4f), 0, dp(8f))
    }
    private val saveDefaultBg = boxBackground()
    private val saveHighlightBg = boxBackground(OverlayStyle.IME_ACCENT_FILL_COLOR, OverlayStyle.IME_ACCENT_BORDER_COLOR)
    private val switchButton = actionChip("") {
        usesCallback = !usesCallback
        onModeChanged(usesCallback)
        render(triggered = false)
    }
    private val saveButton = actionChip(context.getString(R.string.overlay_works_save)) {
        onSave(usesCallback)
        onDismiss()
    }

    init {
        orientation = VERTICAL
        isClickable = true
        isFocusable = false
        setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        background = boxBackground(fillColor = OverlayStyle.HINT_FILL_COLOR)

        val buttonRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(switchButton)
            addView(saveButton, spacedChipLayoutParams())
            addView(actionChip(context.getString(R.string.overlay_close), onDismiss), spacedChipLayoutParams())
        }
        addView(titleView)
        addView(messageView)
        addView(buttonRow)
        render(triggered = false)
    }

    fun applyInsets(insets: WindowInsets?) {
        val safeTop = insets?.getInsetsIgnoringVisibility(
            WindowInsets.Type.displayCutout() or WindowInsets.Type.systemBars(),
        )?.top ?: 0
        val params = layoutParams as FrameLayout.LayoutParams
        val topMargin = dp(12f) + safeTop
        if (params.topMargin != topMargin) {
            params.topMargin = topMargin
            layoutParams = params
        }
    }

    fun showTriggered() {
        if (isEnabled) render(triggered = true)
    }

    private fun render(triggered: Boolean) {
        val modeName = if (usesCallback) context.getString(R.string.overlay_new_callback) else context.getString(R.string.overlay_legacy_back_key)
        val switchLabel = if (usesCallback) context.getString(R.string.overlay_use_legacy_back) else context.getString(R.string.overlay_use_new_callback)
        val title = if (triggered) context.getString(R.string.overlay_back_received, modeName) else context.getString(R.string.overlay_test_back_mapping, modeName)
        val message = if (triggered) {
            context.getString(R.string.overlay_back_test_success)
        } else {
            context.getString(R.string.overlay_back_test_instructions)
        }
        titleView.text = title
        messageView.text = message
        switchButton.text = switchLabel
        saveButton.background = if (triggered) saveHighlightBg else saveDefaultBg
    }

    private fun actionChip(label: CharSequence, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 12f
        setTextColor(Color.WHITE)
        isFocusable = false
        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        background = boxBackground()
        setOnClickListener {
            if (this@OverlayBackTestBannerView.isEnabled) onClick()
        }
    }

    private fun spacedChipLayoutParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        marginStart = dp(8f)
    }

    private fun boxBackground(
        fillColor: Int = OverlayStyle.BASE_FILL_COLOR,
        borderColor: Int = OverlayStyle.OUTER_BORDER_COLOR,
    ) = GradientDrawable().apply {
        cornerRadius = OverlayStyle.dp(context, OverlayStyle.SQUARE_CORNER_DP)
        setColor(fillColor)
        setStroke(dp(OverlayStyle.BORDER_WIDTH_DP).coerceAtLeast(1), borderColor)
    }

    private fun dp(value: Float) = OverlayStyle.dp(context, value).roundToInt()
}
