/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt
import org.anmican.overlay.R
import org.anmican.overlay.input.KeyNameResolver
import org.anmican.overlay.input.OverlayInputKey
import org.anmican.overlay.input.OverlayInputSink
import org.anmican.overlay.math.HotbarGeometry
import org.anmican.overlay.math.JoystickDirection
import org.anmican.overlay.math.LayoutPlacementMath
import org.anmican.overlay.math.ReferenceRectF
import org.anmican.overlay.model.AclAction
import org.anmican.overlay.model.AclControlLayout
import org.anmican.overlay.model.AclCoordinateSpace
import org.anmican.overlay.model.AclSize
import org.anmican.overlay.model.HotbarConfig
import org.anmican.overlay.model.HotbarSizeRule
import org.anmican.overlay.model.OverlayControlLayoutOption
import org.anmican.overlay.model.OverlayControlSettings
import org.anmican.overlay.model.OverlayDisplayConstraints
import org.anmican.overlay.model.OverlayDisplaySettings
import org.anmican.overlay.model.OverlayTouchSettings
import org.anmican.overlay.model.OverlayUiState
import org.anmican.overlay.model.ResolvedAclWidget
import org.anmican.overlay.model.ResolvedContent

/**
 * Native View + Canvas game HUD overlay container driven by ACL 1.0 [AclControlLayout]
 * alongside launcher-managed built-in complex widgets (hotbar, virtual joystick, floating mouse,
 * soft-keyboard toggle, settings trigger, and non-modal quick settings sidebar).
 */
@SuppressLint("ViewConstructor")
class GameOverlayLayout(
    context: Context,
    layout: AclControlLayout,
    private val hotbarConfig: HotbarConfig = HotbarConfig(),
    private val inputSink: OverlayInputSink,
    private val buttonIconProvider: OverlayIconProvider,
    private val systemIconProvider: OverlayIconProvider = BuiltInIconProvider,
    private val initialTouchSettings: OverlayTouchSettings = OverlayTouchSettings(),
    private val initialControlSettings: OverlayControlSettings = OverlayControlSettings(),
    private val availableControlLayouts: List<OverlayControlLayoutOption> = emptyList(),
    private val initialControlLayoutId: String? = null,
    private val initialDisplaySettings: OverlayDisplaySettings = OverlayDisplaySettings(),
    private val initialDisplayConstraints: OverlayDisplayConstraints = OverlayDisplayConstraints(),
    private val initialSettingsTriggerX: Float? = null,
    private val initialSettingsTriggerY: Float? = null,
    private val supportsTouchPassthrough: Boolean = true,
    initialTouchPassthrough: Boolean = false,
    private val onTouchPassthroughChanged: (Boolean) -> Unit = {},
) : FrameLayout(context) {

    private data class MountedAclWidget(
        val resolved: ResolvedAclWidget,
        val view: View,
    )

    private var resolvedWidgets: List<ResolvedAclWidget> = layout.resolveWidgets()
    private val mountedWidgets = mutableListOf<MountedAclWidget>()
    private var activeJoystickKeys: Set<String> = emptySet()
    private var touchPassthrough = initialTouchPassthrough
    private var currentControlOpacity: Float = initialControlSettings.clamped().opacity
    private val baseOpacityByView = mutableMapOf<View, Float>()

    private var currentState = OverlayUiState()
    private var safeLeftPx = 0
    private var safeTopPx = 0
    private var safeRightPx = 0
    private var safeBottomPx = 0

    private var gameContentView: View? = null
    private var hotbarView: HotbarOverlayView? = null
    private var joystickView: VirtualJoystickView? = null
    private var floatingMouseView: FloatingMouseView? = null
    private var floatingCursorView: FloatingCursorView? = null
    private var keyboardButtonView: OverlayButtonView? = null
    private var settingsTriggerView: OverlaySettingsTriggerView? = null
    private var settingsPanelView: OverlaySettingsPanelView? = null
    private var onboardingView: OverlayOnboardingView? = null
    private var backTestBanner: OverlayBackTestBannerView? = null
    private var inventoryExitHintView: TextView? = null
    private val targetVisibility = mutableMapOf<View, Boolean>()
    private var lastCursorVisible = false

    private var currentDisplayConstraints = initialDisplayConstraints
    private var previewSidePaddingPx: Int? = null
    private val guideShadePaint = Paint().apply {
        style = Paint.Style.FILL
        color = 0x3D000000
    }
    private val guideLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.dp(context, 1.8f)
        color = OverlayStyle.ACCENT_BORDER_COLOR
        pathEffect = DashPathEffect(
            floatArrayOf(OverlayStyle.dp(context, 6f), OverlayStyle.dp(context, 4f)),
            0f,
        )
    }

    private val autoDismissInventoryHint = Runnable { dismissInventoryExitHint() }

    var onCursorVisibilityChanged: ((visible: Boolean) -> Unit)? = null
    var onControlSettingsPreview: ((OverlayControlSettings) -> Unit)? = null
    var onControlSettingsCommit: ((OverlayControlSettings) -> Unit)? = null
    var onControlLayoutSelected: ((layoutId: String) -> Unit)? = null
    var onTouchSettingsPreview: ((OverlayTouchSettings) -> Unit)? = null
    var onTouchSettingsCommit: ((OverlayTouchSettings) -> Unit)? = null
    var onDisplaySettingsCommit: ((OverlayDisplaySettings) -> Unit)? = null
    var onSettingsTriggerPositionCommit: ((normX: Float, normY: Float) -> Unit)? = null
    var onExitGameRequested: (() -> Unit)? = null

    fun updateCursorPosition(surfaceX: Float, surfaceY: Float) {
        if (!lastCursorVisible) return
        floatingCursorView?.setCursorPosition(surfaceX, surfaceY)
        floatingMouseView?.syncExternalCursor(surfaceX, surfaceY)
    }

    fun releaseAllActiveControls() {
        mountedWidgets.forEach { mounted ->
            (mounted.view as? OverlayButtonView)?.reset()
        }
        joystickView?.reset()
        hotbarView?.reset()
        floatingMouseView?.reset()
        settingsTriggerView?.reset()
        keyboardButtonView?.reset()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(autoDismissInventoryHint)
        releaseAllActiveControls()
        super.onDetachedFromWindow()
    }

    init {
        isMotionEventSplittingEnabled = true
        clipChildren = false
        clipToPadding = false
        isFocusable = false
        isFocusableInTouchMode = false

        addGameplayControls(layout)
        addLauncherControls()
        syncAllVisibility(immediate = true)
    }

    /**
     * Attaches the game viewport at child index 0 so it shares the same split-motion parent
     * as individual overlay controls and receives secondary pointers when a control is held.
     */
    fun attachGameContent(content: View) {
        gameContentView?.let { removeView(it) }
        gameContentView = content
        addView(content, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun addGameplayControls(initialLayout: AclControlLayout) {
        // 1. Built-in hotbar
        if (hotbarConfig.enabled) {
            val hotbar = HotbarOverlayView(
                context = context,
                config = hotbarConfig,
                iconProvider = systemIconProvider,
                onSlotSelected = { slot -> inputSink.onHotbarSlotSelected(slot) },
                onOffhandRequested = { inputSink.onHotbarOffhandRequested() },
                onDropRequested = { inputSink.onHotbarDropRequested() },
                onInventoryClicked = { inputSink.onInventoryRequested() },
            )
            hotbarView = hotbar
            baseOpacityByView[hotbar] = 1f
            addView(hotbar, LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        }

        // 2. Built-in virtual joystick
        val initialDiameter = (resources.displayMetrics.heightPixels * JOYSTICK_HEIGHT_RATIO).roundToInt()
        val joystick = VirtualJoystickView(
            context = context,
            diameterPx = initialDiameter,
            deadZoneRatio = 0.22f,
            lockThreshold = 0.28f,
            canLock = true,
            iconProvider = systemIconProvider,
            onStateChanged = { direction, locked, ax, ay ->
                handleJoystickState(direction, locked, ax, ay)
            },
        )
        joystickView = joystick
        baseOpacityByView[joystick] = 1f
        addView(joystick, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))

        // 3. ACL 1.0 widgets in exact pre-order draw sequence
        mountAclWidgets(initialLayout, buttonIconProvider, insertBeforeView = null)

        // 4. Built-in floating mouse & cursor
        val floatingMouse = FloatingMouseView(
            context = context,
            collapsedSizeDp = FLOATING_MOUSE_SIZE_DP,
            snapToEdge = true,
            onMoveCursor = { x, y -> inputSink.onMouseCursorMoved(x, y) },
            onButtonChanged = { button, pressed ->
                inputSink.onMouseButtonChanged(button, pressed, sourceId = "builtin:floating-mouse")
            },
            onLayoutSizeChanged = { targetW, targetH ->
                floatingMouseView?.let { view ->
                    applyFrameBounds(view, 0, 0, targetW, targetH, Gravity.TOP or Gravity.LEFT)
                }
            },
            onExpandedChanged = { syncFloatingCursorVisibility() },
        )
        floatingMouseView = floatingMouse
        baseOpacityByView[floatingMouse] = 1f
        addView(
            floatingMouse,
            LayoutParams(floatingMouse.collapsedSizePx, floatingMouse.collapsedSizePx, Gravity.TOP or Gravity.LEFT),
        )

        val cursorOverlay = FloatingCursorView(context)
        floatingCursorView = cursorOverlay
        addView(cursorOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

    }

    private fun addLauncherControls() {
        // 5. Built-in keyboard toggle button
        val keyboardBtn = OverlayButtonView.createKeyboardToggle(
            context = context,
            iconDrawable = systemIconProvider.resolve(context, "keyboard"),
        ).apply {
            onButtonClick = { inputSink.onKeyboardToggleRequested(currentState.imeVisible) }
        }
        keyboardButtonView = keyboardBtn
        baseOpacityByView[keyboardBtn] = 1f
        val kbSizePx = dpInt(KEYBOARD_BUTTON_SIZE_DP)
        addView(keyboardBtn, LayoutParams(kbSizePx, kbSizePx, Gravity.TOP or Gravity.LEFT))

        // 6. Built-in settings trigger + non-modal edge-docked sidebar
        val settingsPanel = OverlaySettingsPanelView(
            context = context,
            initialControlSettings = initialControlSettings,
            availableControlLayouts = availableControlLayouts,
            initialControlLayoutId = initialControlLayoutId,
            initialTouchSettings = initialTouchSettings,
            initialDisplaySettings = initialDisplaySettings,
            initialDisplayConstraints = initialDisplayConstraints,
            supportsTouchPassthrough = supportsTouchPassthrough,
            initialTouchPassthrough = touchPassthrough,
            onTouchPassthroughChanged = { enabled ->
                touchPassthrough = enabled
                if (enabled && currentState.inGameplay) {
                    releaseAllActiveControls()
                    hideOnboarding()
                    dismissInventoryExitHint()
                }
                syncAllVisibility(immediate = true)
                onTouchPassthroughChanged(enabled)
            },
            onControlPreview = { settings ->
                setControlOpacity(settings.opacity)
                onControlSettingsPreview?.invoke(settings)
            },
            onControlCommit = { settings ->
                setControlOpacity(settings.opacity)
                onControlSettingsCommit?.invoke(settings)
            },
            onControlLayoutSelected = { layoutId ->
                onControlLayoutSelected?.invoke(layoutId)
            },
            onTouchPreview = { onTouchSettingsPreview?.invoke(it) },
            onTouchCommit = { onTouchSettingsCommit?.invoke(it) },
            onSidePaddingPreview = { px ->
                if (previewSidePaddingPx != px) {
                    previewSidePaddingPx = px
                    invalidate()
                }
            },
            onDisplayCommit = { settings ->
                onboardingView?.syncDisplaySettings(settings)
                onDisplaySettingsCommit?.invoke(settings)
            },
            onExitGameRequested = { onExitGameRequested?.invoke() },
        )
        settingsPanelView = settingsPanel

        lateinit var settingsTrigger: OverlaySettingsTriggerView
        settingsTrigger = OverlaySettingsTriggerView(
            context = context,
            sizeDp = SETTINGS_TRIGGER_SIZE_DP,
            initialNormX = initialSettingsTriggerX,
            initialNormY = initialSettingsTriggerY,
            iconProvider = systemIconProvider,
            onPositionCommitted = { nx, ny -> onSettingsTriggerPositionCommit?.invoke(nx, ny) },
            onToggleClicked = {
                val side = if (settingsTrigger.isOnRightHalf) {
                    OverlaySettingsPanelView.DockSide.RIGHT
                } else {
                    OverlaySettingsPanelView.DockSide.LEFT
                }
                settingsPanel.toggle(side)
            },
        )
        settingsPanel.onVisibilityChanged = { open ->
            settingsTrigger.isPanelOpen = open
        }
        settingsTriggerView = settingsTrigger
        addView(
            settingsTrigger,
            LayoutParams(settingsTrigger.triggerSizePx, settingsTrigger.triggerSizePx, Gravity.TOP or Gravity.LEFT),
        )
        val initialDrawerW = settingsPanel.computeDrawerWidth(resources.displayMetrics.widthPixels)
        addView(settingsPanel, LayoutParams(initialDrawerW, LayoutParams.MATCH_PARENT, Gravity.START or Gravity.TOP))

        // 7. First-launch onboarding overlay
        val onboarding = OverlayOnboardingView(context, initialDisplaySettings, initialDisplayConstraints).apply {
            onQuickDisplaySettingsChanged = { settings ->
                settingsPanel.setDisplayState(settings, currentDisplayConstraints)
                onDisplaySettingsCommit?.invoke(settings)
            }
        }
        onboardingView = onboarding
        addView(onboarding, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun mountAclWidgets(
        layout: AclControlLayout,
        iconProvider: OverlayIconProvider,
        insertBeforeView: View?,
    ) {
        mountedWidgets.forEach { mounted ->
            (mounted.view as? OverlayButtonView)?.reset()
            targetVisibility.remove(mounted.view)
            baseOpacityByView.remove(mounted.view)
            removeView(mounted.view)
        }
        mountedWidgets.clear()

        resolvedWidgets = layout.resolveWidgets()
        val locale = context.resources.configuration.locales[0]
        var insertIndex = insertBeforeView?.let { indexOfChild(it) }?.takeIf { it >= 0 } ?: childCount

        resolvedWidgets.forEach { widget ->
            val view: View = when (widget) {
                is ResolvedAclWidget.Button -> {
                    val normalText = (widget.normal.content as? ResolvedContent.Text)?.text?.resolve(locale).orEmpty()
                    val pressedText = (widget.pressed.content as? ResolvedContent.Text)?.text?.resolve(locale).orEmpty()
                    val normalIconPath = (widget.normal.content as? ResolvedContent.Icon)?.assetPath
                    val pressedIconPath = (widget.pressed.content as? ResolvedContent.Icon)?.assetPath
                    val normalIcon = normalIconPath?.let { iconProvider.resolve(context, it) }
                    val pressedIcon = pressedIconPath?.let { iconProvider.resolve(context, it) }
                    OverlayButtonView.fromAclButton(
                        context = context,
                        widget = widget,
                        normalText = normalText,
                        pressedText = pressedText,
                        normalIcon = normalIcon,
                        pressedIcon = pressedIcon,
                    ).apply {
                        val action = widget.action
                        if (action is AclAction.Input) {
                            onPressChanged = { pressed ->
                                dispatchAclInput(action.key, pressed, widget.sourceId)
                            }
                        }
                    }
                }

                is ResolvedAclWidget.Text -> {
                    val label = (widget.appearance.content as? ResolvedContent.Text)?.text?.resolve(locale).orEmpty()
                    OverlayTextView(
                        context = context,
                        appearance = widget.appearance,
                        labelText = label,
                    )
                }
            }
            mountedWidgets += MountedAclWidget(widget, view)
            baseOpacityByView[view] = 1f
            addView(
                view,
                insertIndex++,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT),
            )
        }
    }

    fun setControlOpacity(opacity: Float) {
        currentControlOpacity = OverlayControlSettings.clampOpacity(opacity)
        baseOpacityByView.keys.forEach { view ->
            if (targetVisibility[view] == true) {
                setControlVisible(view, visible = true, immediate = true)
            }
        }
    }

    fun setControlLayout(
        layout: AclControlLayout,
        iconProvider: OverlayIconProvider,
        layoutId: String,
        availableLayouts: List<OverlayControlLayoutOption>? = null,
    ) {
        mountAclWidgets(layout, iconProvider, insertBeforeView = floatingMouseView)
        if (availableLayouts != null) {
            settingsPanelView?.setControlLayouts(availableLayouts, layoutId)
        }
        relayoutAllControls()
        syncAllVisibility(immediate = true)
    }

    private fun effectiveVisibleAlpha(view: View): Float {
        val widgetBase = baseOpacityByView[view] ?: return 1f
        return OverlayControlSettings.combineOpacity(currentControlOpacity, widgetBase)
    }

    private fun handleJoystickState(
        direction: JoystickDirection,
        locked: Boolean,
        ax: Float,
        ay: Float,
    ) {
        val next = buildSet {
            when (direction) {
                JoystickDirection.NORTH -> add("W")
                JoystickDirection.NORTH_EAST -> {
                    add("W")
                    add("D")
                }
                JoystickDirection.NORTH_WEST -> {
                    add("W")
                    add("A")
                }
                JoystickDirection.SOUTH -> add("S")
                JoystickDirection.SOUTH_EAST -> {
                    add("S")
                    add("D")
                }
                JoystickDirection.SOUTH_WEST -> {
                    add("S")
                    add("A")
                }
                JoystickDirection.EAST -> add("D")
                JoystickDirection.WEST -> add("A")
                JoystickDirection.NONE -> Unit
            }
            if (locked) add("LCTRL")
        }
        val released = activeJoystickKeys - next
        val pressed = next - activeJoystickKeys
        val sourceId = "builtin:joystick"
        released.forEach { key -> inputSink.onKeyChanged(key, pressed = false, sourceId = sourceId) }
        pressed.forEach { key -> inputSink.onKeyChanged(key, pressed = true, sourceId = sourceId) }
        activeJoystickKeys = next
        inputSink.onJoystickAnalog(ax, ay, locked)
    }

    private fun dispatchAclInput(key: String, pressed: Boolean, sourceId: String) {
        when (val resolved = KeyNameResolver.resolve(key)) {
            is OverlayInputKey.Scancode -> inputSink.onKeyChanged(resolved.name, pressed, sourceId)
            is OverlayInputKey.Mouse -> inputSink.onMouseButtonChanged(resolved.button, pressed, sourceId)
            null -> Unit
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val previewPx = previewSidePaddingPx ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val clampedPx = previewPx.toFloat().coerceIn(0f, w / 2f)
        if (clampedPx > 0f) {
            canvas.drawRect(0f, 0f, clampedPx, h, guideShadePaint)
            canvas.drawRect(w - clampedPx, 0f, w, h, guideShadePaint)
        }
        canvas.drawLine(clampedPx, 0f, clampedPx, h, guideLinePaint)
        canvas.drawLine(w - clampedPx, 0f, w - clampedPx, h, guideLinePaint)
    }

    fun updateDisplayState(
        settings: OverlayDisplaySettings,
        constraints: OverlayDisplayConstraints,
    ) {
        currentDisplayConstraints = constraints
        settingsPanelView?.setDisplayState(settings, constraints)
        onboardingView?.syncDisplaySettings(settings, constraints)
    }

    fun showOnboarding(stage: OnboardingStage, onDismiss: (OnboardingStage) -> Unit) {
        val view = onboardingView ?: return
        view.onDismissRequested = { dismissedStage ->
            view.dismiss()
            onDismiss(dismissedStage)
        }
        view.show(stage)
    }

    fun hideOnboarding() {
        onboardingView?.dismiss()
    }

    fun showInventoryExitHint() {
        removeCallbacks(autoDismissInventoryHint)
        val existing = inventoryExitHintView
        if (existing != null) {
            existing.animate().cancel()
            existing.alpha = 1f
            postDelayed(autoDismissInventoryHint, 5200L)
            return
        }
        val hint = TextView(context).apply {
            text = context.getString(R.string.overlay_inventory_exit_hint)
            textSize = 12f
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpInt(14f), dpInt(7f), dpInt(14f), dpInt(7f))
            isFocusable = false
            isClickable = true
            background = GradientDrawable().apply {
                cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
                setColor(OverlayStyle.PANEL_BG_COLOR)
                setStroke(dpInt(1f).coerceAtLeast(1), OverlayStyle.ACCENT_BORDER_COLOR)
            }
            setOnClickListener { dismissInventoryExitHint() }
            alpha = 0f
        }
        inventoryExitHintView = hint
        val topMargin = safeTopPx + dpInt(12f)
        val insertIndex = (settingsPanelView?.let { indexOfChild(it) } ?: childCount).coerceAtLeast(0)
        addView(
            hint,
            insertIndex,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                this.topMargin = topMargin
            },
        )
        hint.animate().alpha(1f).setDuration(180L).start()
        postDelayed(autoDismissInventoryHint, 5200L)
    }

    private fun dismissInventoryExitHint() {
        removeCallbacks(autoDismissInventoryHint)
        val hint = inventoryExitHintView ?: return
        inventoryExitHintView = null
        hint.animate().cancel()
        hint.animate().alpha(0f).setDuration(160L).withEndAction {
            removeView(hint)
        }.start()
    }

    fun applyWindowInsets(insets: WindowInsets?) {
        if (insets == null) return
        backTestBanner?.applyInsets(insets)
        val cutout = insets.displayCutout
        var left = cutout?.safeInsetLeft ?: 0
        val top = cutout?.safeInsetTop ?: 0
        var right = cutout?.safeInsetRight ?: 0
        val bottom = cutout?.safeInsetBottom ?: 0
        if (Build.VERSION.SDK_INT >= 31) {
            left = maxOf(
                left,
                insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0,
                insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0,
            )
            right = maxOf(
                right,
                insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0,
                insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0,
            )
        }
        if (left != safeLeftPx || top != safeTopPx || right != safeRightPx || bottom != safeBottomPx) {
            safeLeftPx = left
            safeTopPx = top
            safeRightPx = right
            safeBottomPx = bottom
            relayoutAllControls()
        }
    }

    private data class DisplayBounds(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val renderWidth: Int,
        val renderHeight: Int,
        val displayScale: Float,
    )

    fun updateState(newState: OverlayUiState) {
        val previous = currentState
        currentState = newState

        if (newState.inGameplay && !previous.inGameplay) {
            dismissInventoryExitHint()
        }
        if (previous.sidePaddingPx != newState.sidePaddingPx || !previous.viewport.hasSameDisplayRect(newState.viewport)) {
            relayoutAllControls()
        }
        if (previous.inGameplay != newState.inGameplay ||
            previous.textInputActive != newState.textInputActive ||
            previous.keyboardConnected != newState.keyboardConnected ||
            previous.mouseConnected != newState.mouseConnected ||
            previous.gamepadConnected != newState.gamepadConnected
        ) {
            syncAllVisibility(immediate = touchPassthrough && previous.inGameplay != newState.inGameplay)
        }
        keyboardButtonView?.isAccentHighlighted = newState.textInputActive && newState.imeVisible
        updateHotbarGeometry()
    }

    private fun resolvedDisplayBounds(): DisplayBounds? {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return null
        val vp = currentState.viewport
        if (vp.isValid) {
            return DisplayBounds(
                left = vp.displayLeft,
                top = vp.displayTop,
                width = vp.displayWidth,
                height = vp.displayHeight,
                renderWidth = vp.renderWidth,
                renderHeight = vp.renderHeight,
                displayScale = vp.displayScale,
            )
        }
        val fallbackLeft = currentState.sidePaddingPx.toFloat().coerceIn(0f, w.toFloat())
        val fallbackW = (w - fallbackLeft * 2f).coerceAtLeast(1f)
        val fallbackH = h.toFloat().coerceAtLeast(1f)
        return DisplayBounds(
            left = fallbackLeft,
            top = 0f,
            width = fallbackW,
            height = fallbackH,
            renderWidth = fallbackW.roundToInt().coerceAtLeast(1),
            renderHeight = h,
            displayScale = 1f,
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        relayoutAllControls()
        updateHotbarGeometry()
    }

    private fun relayoutAllControls() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val density = resources.displayMetrics.density
        val screenRect = ReferenceRectF(0f, 0f, w.toFloat(), h.toFloat())
        val gameBounds = resolvedDisplayBounds()
        val gameRect = if (gameBounds != null) {
            ReferenceRectF(gameBounds.left, gameBounds.top, gameBounds.width, gameBounds.height)
        } else {
            screenRect
        }

        // ACL 1.0 widgets anchored to SCREEN or GAME coordinate spaces
        mountedWidgets.forEach { (resolved, view) ->
            val ref = if (resolved.layout.space == AclCoordinateSpace.GAME) gameRect else screenRect
            val needsWrap = resolved.layout.width == AclSize.Wrap || resolved.layout.height == AclSize.Wrap
            val (wrapW, wrapH) = if (needsWrap) {
                when (view) {
                    is OverlayButtonView -> view.measureWrapContent()
                    is OverlayTextView -> view.measureWrapContent()
                    else -> 0 to 0
                }
            } else {
                0 to 0
            }
            val bounds = LayoutPlacementMath.resolveBounds(resolved.layout, ref, density, wrapW, wrapH)
            applyFrameBounds(view, bounds.left, bounds.top, bounds.width, bounds.height, Gravity.TOP or Gravity.LEFT)
        }

        // Built-in joystick positioned in screenRect
        joystickView?.let { joy ->
            val diameter = (screenRect.height * JOYSTICK_HEIGHT_RATIO).roundToInt().coerceAtLeast(dpInt(48f))
            joy.setDiameterPx(diameter)
            val [joyW, joyH] = joy.measureTotalSizePx()
            val maxX = (screenRect.width - joyW).coerceAtLeast(0f)
            val maxY = (screenRect.height - joyH).coerceAtLeast(0f)
            val left = (screenRect.left + maxX * JOYSTICK_X_RATIO).roundToInt()
            val top = (screenRect.top + maxY * JOYSTICK_Y_RATIO).roundToInt()
            applyFrameBounds(joy, left, top, joyW, joyH, Gravity.TOP or Gravity.LEFT)
        }

        // Built-in keyboard toggle positioned in top-right of gameRect
        keyboardButtonView?.let { btn ->
            val kbSizePx = dpInt(KEYBOARD_BUTTON_SIZE_DP)
            val margin = dpInt(10f)
            val usableW = (gameRect.width - margin * 2).coerceAtLeast(kbSizePx.toFloat())
            val usableH = (gameRect.height - margin * 2).coerceAtLeast(kbSizePx.toFloat())
            val left = (gameRect.left + margin + (usableW - kbSizePx) * 1f).roundToInt()
            val top = (gameRect.top + margin + (usableH - kbSizePx) * KEYBOARD_Y_RATIO).roundToInt()
            applyFrameBounds(btn, left, top, kbSizePx, kbSizePx, Gravity.TOP or Gravity.LEFT)
        }

        settingsPanelView?.updateContainerMetrics(w, safeLeftPx, safeTopPx, safeRightPx, safeBottomPx)
        syncBuiltInBounds()
    }

    private fun syncBuiltInBounds() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val bounds = resolvedDisplayBounds() ?: return
        val safeLeft = maxOf(currentState.sidePaddingPx, safeLeftPx)
        val safeRight = w - maxOf(currentState.sidePaddingPx, safeRightPx)
        val safeBottom = h - safeBottomPx
        val margin = dpInt(12f).toFloat()
        val safeLeftEdge = safeLeft + margin
        val safeRightEdge = (w - safeRight) + margin

        floatingMouseView?.updateBounds(
            containerWidth = w,
            containerHeight = h,
            viewportOffsetX = bounds.left,
            viewportOffsetY = bounds.top,
            viewportWidth = bounds.width,
            viewportHeight = bounds.height,
            defaultRightMarginPx = safeRightEdge,
            defaultTopFraction = FLOATING_MOUSE_Y_RATIO,
            safeLeftMarginPx = safeLeftEdge,
            safeRightMarginPx = safeRightEdge,
        )
        floatingCursorView?.setSurfaceBounds(
            offsetX = bounds.left,
            offsetY = bounds.top,
            width = bounds.width,
            height = bounds.height,
        )
        settingsTriggerView?.updateBounds(
            containerWidth = w,
            containerHeight = h,
            safeLeft = safeLeft,
            safeTop = safeTopPx,
            safeRight = safeRight,
            safeBottom = safeBottom,
        )
    }

    private fun updateHotbarGeometry() {
        val hotbar = hotbarView ?: return
        val display = resolvedDisplayBounds()
        if (display == null) {
            hotbar.applyLayout(null, 0f, 0f)
            applyFrameBounds(hotbar, 0, 0, 0, 0, Gravity.TOP or Gravity.LEFT)
            return
        }
        val nextLayout = when (hotbarConfig.sizeRule) {
            HotbarSizeRule.AUTO -> HotbarGeometry.compute(
                viewportWidth = display.width,
                viewportHeight = display.height,
                viewportOffsetX = display.left,
                viewportOffsetY = display.top,
                guiScaleOption = currentState.guiScale,
                forceUnicodeFont = currentState.forceUnicodeFont,
                slotCount = hotbarConfig.slotCount,
                inventoryGapPx = OverlayStyle.dp(context, hotbarConfig.inventoryGapDp),
                minInventoryButtonPx = OverlayStyle.dp(context, 32f),
                renderWidth = display.renderWidth,
                renderHeight = display.renderHeight,
                displayScale = display.displayScale,
            )
            HotbarSizeRule.CUSTOM -> HotbarGeometry.computeCustom(
                viewportWidth = display.width,
                viewportHeight = display.height,
                viewportOffsetX = display.left,
                viewportOffsetY = display.top,
                widthPermille = hotbarConfig.customWidthPermille,
                heightPermille = hotbarConfig.customHeightPermille,
                slotCount = hotbarConfig.slotCount,
                inventoryGapPx = OverlayStyle.dp(context, hotbarConfig.inventoryGapDp),
                minInventoryButtonPx = OverlayStyle.dp(context, 32f),
            )
        }
        if (nextLayout == null) {
            hotbar.applyLayout(null, 0f, 0f)
            applyFrameBounds(hotbar, 0, 0, 0, 0, Gravity.TOP or Gravity.LEFT)
            return
        }
        val maxW = maxOf(width.toFloat(), display.left + display.width)
        val maxH = maxOf(height.toFloat(), display.top + display.height)
        val bounds = HotbarGeometry.tightBounds(
            layout = nextLayout,
            includeInventoryButton = hotbarConfig.showInventoryButton,
            slopPx = hotbar.touchSlopPx,
            maxWidth = maxW,
            maxHeight = maxH,
        )
        val targetLeft = bounds.left.roundToInt()
        val targetTop = bounds.top.roundToInt()
        val targetWidth = (bounds.right - bounds.left).roundToInt().coerceAtLeast(1)
        val targetHeight = (bounds.bottom - bounds.top).roundToInt().coerceAtLeast(1)
        hotbar.applyLayout(nextLayout, targetLeft.toFloat(), targetTop.toFloat())
        applyFrameBounds(hotbar, targetLeft, targetTop, targetWidth, targetHeight, Gravity.TOP or Gravity.LEFT)
    }

    private fun applyFrameBounds(
        view: View,
        left: Int,
        top: Int,
        targetWidth: Int,
        targetHeight: Int,
        gravity: Int,
    ) {
        val currentLp = view.layoutParams as? LayoutParams ?: return
        if (currentLp.width == targetWidth &&
            currentLp.height == targetHeight &&
            currentLp.leftMargin == left &&
            currentLp.topMargin == top &&
            currentLp.gravity == gravity
        ) {
            return
        }
        val apply = Runnable {
            val lp = view.layoutParams as? LayoutParams ?: return@Runnable
            if (lp.width == targetWidth &&
                lp.height == targetHeight &&
                lp.leftMargin == left &&
                lp.topMargin == top &&
                lp.gravity == gravity
            ) {
                return@Runnable
            }
            lp.gravity = gravity
            lp.width = targetWidth
            lp.height = targetHeight
            lp.leftMargin = left
            lp.topMargin = top
            view.layoutParams = lp
        }
        if (isInLayout) post(apply) else apply.run()
    }

    private fun syncAllVisibility(immediate: Boolean) {
        val direct = touchPassthrough && currentState.inGameplay
        val touchControlsAllowed = !direct && !currentState.keyboardConnected &&
            !currentState.mouseConnected &&
            !currentState.gamepadConnected

        mountedWidgets.forEach { (resolved, view) ->
            setControlVisible(view, !direct && resolved.visibleWhen.matches(currentState), immediate)
        }
        joystickView?.let {
            setControlVisible(it, currentState.inGameplay && touchControlsAllowed, immediate)
        }
        hotbarView?.let {
            setControlVisible(it, !direct && hotbarConfig.enabled && currentState.inGameplay, immediate)
        }
        floatingMouseView?.let {
            setControlVisible(it, isFloatingMouseAllowed(), immediate)
        }
        syncFloatingCursorVisibility()
        keyboardButtonView?.let {
            setControlVisible(it, currentState.textInputActive, immediate)
        }
        settingsTriggerView?.let {
            setControlVisible(it, true, immediate)
        }
    }

    private fun syncFloatingCursorVisibility() {
        val visible = isFloatingMouseAllowed() && (floatingMouseView?.isExpanded == true)
        floatingCursorView?.setCursorVisible(visible)
        if (visible != lastCursorVisible) {
            lastCursorVisible = visible
            onCursorVisibilityChanged?.invoke(visible)
        }
    }

    private fun isFloatingMouseAllowed(): Boolean =
        !currentState.inGameplay &&
            !currentState.mouseConnected &&
            !currentState.gamepadConnected

    private fun setControlVisible(view: View, visible: Boolean, immediate: Boolean) {
        val prev = targetVisibility[view]
        if (!immediate && prev == visible) return
        targetVisibility[view] = visible

        if (!visible) {
            view.isEnabled = false
            when (view) {
                is VirtualJoystickView -> view.reset()
                is OverlayButtonView -> view.reset()
                is HotbarOverlayView -> view.reset()
                is FloatingMouseView -> view.reset()
                is OverlaySettingsTriggerView -> view.reset()
            }
        } else {
            view.isEnabled = true
        }

        view.animate().cancel()
        val visibleAlpha = effectiveVisibleAlpha(view)
        if (immediate) {
            view.alpha = if (visible) visibleAlpha else 0f
            view.scaleX = if (visible) 1f else OverlayStyle.FADE_HIDDEN_SCALE
            view.scaleY = if (visible) 1f else OverlayStyle.FADE_HIDDEN_SCALE
            view.visibility = if (visible) VISIBLE else GONE
            return
        }

        if (visible) {
            if (view.visibility != VISIBLE) {
                view.alpha = 0f
                view.scaleX = OverlayStyle.FADE_HIDDEN_SCALE
                view.scaleY = OverlayStyle.FADE_HIDDEN_SCALE
                view.visibility = VISIBLE
            }
            view.animate()
                .alpha(visibleAlpha)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(OverlayStyle.FADE_DURATION_MS)
                .withEndAction(null)
                .start()
        } else {
            view.animate()
                .alpha(0f)
                .scaleX(OverlayStyle.FADE_HIDDEN_SCALE)
                .scaleY(OverlayStyle.FADE_HIDDEN_SCALE)
                .setDuration(OverlayStyle.FADE_DURATION_MS)
                .withEndAction {
                    if (targetVisibility[view] == false) {
                        view.visibility = GONE
                    }
                }
                .start()
        }
    }

    fun showBackTestBanner(
        usesCallback: Boolean,
        onModeChanged: (usesCallback: Boolean) -> Unit,
        onSave: (usesCallback: Boolean) -> Unit,
    ) {
        if (backTestBanner != null) return
        val banner = OverlayBackTestBannerView(context, usesCallback, onModeChanged, onSave) {
            dismissBackTestBanner()
        }
        backTestBanner = banner
        addView(
            banner,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL),
        )
        banner.applyInsets(rootWindowInsets)
    }

    fun onEscapeFromBack() {
        backTestBanner?.showTriggered()
    }

    private fun dismissBackTestBanner() {
        val banner = backTestBanner ?: return
        banner.isEnabled = false
        banner.animate().alpha(0f).setDuration(160L).withEndAction {
            removeView(banner)
            backTestBanner = null
        }.start()
    }

    private fun dpInt(value: Float): Int = OverlayStyle.dp(context, value).roundToInt()

    private companion object {
        const val JOYSTICK_HEIGHT_RATIO = 0.32f
        const val JOYSTICK_X_RATIO = 0.055f
        const val JOYSTICK_Y_RATIO = 0.91f
        const val KEYBOARD_BUTTON_SIZE_DP = 40f
        const val KEYBOARD_Y_RATIO = 0.185f
        const val FLOATING_MOUSE_SIZE_DP = 42f
        const val FLOATING_MOUSE_Y_RATIO = 0.42f
        const val SETTINGS_TRIGGER_SIZE_DP = 38f
    }
}
