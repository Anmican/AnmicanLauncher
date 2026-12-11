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
import org.anmican.overlay.model.OverlayTouchSettings
import kotlin.math.roundToInt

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
            text = "触控设置"
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = false
        }

        val resetChip = makeChip("恢复默认") {
            val defaults = OverlayTouchSettings()
            currentSettings = defaults
            syncControls()
            onPreview(defaults)
            onCommit(defaults)
        }
        val closeChip = makeChip("关闭") { close() }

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
            title = "视角灵敏度",
            description = "单指滑动转动视角的速度（默认 100%，随屏幕密度自适应）。",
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
            title = "长按判定时长",
            description = "游戏中长按挖掘、菜单中长按触发右键的时间（默认 300 ms）。",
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
            title = "菜单滚动速度",
            description = "菜单中双指上下滑动列表的滚动速度（默认 100%）。",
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
                appendLine("• 游戏中（视角锁定）：单指轻点＝右键使用/放置；单指滑动＝转视角；单指长按＝左键挖掘；双指左右滑＝切换快捷栏。")
                appendLine("• 菜单与背包：单指轻点＝左键点击；单指滑动＝左键拖拽；单指长按＝右键；双指上下滑＝滚动列表。")
                append("• 边走边挖请配合左侧摇杆或右侧「左键」按钮，避免第二根手指落在空白处打断长按。")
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

        val gestureToggle = makeChip("手势说明 ▾") {
            val showing = gestureGuideBody.visibility == VISIBLE
            gestureGuideBody.visibility = if (showing) GONE else VISIBLE
        }.apply {
            setOnClickListener {
                val showing = gestureGuideBody.visibility == VISIBLE
                gestureGuideBody.visibility = if (showing) GONE else VISIBLE
                text = if (showing) "手势说明 ▾" else "手势说明 ▴"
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
