/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt
import org.anmican.overlay.R
import org.anmican.overlay.model.OverlayControlLayoutOption
import org.anmican.overlay.model.OverlayControlSettings
import org.anmican.overlay.model.OverlayDisplayConstraints
import org.anmican.overlay.model.OverlayDisplaySettings
import org.anmican.overlay.model.OverlayTouchSettings

/**
 * Non-modal, sharp-corner, full-height, edge-docked single-column quick settings sidebar.
 * Does not cover the opposite side of the screen, so outside areas remain fully interactive.
 */
@SuppressLint("ViewConstructor")
internal class OverlaySettingsPanelView(
    context: Context,
    initialControlSettings: OverlayControlSettings = OverlayControlSettings(),
    availableControlLayouts: List<OverlayControlLayoutOption> = emptyList(),
    initialControlLayoutId: String? = null,
    initialTouchSettings: OverlayTouchSettings,
    initialDisplaySettings: OverlayDisplaySettings = OverlayDisplaySettings(),
    initialDisplayConstraints: OverlayDisplayConstraints = OverlayDisplayConstraints(),
    supportsTouchPassthrough: Boolean = true,
    initialTouchPassthrough: Boolean = false,
    private val onTouchPassthroughChanged: (Boolean) -> Unit = {},
    private val onControlPreview: (OverlayControlSettings) -> Unit = {},
    private val onControlCommit: (OverlayControlSettings) -> Unit = {},
    private val onControlLayoutSelected: (String) -> Unit = {},
    private val onTouchPreview: (OverlayTouchSettings) -> Unit,
    private val onTouchCommit: (OverlayTouchSettings) -> Unit,
    private val onSidePaddingPreview: (Int?) -> Unit = {},
    private val onDisplayCommit: (OverlayDisplaySettings) -> Unit = {},
    private val onExitGameRequested: () -> Unit = {},
) : LinearLayout(context) {

    enum class DockSide { LEFT, RIGHT }
    private enum class Tab { CONTROLS, TOUCH, DISPLAY }

    var isPanelOpen: Boolean = false
        private set

    var dockSide: DockSide = DockSide.LEFT
        private set

    var onVisibilityChanged: ((Boolean) -> Unit)? = null

    private var activeTab: Tab = Tab.CONTROLS
    private var currentControl = initialControlSettings.clamped()
    private var controlLayouts: List<OverlayControlLayoutOption> = availableControlLayouts
    private var selectedControlLayoutId: String? = initialControlLayoutId
    private var currentTouch = initialTouchSettings.clamped()
    private var currentDisplay = initialDisplaySettings.clamped(initialDisplayConstraints.maxSidePaddingPx)
    private var constraints = initialDisplayConstraints
    private var syncingUi = false
    private var safeLeftInsetPx = 0
    private var safeTopInsetPx = 0
    private var safeRightInsetPx = 0
    private var safeBottomInsetPx = 0
    private var drawerWidthPx = 0
    private var exitConfirmArmed = false

    private val borderPaint = Paint().apply {
        style = Paint.Style.FILL
        color = OverlayStyle.PANEL_BORDER_COLOR
    }
    private val borderWidthPx = OverlayStyle.dp(context, 1f).coerceAtLeast(1f)
    private val clearExitConfirmRunnable = Runnable { disarmExitConfirm() }

    private val headerSection: LinearLayout
    private val bodyContainer: LinearLayout
    private val bodyScroll: ScrollView
    private val footerSection: LinearLayout
    private val controlsTabChip: TextView
    private val touchTabChip: TextView
    private val displayTabChip: TextView
    private val controlsContent: LinearLayout
    private val touchContent: LinearLayout
    private val displayContent: LinearLayout
    private val exitButton: TextView

    // Controls tab views
    private val opacityValueText: TextView
    private val opacityPresetChips: List<Pair<Float, TextView>>
    private val opacitySlider: OverlaySliderView
    private val layoutListContainer: LinearLayout

    // Touch tab views
    private val lookValueText: TextView
    private val holdValueText: TextView
    private val scrollValueText: TextView
    private val lookSlider: OverlaySliderView
    private val holdSlider: OverlaySliderView
    private val scrollSlider: OverlaySliderView
    private val gestureSection: LinearLayout

    // Display tab views
    private val paddingValueText: TextView
    private val paddingAutoChip: TextView
    private val paddingFullChip: TextView
    private val paddingSlider: OverlaySliderView
    private val paddingHintText: TextView
    private val scaleValueText: TextView
    private val scalePresetChips: RenderScaleChips
    private val scaleSlider: OverlaySliderView

    init {
        orientation = VERTICAL
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = true
        visibility = GONE
        setWillNotDraw(false)
        setBackgroundColor(OverlayStyle.PANEL_BG_COLOR)

        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        drawerWidthPx = computeDrawerWidth(context.resources.displayMetrics.widthPixels)

        fun makeActionChip(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
            text = label
            textSize = 11.5f
            gravity = Gravity.CENTER
            minHeight = dp(36f)
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
                setColor(OverlayStyle.SUBCARD_BG_COLOR)
                setStroke(dp(1f).coerceAtLeast(1), OverlayStyle.SUBCARD_BORDER_COLOR)
            }
            setOnClickListener { onClick() }
        }

        val titleView = TextView(context).apply {
            text = context.getString(R.string.overlay_settings_title)
            textSize = 15f
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = false
        }

        val closeChip = makeActionChip(context.getString(R.string.overlay_close)) { close() }

        val topActionRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(closeChip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }

        controlsTabChip = makeTabChip(context.getString(R.string.overlay_tab_controls), ::dp) {
            selectTab(Tab.CONTROLS)
        }
        touchTabChip = makeTabChip(context.getString(R.string.overlay_tab_touch), ::dp) {
            selectTab(Tab.TOUCH)
        }
        displayTabChip = makeTabChip(context.getString(R.string.overlay_tab_display), ::dp) {
            selectTab(Tab.DISPLAY)
        }
        val tabGroup = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
                setColor(0x16FFFFFF)
            }
            addView(controlsTabChip, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(touchTabChip, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3f)
            })
            addView(displayTabChip, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3f)
            })
        }

        headerSection = LinearLayout(context).apply {
            orientation = VERTICAL
            isFocusable = false
            addView(topActionRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(tabGroup, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
            })
        }

        val headerDivider = View(context).apply { setBackgroundColor(0x18FFFFFF) }

        // --- Controls Tab ---
        opacityPresetChips = listOf(0.25f, 0.50f, 0.75f, 1.0f).map { value ->
            value to makeChoiceChip("${(value * 100).roundToInt()}%", ::dp) {
                currentControl = currentControl.copy(opacity = value)
                syncControlSettingsUi()
                onControlPreview(currentControl)
                onControlCommit(currentControl)
            }
        }

        val opacityHolder = buildSliderRowWithHint(
            title = context.getString(R.string.overlay_control_opacity_title),
            description = context.getString(R.string.overlay_control_opacity_hint),
            maxSteps = OverlayControlSettings.OPACITY_STEPS,
            chips = opacityPresetChips.map { it.second },
            dp = ::dp,
            onStepChanged = { step, fromUser ->
                if (!syncingUi && fromUser) {
                    currentControl = currentControl.copy(
                        opacity = OverlayControlSettings.opacityFromStep(step),
                    )
                    updateControlLabels()
                    syncOpacityPresetStates()
                    onControlPreview(currentControl)
                }
            },
            onReleased = { onControlCommit(currentControl) },
        )
        opacityValueText = opacityHolder.valueView
        opacitySlider = opacityHolder.slider

        val layoutHeader = TextView(context).apply {
            text = context.getString(R.string.overlay_control_layout_title)
            textSize = 12.5f
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = false
        }

        layoutListContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            isFocusable = false
        }

        controlsContent = LinearLayout(context).apply {
            orientation = VERTICAL
            isFocusable = false
            addView(opacityHolder.row)
            addView(layoutHeader, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14f)
            })
            addView(layoutListContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6f)
            })
        }

        // --- Touch Tab ---
        val lookHolder = buildSliderRow(
            title = context.getString(R.string.overlay_look_sensitivity),
            description = context.getString(R.string.overlay_sensitivity_hint),
            maxSteps = OverlayTouchSettings.LOOK_STEPS,
            dp = ::dp,
            onStepChanged = { step, fromUser ->
                if (!syncingUi && fromUser) {
                    currentTouch = currentTouch.copy(
                        lookSensitivity = OverlayTouchSettings.lookSensitivityFromStep(step),
                    )
                    updateTouchLabels()
                    onTouchPreview(currentTouch)
                }
            },
            onReleased = { onTouchCommit(currentTouch) },
        )
        lookValueText = lookHolder.valueView
        lookSlider = lookHolder.slider

        val holdHolder = buildSliderRow(
            title = context.getString(R.string.overlay_long_press_delay),
            description = context.getString(R.string.overlay_long_press_hint),
            maxSteps = OverlayTouchSettings.HOLD_STEPS,
            dp = ::dp,
            onStepChanged = { step, fromUser ->
                if (!syncingUi && fromUser) {
                    currentTouch = currentTouch.copy(
                        holdTimeoutMs = OverlayTouchSettings.holdMsFromStep(step),
                    )
                    updateTouchLabels()
                    onTouchPreview(currentTouch)
                }
            },
            onReleased = { onTouchCommit(currentTouch) },
        )
        holdValueText = holdHolder.valueView
        holdSlider = holdHolder.slider

        val scrollHolder = buildSliderRow(
            title = context.getString(R.string.overlay_scroll_speed),
            description = context.getString(R.string.overlay_scroll_speed_hint),
            maxSteps = OverlayTouchSettings.SCROLL_STEPS,
            dp = ::dp,
            onStepChanged = { step, fromUser ->
                if (!syncingUi && fromUser) {
                    currentTouch = currentTouch.copy(
                        menuScrollSpeed = OverlayTouchSettings.menuScrollSpeedFromStep(step),
                    )
                    updateTouchLabels()
                    onTouchPreview(currentTouch)
                }
            },
            onReleased = { onTouchCommit(currentTouch) },
        )
        scrollValueText = scrollHolder.valueView
        scrollSlider = scrollHolder.slider

        val gestureGuideBody = TextView(context).apply {
            text = buildString {
                appendLine(context.getString(R.string.overlay_back_gestures))
                appendLine(context.getString(R.string.overlay_world_gestures))
                appendLine(context.getString(R.string.overlay_menu_gestures))
                append(context.getString(R.string.overlay_mining_tip))
            }
            textSize = 11f
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            setLineSpacing(dp(2f).toFloat(), 1f)
            setPadding(dp(11f), dp(8f), dp(11f), dp(8f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_CONTROL_DP)
                setColor(OverlayStyle.SUBCARD_BG_COLOR)
                setStroke(dp(1f).coerceAtLeast(1), OverlayStyle.SUBCARD_BORDER_COLOR)
            }
            visibility = GONE
            isFocusable = false
        }

        val gestureToggle = makeActionChip(context.getString(R.string.overlay_gestures)) { }
        gestureToggle.setOnClickListener {
            val showing = gestureGuideBody.visibility == VISIBLE
            gestureGuideBody.visibility = if (showing) GONE else VISIBLE
            gestureToggle.text = context.getString(
                if (showing) R.string.overlay_gestures else R.string.overlay_collapse_gestures,
            )
            if (!showing) {
                bodyScroll.post { bodyScroll.smoothScrollTo(0, gestureSection.top) }
            }
        }

        gestureSection = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, dp(10f), 0, 0)
            isFocusable = false
            addView(gestureToggle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(gestureGuideBody, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            })
        }

        val mouseControls = LinearLayout(context).apply {
            orientation = VERTICAL
            isFocusable = false
            addView(lookHolder.row)
            addView(holdHolder.row)
            addView(scrollHolder.row)
            addView(gestureSection)
        }

        val passthrough = android.widget.CheckBox(context).apply {
            setText(R.string.overlay_touch_passthrough)
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            textSize = 14f
            isFocusable = false
            isChecked = initialTouchPassthrough
            setOnCheckedChangeListener { _, enabled ->
                mouseControls.visibility = if (enabled) GONE else VISIBLE
                onTouchPassthroughChanged(enabled)
            }
        }
        mouseControls.visibility = if (initialTouchPassthrough) GONE else VISIBLE
        touchContent = LinearLayout(context).apply {
            orientation = VERTICAL
            if (supportsTouchPassthrough) {
                addView(passthrough)
                addView(TextView(context).apply {
                    setText(R.string.overlay_touch_passthrough_hint)
                    setTextColor(OverlayStyle.TEXT_MUTED_COLOR)
                    textSize = 12f
                    setPadding(0, 0, 0, dp(10f))
                })
            }
            addView(mouseControls)
        }

        // --- Display Tab ---
        paddingAutoChip = makeChoiceChip("", ::dp) {
            if (!constraints.multiWindowMode) {
                currentDisplay = currentDisplay.copy(sidePaddingPx = null)
                onSidePaddingPreview(null)
                syncDisplayControls()
                onDisplayCommit(currentDisplay)
            }
        }
        paddingFullChip = makeChoiceChip(context.getString(R.string.overlay_side_padding_fullscreen), ::dp) {
            if (!constraints.multiWindowMode) {
                currentDisplay = currentDisplay.copy(sidePaddingPx = 0)
                onSidePaddingPreview(null)
                syncDisplayControls()
                onDisplayCommit(currentDisplay)
            }
        }

        val padHolder = buildSliderRowWithHint(
            title = context.getString(R.string.overlay_side_padding_title),
            description = context.getString(R.string.overlay_side_padding_hint),
            maxSteps = 80,
            chips = listOf(paddingAutoChip, paddingFullChip),
            dp = ::dp,
            onStepChanged = { step, fromUser ->
                if (!syncingUi && fromUser && !constraints.multiWindowMode) {
                    val px = paddingPxFromStep(step)
                    currentDisplay = currentDisplay.copy(sidePaddingPx = px)
                    syncDisplayControls(fromSliderDrag = true)
                    onSidePaddingPreview(px)
                }
            },
            onReleased = {
                onSidePaddingPreview(null)
                if (!constraints.multiWindowMode) {
                    onDisplayCommit(currentDisplay)
                }
            },
        )
        paddingValueText = padHolder.valueView
        paddingSlider = padHolder.slider
        paddingHintText = padHolder.descView

        scalePresetChips = RenderScaleChips(
            makeChip = { click -> makeChoiceChip("", ::dp, click) },
            style = { chip, selected -> styleChoiceChip(chip, selected) },
        ) { scale ->
            currentDisplay = currentDisplay.copy(renderScale = scale)
            syncDisplayControls()
            onDisplayCommit(currentDisplay)
        }

        val scaleHolder = buildSliderRowWithHint(
            title = context.getString(R.string.overlay_render_scale_title),
            description = context.getString(R.string.overlay_render_scale_hint),
            maxSteps = OverlayDisplaySettings.RENDER_SCALE_STEPS,
            chips = scalePresetChips.views,
            dp = ::dp,
            onStepChanged = { step, fromUser ->
                if (!syncingUi && fromUser) {
                    currentDisplay = currentDisplay.copy(
                        renderScale = OverlayDisplaySettings.renderScaleFromStep(step),
                    )
                    updateDisplayLabels()
                    scalePresetChips.sync(constraints, currentDisplay)
                }
            },
            onReleased = ::commitScaleStep,
        )
        scaleValueText = scaleHolder.valueView
        scaleSlider = scaleHolder.slider

        displayContent = LinearLayout(context).apply {
            orientation = VERTICAL
            isFocusable = false
            visibility = GONE
            addView(padHolder.row)
            addView(scaleHolder.row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4f)
            })
        }

        bodyContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            isFocusable = false
            addView(controlsContent)
            addView(touchContent)
            addView(displayContent)
        }

        bodyScroll = ScrollView(context).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(bodyContainer, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        val footerDivider = View(context).apply { setBackgroundColor(0x18FFFFFF) }

        val resetChip = makeActionChip(context.getString(R.string.overlay_reset)) {
            when (activeTab) {
                Tab.CONTROLS -> {
                    val defaults = OverlayControlSettings()
                    currentControl = defaults
                    syncControlSettingsUi()
                    onControlPreview(defaults)
                    onControlCommit(defaults)
                }
                Tab.TOUCH -> {
                    passthrough.isChecked = false
                    val defaults = OverlayTouchSettings()
                    currentTouch = defaults
                    syncTouchControls()
                    onTouchPreview(defaults)
                    onTouchCommit(defaults)
                }
                Tab.DISPLAY -> {
                    val defaults = OverlayDisplaySettings()
                    currentDisplay = defaults
                    onSidePaddingPreview(null)
                    syncDisplayControls()
                    onDisplayCommit(defaults)
                }
            }
        }

        exitButton = TextView(context).apply {
            textSize = 11.5f
            gravity = Gravity.CENTER
            minHeight = dp(36f)
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            setPadding(dp(12f), dp(5.5f), dp(12f), dp(5.5f))
            setOnClickListener {
                if (!exitConfirmArmed) {
                    armExitConfirm()
                } else {
                    disarmExitConfirm()
                    onExitGameRequested()
                }
            }
        }
        styleExitButton(armed = false)

        footerSection = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            addView(resetChip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(View(context), LayoutParams(0, 1, 1f))
            addView(exitButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }

        addView(headerSection, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(headerDivider, LayoutParams(LayoutParams.MATCH_PARENT, dp(1f).coerceAtLeast(1)))
        addView(bodyScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(footerDivider, LayoutParams(LayoutParams.MATCH_PARENT, dp(1f).coerceAtLeast(1)))
        addView(footerSection, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        applyEdgePadding()
        selectTab(if (initialTouchPassthrough) Tab.TOUCH else Tab.CONTROLS)
        syncControlSettingsUi()
        rebuildControlLayoutList()
        syncTouchControls()
        syncDisplayControls()
    }

    fun computeDrawerWidth(containerWidthPx: Int): Int {
        val density = context.resources.displayMetrics.density
        val maxW = (336f * density).roundToInt()
        val minW = (260f * density).roundToInt()
        val proportional = (containerWidthPx * 0.42f).roundToInt()
        return minOf(maxW, proportional).coerceAtLeast(minW).coerceAtMost(containerWidthPx.coerceAtLeast(1))
    }

    fun updateContainerMetrics(
        containerWidthPx: Int,
        safeLeftPx: Int,
        safeTopPx: Int,
        safeRightPx: Int,
        safeBottomPx: Int,
    ) {
        if (containerWidthPx <= 0) return
        val nextWidth = computeDrawerWidth(containerWidthPx)
        val widthChanged = nextWidth != drawerWidthPx
        drawerWidthPx = nextWidth
        safeLeftInsetPx = safeLeftPx.coerceAtLeast(0)
        safeTopInsetPx = safeTopPx.coerceAtLeast(0)
        safeRightInsetPx = safeRightPx.coerceAtLeast(0)
        safeBottomInsetPx = safeBottomPx.coerceAtLeast(0)
        applyEdgePadding()
        val lp = layoutParams as? FrameLayout.LayoutParams
        if (lp != null && widthChanged) {
            lp.width = nextWidth
            layoutParams = lp
        }
    }

    fun setControlSettings(settings: OverlayControlSettings) {
        currentControl = settings.clamped()
        syncControlSettingsUi()
    }

    fun setControlLayouts(layouts: List<OverlayControlLayoutOption>, selectedId: String?) {
        controlLayouts = layouts
        selectedControlLayoutId = selectedId
        rebuildControlLayoutList()
    }

    fun setTouchSettings(settings: OverlayTouchSettings) {
        currentTouch = settings.clamped()
        syncTouchControls()
    }

    fun setDisplayState(settings: OverlayDisplaySettings, nextConstraints: OverlayDisplayConstraints) {
        constraints = nextConstraints
        currentDisplay = settings.clamped(nextConstraints.maxSidePaddingPx)
        syncDisplayControls()
    }

    fun open(preferredSide: DockSide = dockSide) {
        if (isPanelOpen) return
        isPanelOpen = true
        disarmExitConfirm()
        dockSide = preferredSide
        applyDockGravity()
        applyEdgePadding()
        bodyScroll.scrollTo(0, 0)
        animate().cancel()
        isEnabled = true
        isClickable = true
        visibility = VISIBLE
        val widthPx = (drawerWidthPx.takeIf { it > 0 } ?: computeDrawerWidth(context.resources.displayMetrics.widthPixels)).toFloat()
        translationX = if (dockSide == DockSide.LEFT) -widthPx else widthPx
        animate()
            .translationX(0f)
            .setDuration(SLIDE_IN_MS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction(null)
            .start()
        onVisibilityChanged?.invoke(true)
    }

    fun close() {
        if (!isPanelOpen) return
        isPanelOpen = false
        isClickable = false
        disarmExitConfirm()
        onSidePaddingPreview(null)
        animate().cancel()
        val widthPx = (width.takeIf { it > 0 } ?: drawerWidthPx).toFloat()
        val targetX = if (dockSide == DockSide.LEFT) -widthPx else widthPx
        animate()
            .translationX(targetX)
            .setDuration(SLIDE_OUT_MS)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction {
                if (!isPanelOpen) {
                    visibility = GONE
                    translationX = 0f
                }
            }
            .start()
        onVisibilityChanged?.invoke(false)
    }

    fun toggle(preferredSide: DockSide = dockSide) {
        if (isPanelOpen) close() else open(preferredSide)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // Crisp 1dp divider on the inner game-facing edge only.
        if (dockSide == DockSide.LEFT) {
            canvas.drawRect(w - borderWidthPx, 0f, w, h, borderPaint)
        } else {
            canvas.drawRect(0f, 0f, borderWidthPx, h, borderPaint)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(clearExitConfirmRunnable)
        super.onDetachedFromWindow()
    }

    private fun applyDockGravity() {
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        val targetGravity = (if (dockSide == DockSide.LEFT) Gravity.START else Gravity.END) or Gravity.TOP
        if (lp.gravity != targetGravity || lp.height != LayoutParams.MATCH_PARENT || lp.width != drawerWidthPx) {
            lp.gravity = targetGravity
            lp.width = drawerWidthPx
            lp.height = LayoutParams.MATCH_PARENT
            lp.setMargins(0, 0, 0, 0)
            layoutParams = lp
        }
        invalidate()
    }

    private fun applyEdgePadding() {
        val base = OverlayStyle.dp(context, 14f).roundToInt()
        val vTop = maxOf(OverlayStyle.dp(context, 12f).roundToInt(), safeTopInsetPx)
        val vHeaderBottom = OverlayStyle.dp(context, 10f).roundToInt()
        val vBodyTop = OverlayStyle.dp(context, 6f).roundToInt()
        val vBodyBottom = OverlayStyle.dp(context, 12f).roundToInt()
        val vFooterBottom = maxOf(vHeaderBottom, safeBottomInsetPx)
        val leftPad = if (dockSide == DockSide.LEFT) maxOf(base, safeLeftInsetPx) else base
        val rightPad = if (dockSide == DockSide.RIGHT) maxOf(base, safeRightInsetPx) else base
        headerSection.setPadding(leftPad, vTop, rightPad, vHeaderBottom)
        bodyContainer.setPadding(leftPad, vBodyTop, rightPad, vBodyBottom)
        footerSection.setPadding(leftPad, vHeaderBottom, rightPad, vFooterBottom)
    }

    private fun armExitConfirm() {
        exitConfirmArmed = true
        styleExitButton(armed = true)
        removeCallbacks(clearExitConfirmRunnable)
        postDelayed(clearExitConfirmRunnable, EXIT_CONFIRM_TIMEOUT_MS)
    }

    private fun disarmExitConfirm() {
        removeCallbacks(clearExitConfirmRunnable)
        if (!exitConfirmArmed) return
        exitConfirmArmed = false
        styleExitButton(armed = false)
    }

    private fun styleExitButton(armed: Boolean) {
        val strokePx = OverlayStyle.dp(context, 1f).roundToInt().coerceAtLeast(1)
        exitButton.text = context.getString(
            if (armed) R.string.overlay_exit_game_confirm else R.string.overlay_exit_game,
        )
        exitButton.setTextColor(if (armed) Color.WHITE else EXIT_TEXT_COLOR)
        exitButton.setTypeface(Typeface.DEFAULT, if (armed) Typeface.BOLD else Typeface.NORMAL)
        exitButton.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
            setColor(if (armed) EXIT_ARMED_BG_COLOR else EXIT_SOFT_BG_COLOR)
            setStroke(strokePx, if (armed) EXIT_ARMED_BORDER_COLOR else EXIT_SOFT_BORDER_COLOR)
        }
    }

    private fun selectTab(tab: Tab) {
        activeTab = tab
        onSidePaddingPreview(null)
        controlsContent.visibility = if (tab == Tab.CONTROLS) VISIBLE else GONE
        touchContent.visibility = if (tab == Tab.TOUCH) VISIBLE else GONE
        displayContent.visibility = if (tab == Tab.DISPLAY) VISIBLE else GONE
        styleTabChip(controlsTabChip, tab == Tab.CONTROLS)
        styleTabChip(touchTabChip, tab == Tab.TOUCH)
        styleTabChip(displayTabChip, tab == Tab.DISPLAY)
        bodyScroll.scrollTo(0, 0)
    }

    private fun makeTabChip(label: String, dp: (Float) -> Int, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = 11.5f
            gravity = Gravity.CENTER
            minHeight = dp(36f)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            setPadding(dp(8f), dp(4.5f), dp(8f), dp(4.5f))
            setOnClickListener { onClick() }
        }

    private fun styleTabChip(chip: TextView, selected: Boolean) {
        chip.setTextColor(if (selected) Color.WHITE else OverlayStyle.TEXT_SECONDARY_COLOR)
        chip.setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
        chip.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
            setColor(if (selected) OverlayStyle.ACCENT_PRIMARY_COLOR else Color.TRANSPARENT)
        }
    }

    private fun makeChoiceChip(label: String, dp: (Float) -> Int, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = 11f
            gravity = Gravity.CENTER
            minHeight = dp(34f)
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
            setOnClickListener { onClick() }
        }

    private fun styleChoiceChip(chip: TextView, selected: Boolean, enabled: Boolean = true) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()
        chip.isEnabled = enabled
        chip.alpha = if (enabled) 1f else 0.42f
        chip.setTextColor(if (selected) Color.WHITE else OverlayStyle.TEXT_SECONDARY_COLOR)
        chip.setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
        chip.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
            setColor(if (selected) OverlayStyle.ACCENT_SOFT_FILL_COLOR else OverlayStyle.SUBCARD_BG_COLOR)
            setStroke(
                dp(1f).coerceAtLeast(1),
                if (selected) OverlayStyle.ACCENT_BORDER_COLOR else OverlayStyle.SUBCARD_BORDER_COLOR,
            )
        }
    }

    private fun buildSliderRow(
        title: String,
        description: String,
        maxSteps: Int,
        dp: (Float) -> Int,
        onStepChanged: (step: Int, fromUser: Boolean) -> Unit,
        onReleased: () -> Unit,
    ): SliderRowHolder = buildSliderRowWithHint(
        title = title,
        description = description,
        maxSteps = maxSteps,
        chips = emptyList(),
        dp = dp,
        onStepChanged = onStepChanged,
        onReleased = onReleased,
    )

    private data class SliderRowHolder(
        val row: LinearLayout,
        val valueView: TextView,
        val slider: OverlaySliderView,
        val descView: TextView,
    )

    private fun buildSliderRowWithHint(
        title: String,
        description: String,
        maxSteps: Int,
        chips: List<View>,
        dp: (Float) -> Int,
        onStepChanged: (step: Int, fromUser: Boolean) -> Unit,
        onReleased: () -> Unit,
    ): SliderRowHolder {
        val valueView = TextView(context).apply {
            textSize = 12f
            setTextColor(OverlayStyle.ACCENT_BORDER_COLOR)
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = false
        }
        val labelView = TextView(context).apply {
            text = title
            textSize = 12.5f
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = false
        }
        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(labelView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(valueView)
        }
        val slider = OverlaySliderView(context).apply {
            this.maxSteps = maxSteps
            this.onProgressChanged = onStepChanged
            this.onCommit = { onReleased() }
        }
        val descView = TextView(context).apply {
            text = description
            textSize = 10.5f
            setTextColor(OverlayStyle.TEXT_MUTED_COLOR)
            isFocusable = false
        }
        val row = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, dp(8f), 0, 0)
            addView(topRow)
            if (chips.isNotEmpty()) {
                val chipRow = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = false
                    chips.forEachIndexed { idx, chip ->
                        addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                            if (idx > 0) marginStart = dp(5f)
                        })
                    }
                }
                val chipScroll = HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = OVER_SCROLL_NEVER
                    isFocusable = false
                    isFocusableInTouchMode = false
                    addView(chipRow, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                }
                addView(chipScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(6f)
                })
            }
            addView(slider, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2f)
            })
            addView(descView)
        }
        return SliderRowHolder(row, valueView, slider, descView)
    }

    private fun syncControlSettingsUi() {
        syncingUi = true
        try {
            opacitySlider.progress = currentControl.opacityStepIndex()
            syncOpacityPresetStates()
            updateControlLabels()
        } finally {
            syncingUi = false
        }
    }

    private fun syncOpacityPresetStates() {
        opacityPresetChips.forEach { (value, chip) ->
            styleChoiceChip(chip, abs(currentControl.opacity - value) < 0.01f)
        }
    }

    private fun updateControlLabels() {
        opacityValueText.text = "${(currentControl.opacity * 100).roundToInt()}%"
    }

    private fun rebuildControlLayoutList() {
        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()
        layoutListContainer.removeAllViews()
        controlLayouts.forEachIndexed { index, option ->
            val isSelected = option.id == selectedControlLayoutId
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(38f)
                isFocusable = false
                isFocusableInTouchMode = false
                isClickable = true
                setPadding(dp(11f), dp(6f), dp(11f), dp(6f))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_CONTROL_DP)
                    setColor(if (isSelected) OverlayStyle.ACCENT_SOFT_FILL_COLOR else OverlayStyle.SUBCARD_BG_COLOR)
                    setStroke(
                        dp(1f).coerceAtLeast(1),
                        if (isSelected) OverlayStyle.ACCENT_BORDER_COLOR else OverlayStyle.SUBCARD_BORDER_COLOR,
                    )
                }
                setOnClickListener {
                    if (selectedControlLayoutId != option.id) {
                        selectedControlLayoutId = option.id
                        rebuildControlLayoutList()
                        onControlLayoutSelected(option.id)
                    }
                }
            }
            val nameView = TextView(context).apply {
                text = option.displayName
                textSize = 12f
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (isSelected) Color.WHITE else OverlayStyle.TEXT_PRIMARY_COLOR)
                setTypeface(Typeface.DEFAULT, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                isFocusable = false
            }
            row.addView(nameView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            if (option.builtIn) {
                val badge = TextView(context).apply {
                    text = context.getString(R.string.overlay_control_layout_builtin_badge)
                    textSize = 10f
                    setTextColor(if (isSelected) OverlayStyle.ACCENT_BORDER_COLOR else OverlayStyle.TEXT_MUTED_COLOR)
                    setPadding(dp(6f), dp(1.5f), dp(6f), dp(1.5f))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
                        setColor(if (isSelected) 0x26FFFFFF else 0x14FFFFFF)
                    }
                    isFocusable = false
                }
                row.addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6f)
                })
            }
            if (isSelected) {
                val check = TextView(context).apply {
                    text = "✓"
                    textSize = 12.5f
                    setTextColor(OverlayStyle.ACCENT_BORDER_COLOR)
                    setTypeface(typeface, Typeface.BOLD)
                    isFocusable = false
                }
                row.addView(check, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6f)
                })
            }
            layoutListContainer.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = dp(6f)
            })
        }
    }

    private fun syncTouchControls() {
        syncingUi = true
        try {
            lookSlider.progress = currentTouch.lookStepIndex()
            holdSlider.progress = currentTouch.holdStepIndex()
            scrollSlider.progress = currentTouch.scrollStepIndex()
            updateTouchLabels()
        } finally {
            syncingUi = false
        }
    }

    private fun updateTouchLabels() {
        lookValueText.text = "${(currentTouch.lookSensitivity * 100).roundToInt()}%"
        holdValueText.text = "${currentTouch.holdTimeoutMs} ms"
        scrollValueText.text = "${(currentTouch.menuScrollSpeed * 100).roundToInt()}%"
    }

    private fun syncDisplayControls(fromSliderDrag: Boolean = false) {
        syncingUi = true
        try {
            val maxPad = constraints.maxSidePaddingPx.coerceAtLeast(1)
            val effectivePad = constraints.effectiveSidePaddingPx(currentDisplay.sidePaddingPx)
            paddingAutoChip.text = context.getString(R.string.overlay_side_padding_auto, constraints.autoSidePaddingPx)
            paddingSlider.isEnabled = !constraints.multiWindowMode && constraints.maxSidePaddingPx > 0
            paddingHintText.text = context.getString(
                if (constraints.multiWindowMode) R.string.overlay_side_padding_multiwindow_hint
                else R.string.overlay_side_padding_hint,
            )

            if (!fromSliderDrag) {
                val sliderSteps = minOf(maxPad, 80).coerceAtLeast(1)
                paddingSlider.maxSteps = sliderSteps
                paddingSlider.progress = ((effectivePad.toFloat() / maxPad) * sliderSteps)
                    .roundToInt()
                    .coerceIn(0, sliderSteps)
            }
            val isAuto = !constraints.multiWindowMode && currentDisplay.sidePaddingPx == null
            val isFull = !constraints.multiWindowMode && currentDisplay.sidePaddingPx == 0
            styleChoiceChip(paddingAutoChip, isAuto, enabled = !constraints.multiWindowMode)
            styleChoiceChip(paddingFullChip, isFull, enabled = !constraints.multiWindowMode)

            scaleSlider.progress = currentDisplay.renderScaleStepIndex()
            scalePresetChips.sync(constraints, currentDisplay)
            updateDisplayLabels()
        } finally {
            syncingUi = false
        }
    }

    private fun commitScaleStep() {
        // A fractional preset can share the thumb position of the tapped 5% step.
        val scale = OverlayDisplaySettings.renderScaleFromStep(scaleSlider.progress)
        if (scale != currentDisplay.renderScale) {
            currentDisplay = currentDisplay.copy(renderScale = scale)
            syncDisplayControls()
        }
        onDisplayCommit(currentDisplay)
    }

    private fun updateDisplayLabels() {
        val effectivePad = constraints.effectiveSidePaddingPx(currentDisplay.sidePaddingPx)
        paddingValueText.text = if (constraints.multiWindowMode) {
            "0 px"
        } else if (currentDisplay.sidePaddingPx == null) {
            context.getString(R.string.overlay_side_padding_auto, effectivePad)
        } else {
            "$effectivePad px"
        }

        val pct = OverlayDisplaySettings.formatScale(currentDisplay.renderScale)
        val size = constraints.renderSize(currentDisplay)
        scaleValueText.text = if (size == null) pct else "$pct · ${size.width}×${size.height}"
    }

    private fun paddingPxFromStep(step: Int): Int {
        val maxPad = constraints.maxSidePaddingPx.coerceAtLeast(0)
        if (maxPad == 0) return 0
        val steps = paddingSlider.maxSteps.coerceAtLeast(1)
        return ((step.toFloat() / steps) * maxPad).roundToInt().coerceIn(0, maxPad)
    }

    private companion object {
        const val SLIDE_IN_MS = 200L
        const val SLIDE_OUT_MS = 170L
        const val EXIT_CONFIRM_TIMEOUT_MS = 3500L
        const val EXIT_TEXT_COLOR: Int = 0xFFFF9B9B.toInt()
        const val EXIT_SOFT_BG_COLOR: Int = 0x26E5484D
        const val EXIT_SOFT_BORDER_COLOR: Int = 0x55E5484D
        const val EXIT_ARMED_BG_COLOR: Int = 0xFFE5484D.toInt()
        const val EXIT_ARMED_BORDER_COLOR: Int = 0xFFFF7A7E.toInt()
    }
}
