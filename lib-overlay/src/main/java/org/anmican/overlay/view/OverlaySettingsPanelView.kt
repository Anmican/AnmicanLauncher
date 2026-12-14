/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt
import org.anmican.overlay.R
import org.anmican.overlay.model.OverlayTouchSettings

/**
 * In-game/in-menu modal overlay panel for live touch-tuning without restarting the game.
 */
@SuppressLint("ViewConstructor")
internal class OverlaySettingsPanelView(
    context: Context,
    initialSettings: OverlayTouchSettings,
    private val onPreview: (OverlayTouchSettings) -> Unit,
    private val onCommit: (OverlayTouchSettings) -> Unit,
) : FrameLayout(context) {

    var isPanelOpen: Boolean = false
        private set

    var onVisibilityChanged: ((Boolean) -> Unit)? = null

    private var currentSettings = initialSettings.clamped()
    private var syncingUi = false

    private val lookValueText: TextView
    private val holdValueText: TextView
    private val scrollValueText: TextView
    private val lookSeekBar: SeekBar
    private val holdSeekBar: SeekBar
    private val scrollSeekBar: SeekBar

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = true
        visibility = GONE
        setBackgroundColor(0x66000000)
        setOnClickListener { close() }

        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, 10f)
            setColor(0xEB18181C.toInt())
            setStroke(dp(1.5f).coerceAtLeast(1), OverlayStyle.OUTER_BORDER_COLOR)
        }

        val chipBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, 6f)
            setColor(0x28FFFFFF)
            setStroke(dp(1f).coerceAtLeast(1), OverlayStyle.OUTER_BORDER_COLOR)
        }

        fun makeChip(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
            text = label
            textSize = 12f
            setTextColor(Color.WHITE)
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
            background = chipBg.constantState?.newDrawable()?.mutate() ?: chipBg
            setOnClickListener { onClick() }
        }

        val titleView = TextView(context).apply {
            text = context.getString(R.string.overlay_touch_settings)
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = false
        }

        val resetChip = makeChip(context.getString(R.string.overlay_reset)) {
            val defaults = OverlayTouchSettings()
            currentSettings = defaults
            syncControls()
            onPreview(defaults)
            onCommit(defaults)
        }
        val closeChip = makeChip(context.getString(R.string.overlay_close)) { close() }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(resetChip)
            addView(closeChip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(8f) })
        }

        val tintColor = ColorStateList.valueOf(OverlayStyle.IME_ACCENT_BORDER_COLOR)
        val trackColor = ColorStateList.valueOf(0x4DFFFFFF)

        fun buildSliderRow(
            title: String,
            description: String,
            maxSteps: Int,
            onStepChanged: (step: Int, fromUser: Boolean) -> Unit,
            onReleased: () -> Unit,
        ): Triple<LinearLayout, TextView, SeekBar> {
            val valueView = TextView(context).apply {
                textSize = 13f
                setTextColor(OverlayStyle.IME_ACCENT_BORDER_COLOR)
                setTypeface(typeface, Typeface.BOLD)
                isFocusable = false
            }
            val labelView = TextView(context).apply {
                text = title
                textSize = 13f
                setTextColor(Color.WHITE)
                isFocusable = false
            }
            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(labelView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(valueView)
            }
            val seekBar = SeekBar(context).apply {
                max = maxSteps
                isFocusable = false
                isFocusableInTouchMode = false
                progressTintList = tintColor
                thumbTintList = tintColor
                progressBackgroundTintList = trackColor
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        onStepChanged(progress, fromUser)
                    }

                    override fun onStartTrackingTouch(bar: SeekBar) = Unit

                    override fun onStopTrackingTouch(bar: SeekBar) {
                        onReleased()
                    }
                })
            }
            val descView = TextView(context).apply {
                text = description
                textSize = 11f
                setTextColor(0xB3FFFFFF.toInt())
                isFocusable = false
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(10f), 0, 0)
                addView(topRow)
                addView(seekBar, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(2f) })
                addView(descView)
            }
            return Triple(row, valueView, seekBar)
        }

        val [lookRow, lookVal, lookBar] = buildSliderRow(
            title = context.getString(R.string.overlay_look_sensitivity),
            description = context.getString(R.string.overlay_sensitivity_hint),
            maxSteps = OverlayTouchSettings.LOOK_STEPS,
            onStepChanged = { step, fromUser ->
                if (!syncingUi && fromUser) {
                    currentSettings = currentSettings.copy(
                        lookSensitivity = OverlayTouchSettings.lookSensitivityFromStep(step),
                    )
                    updateLabels()
                    onPreview(currentSettings)
                }
            },
            onReleased = { onCommit(currentSettings) },
        )
        lookValueText = lookVal
        lookSeekBar = lookBar

        val [holdRow, holdVal, holdBar] = buildSliderRow(
            title = context.getString(R.string.overlay_long_press_delay),
            description = context.getString(R.string.overlay_long_press_hint),
            maxSteps = OverlayTouchSettings.HOLD_STEPS,
            onStepChanged = { step, fromUser ->
                if (!syncingUi && fromUser) {
                    currentSettings = currentSettings.copy(
                        holdTimeoutMs = OverlayTouchSettings.holdMsFromStep(step),
                    )
                    updateLabels()
                    onPreview(currentSettings)
                }
            },
            onReleased = { onCommit(currentSettings) },
        )
        holdValueText = holdVal
        holdSeekBar = holdBar

        val [scrollRow, scrollVal, scrollBar] = buildSliderRow(
            title = context.getString(R.string.overlay_scroll_speed),
            description = context.getString(R.string.overlay_scroll_speed_hint),
            maxSteps = OverlayTouchSettings.SCROLL_STEPS,
            onStepChanged = { step, fromUser ->
                if (!syncingUi && fromUser) {
                    currentSettings = currentSettings.copy(
                        menuScrollSpeed = OverlayTouchSettings.menuScrollSpeedFromStep(step),
                    )
                    updateLabels()
                    onPreview(currentSettings)
                }
            },
            onReleased = { onCommit(currentSettings) },
        )
        scrollValueText = scrollVal
        scrollSeekBar = scrollBar

        val gestureGuideBody = TextView(context).apply {
            text = buildString {
                appendLine(context.getString(R.string.overlay_world_gestures))
                appendLine(context.getString(R.string.overlay_menu_gestures))
                append(context.getString(R.string.overlay_mining_tip))
            }
            textSize = 11.5f
            setTextColor(0xD9FFFFFF.toInt())
            setLineSpacing(dp(2f).toFloat(), 1f)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = OverlayStyle.dp(context, 6f)
                setColor(0x1AFFFFFF)
            }
            visibility = GONE
            isFocusable = false
        }

        val gestureToggle = makeChip(context.getString(R.string.overlay_gestures)) {
            val showing = gestureGuideBody.visibility == VISIBLE
            gestureGuideBody.visibility = if (showing) GONE else VISIBLE
        }.apply {
            setOnClickListener {
                val showing = gestureGuideBody.visibility == VISIBLE
                gestureGuideBody.visibility = if (showing) GONE else VISIBLE
                text = if (showing) context.getString(R.string.overlay_gestures) else context.getString(R.string.overlay_collapse_gestures)
            }
        }

        val gestureSection = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12f), 0, 0)
            isFocusable = false
            addView(gestureToggle, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(gestureGuideBody, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8f) })
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
            addView(headerRow)
            addView(lookRow)
            addView(holdRow)
            addView(scrollRow)
            addView(gestureSection)
        }

        val scrollView = ScrollView(context).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            background = cardBg
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            addView(content)
        }

        val maxCardWidth = dp(356f)
        val margin = dp(20f)
        val availWidth = (context.resources.displayMetrics.widthPixels - margin * 2).coerceAtLeast(dp(240f))
        val cardWidth = minOf(maxCardWidth, availWidth)
        addView(
            scrollView,
            LayoutParams(cardWidth, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(margin, margin, margin, margin)
            },
        )

        syncControls()
    }

    fun setSettings(settings: OverlayTouchSettings) {
        currentSettings = settings.clamped()
        syncControls()
    }

    fun open() {
        if (isPanelOpen) return
        isPanelOpen = true
        visibility = VISIBLE
        onVisibilityChanged?.invoke(true)
    }

    fun close() {
        if (!isPanelOpen) return
        isPanelOpen = false
        visibility = GONE
        onVisibilityChanged?.invoke(false)
    }

    fun toggle() {
        if (isPanelOpen) close() else open()
    }

    private fun syncControls() {
        syncingUi = true
        try {
            lookSeekBar.progress = currentSettings.lookStepIndex()
            holdSeekBar.progress = currentSettings.holdStepIndex()
            scrollSeekBar.progress = currentSettings.scrollStepIndex()
            updateLabels()
        } finally {
            syncingUi = false
        }
    }

    private fun updateLabels() {
        lookValueText.text = "${(currentSettings.lookSensitivity * 100).roundToInt()}%"
        holdValueText.text = "${currentSettings.holdTimeoutMs} ms"
        scrollValueText.text = "${(currentSettings.menuScrollSpeed * 100).roundToInt()}%"
    }
}
