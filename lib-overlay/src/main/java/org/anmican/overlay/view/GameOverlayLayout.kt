/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.anmican.overlay.input.KeyNameResolver
import org.anmican.overlay.input.OverlayInputKey
import org.anmican.overlay.input.OverlayInputSink
import org.anmican.overlay.math.HotbarGeometry
import org.anmican.overlay.math.LayoutPlacementMath
import org.anmican.overlay.model.ButtonSize
import org.anmican.overlay.model.ClickEvent
import org.anmican.overlay.model.ControlLayer
import org.anmican.overlay.model.ControlLayout
import org.anmican.overlay.model.DefaultOverlayLayout
import org.anmican.overlay.model.HotbarConfig
import org.anmican.overlay.model.HotbarSizeRule
import org.anmican.overlay.model.JoystickData
import org.anmican.overlay.model.NormalButtonData
import org.anmican.overlay.model.OverlayTouchSettings
import org.anmican.overlay.model.OverlayUiState
import org.anmican.overlay.model.TextBoxData
import org.anmican.overlay.model.VisibilityType
import kotlin.math.roundToInt

/**
 * Native View + Canvas game HUD overlay container driven by v12 [ControlLayout].
 * Multi-touch splits naturally across sibling views while empty areas pass through to child 0
 * (the attached game viewport surface).
 */
@SuppressLint("ViewConstructor")
class GameOverlayLayout(
    context: Context,
    private val layout: ControlLayout = DefaultOverlayLayout.create(),
    private val hotbarConfig: HotbarConfig = HotbarConfig(),
    private val inputSink: OverlayInputSink,
    private val buttonIconProvider: OverlayIconProvider = AssetDirectoryIconProvider(DefaultOverlayLayout.DEFAULT_ASSET_DIR),
    private val systemIconProvider: OverlayIconProvider = BuiltInIconProvider,
    private val initialTouchSettings: OverlayTouchSettings = OverlayTouchSettings(),
) : FrameLayout(context) {

    private data class LayerHolder(
        val layer: ControlLayer,
        val buttons: MutableList<Pair<NormalButtonData, OverlayButtonView>> = mutableListOf(),
        val textBoxes: MutableList<Pair<TextBoxData, OverlayTextBoxView>> = mutableListOf(),
        val joysticks: MutableList<Pair<JoystickData, VirtualJoystickView>> = mutableListOf(),
    )

    private var currentState = OverlayUiState()
    private var safeLeftPx = 0
    private var safeTopPx = 0
    private var safeRightPx = 0
    private var safeBottomPx = 0

    private val buttonStylesById = layout.styles.associateBy { it.uuid }
    private val joystickStylesById = layout.joystickStyles.associateBy { it.uuid }
    private val layerHiddenOverrides = mutableMapOf<String, Boolean>()
    private val layerHolders = mutableListOf<LayerHolder>()
    private val activeJoystickEvents = mutableMapOf<VirtualJoystickView, Set<ClickEvent>>()

    private var gameContentView: View? = null
    private var hotbarView: HotbarOverlayView? = null
    private var floatingMouseView: FloatingMouseView? = null
    private var floatingCursorView: FloatingCursorView? = null
    private var settingsTriggerView: OverlaySettingsTriggerView? = null
    private var settingsPanelView: OverlaySettingsPanelView? = null
    private var onboardingView: OverlayOnboardingView? = null
    private var keyboardButtonView: OverlayButtonView? = null
    private val targetVisibility = mutableMapOf<View, Boolean>()
    private var lastCursorVisible = false

    var onTouchInteraction: (() -> Unit)? = null
    var onCursorVisibilityChanged: ((visible: Boolean) -> Unit)? = null
    var onTouchSettingsPreview: ((OverlayTouchSettings) -> Unit)? = null
    var onTouchSettingsCommit: ((OverlayTouchSettings) -> Unit)? = null

    fun updateCursorPosition(surfaceX: Float, surfaceY: Float) {
        if (!lastCursorVisible) return
        floatingCursorView?.setCursorPosition(surfaceX, surfaceY)
        floatingMouseView?.syncExternalCursor(surfaceX, surfaceY)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN &&
            !ev.isFromSource(InputDevice.SOURCE_MOUSE) &&
            !ev.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE) &&
            ev.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE
        ) {
            onTouchInteraction?.invoke()
        }
        return super.dispatchTouchEvent(ev)
    }

    fun releaseAllActiveControls() {
        layerHolders.forEach { holder ->
            holder.buttons.forEach { [_, view] -> view.reset() }
            holder.joysticks.forEach { [_, view] -> view.reset() }
        }
        hotbarView?.reset()
        floatingMouseView?.reset()
        settingsTriggerView?.reset()
        keyboardButtonView?.reset()
    }

    init {
        isMotionEventSplittingEnabled = true
        clipChildren = false
        clipToPadding = false
        isFocusable = false
        isFocusableInTouchMode = false

        buildFromLayout()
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

    private fun isDarkTheme(): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun resolveButtonStyle(styleUuid: String?) =
        buttonStylesById[styleUuid]?.resolveConfig(isDarkTheme()) ?: DefaultOverlayLayout.FallbackButtonStyle

    private fun resolveJoystickStyle(styleUuid: String?) =
        joystickStylesById[styleUuid]?.resolveConfig(isDarkTheme()) ?: DefaultOverlayLayout.FallbackJoystickStyle

    private fun buildFromLayout() {
        val locale = context.resources.configuration.locales[0]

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
            addView(hotbar, LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        }

        layout.layers.forEach { layer ->
            layerHiddenOverrides[layer.uuid] = layer.hide
            val holder = LayerHolder(layer)

            layer.textBoxes.forEach { box ->
                val view = OverlayTextBoxView.fromTextBoxData(
                    context = context,
                    data = box,
                    styleConfig = resolveButtonStyle(box.buttonStyle),
                    resolvedText = box.text.resolve(locale),
                )
                holder.textBoxes += box to view
                addView(view, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
            }

            layer.joysticksAndButtons(holder, locale)
            layerHolders += holder
        }

        val cursorOverlay = FloatingCursorView(context)
        floatingCursorView = cursorOverlay
        val floatingMouse = FloatingMouseView(
            context = context,
            onMoveCursor = { x, y -> inputSink.onMouseCursorMoved(x, y) },
            onButtonChanged = { button, pressed ->
                inputSink.onMouseButtonChanged(button, pressed, sourceId = "floating-mouse")
            },
            onLayoutSizeChanged = { targetW, targetH ->
                floatingMouseView?.let { view ->
                    applyFrameBounds(view, 0, 0, targetW, targetH, Gravity.TOP or Gravity.LEFT)
                }
            },
            onExpandedChanged = { syncFloatingCursorVisibility() },
        )
        floatingMouseView = floatingMouse
        addView(
            floatingMouse,
            LayoutParams(floatingMouse.collapsedSizePx, floatingMouse.collapsedSizePx, Gravity.TOP or Gravity.LEFT),
        )
        addView(
            cursorOverlay,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )

        val keyboardBtn = OverlayButtonView.createKeyboardToggle(
            context = context,
            iconDrawable = systemIconProvider.resolve(context, "keyboard"),
        ).apply {
            onButtonClick = { inputSink.onKeyboardToggleRequested(currentState.imeVisible) }
        }
        keyboardButtonView = keyboardBtn
        val kbSizePx = dpInt(42f)
        addView(keyboardBtn, keyboardButtonLayoutParams(kbSizePx))

        val settingsPanel = OverlaySettingsPanelView(
            context = context,
            initialSettings = initialTouchSettings,
            onPreview = { onTouchSettingsPreview?.invoke(it) },
            onCommit = { onTouchSettingsCommit?.invoke(it) },
        )
        val settingsTrigger = OverlaySettingsTriggerView(context) {
            settingsPanel.toggle()
        }
        settingsPanel.onVisibilityChanged = { open ->
            settingsTrigger.isPanelOpen = open
        }
        settingsTriggerView = settingsTrigger
        settingsPanelView = settingsPanel
        addView(
            settingsTrigger,
            LayoutParams(settingsTrigger.triggerSizePx, settingsTrigger.triggerSizePx, Gravity.TOP or Gravity.LEFT),
        )
        addView(settingsPanel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val onboarding = OverlayOnboardingView(context)
        onboardingView = onboarding
        addView(onboarding, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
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

    private fun ControlLayer.joysticksAndButtons(holder: LayerHolder, locale: java.util.Locale) {
        joystickButtons.forEach { joy ->
            val diameter = LayoutPlacementMath.resolveJoystickDiameterPx(
                data = joy,
                containerH = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels,
                density = resources.displayMetrics.density,
            )
            lateinit var view: VirtualJoystickView
            view = VirtualJoystickView(
                context = context,
                data = joy,
                styleConfig = resolveJoystickStyle(joy.joystickStyleId),
                diameterPx = diameter,
                iconProvider = systemIconProvider,
                onStateChanged = { direction, locked, ax, ay ->
                    val prev = activeJoystickEvents[view].orEmpty()
                    val next = buildSet {
                        addAll(joy.directionEvents[direction].orEmpty())
                        if (locked) addAll(joy.lockEvents)
                    }
                    val released = (prev - next).toList()
                    val pressed = (next - prev).toList()
                    val sourceId = "joy:${joy.uuid}"
                    if (released.isNotEmpty()) dispatchClickEvents(released, pressed = false, sourceId = sourceId)
                    if (pressed.isNotEmpty()) dispatchClickEvents(pressed, pressed = true, sourceId = sourceId)
                    activeJoystickEvents[view] = next
                    inputSink.onJoystickAnalog(ax, ay, locked)
                },
            )
            activeJoystickEvents[view] = emptySet()
            holder.joysticks += joy to view
            addView(view, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        }

        normalButtons.forEach { btn ->
            val iconDrawable = btn.icon?.takeIf { it.isNotBlank() }?.let { buttonIconProvider.resolve(context, it) }
            val view = OverlayButtonView.fromNormalButton(
                context = context,
                data = btn,
                styleConfig = resolveButtonStyle(btn.buttonStyle),
                resolvedText = btn.text.resolve(locale),
                iconDrawable = iconDrawable,
            ).apply {
                val sourceId = "btn:${btn.uuid}"
                onPressChanged = { pressed ->
                    dispatchClickEvents(btn.clickEvents, pressed, sourceId)
                }
                onToggleChanged = { active ->
                    dispatchClickEvents(btn.clickEvents, active, sourceId)
                }
            }
            holder.buttons += btn to view
            addView(view, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        }
    }

    private fun dispatchClickEvents(events: List<ClickEvent>, pressed: Boolean, sourceId: String) {
        events.forEach { event ->
            when (event.type) {
                ClickEvent.Type.KEY -> {
                    when (val resolved = KeyNameResolver.resolve(event.key)) {
                        is OverlayInputKey.Scancode -> inputSink.onKeyChanged(resolved.name, pressed, sourceId)
                        is OverlayInputKey.Mouse -> inputSink.onMouseButtonChanged(resolved.button, pressed, sourceId)
                        null -> Unit
                    }
                }
                ClickEvent.Type.LAUNCHER_EVENT -> inputSink.onLauncherEvent(event.key, pressed)
                ClickEvent.Type.SEND_TEXT -> if (pressed) inputSink.onSendText(event.key)
                ClickEvent.Type.SWITCH_LAYER -> if (pressed) {
                    val current = layerHiddenOverrides[event.key] ?: false
                    layerHiddenOverrides[event.key] = !current
                    syncAllVisibility(immediate = false)
                }
                ClickEvent.Type.SHOW_LAYER -> if (pressed) {
                    layerHiddenOverrides[event.key] = false
                    syncAllVisibility(immediate = false)
                }
                ClickEvent.Type.HIDE_LAYER -> if (pressed) {
                    layerHiddenOverrides[event.key] = true
                    syncAllVisibility(immediate = false)
                }
            }
        }
    }

    fun applyWindowInsets(insets: WindowInsets?) {
        if (insets == null) return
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

        if (previous.sidePaddingPx != newState.sidePaddingPx) {
            relayoutAllControls()
        } else if (previous.viewport != newState.viewport) {
            syncFloatingMouseBounds()
        }
        if (previous.inGameplay != newState.inGameplay ||
            previous.textInputActive != newState.textInputActive ||
            previous.mouseConnected != newState.mouseConnected ||
            previous.gamepadConnected != newState.gamepadConnected
        ) {
            syncAllVisibility(immediate = false)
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

        val safeLeft = maxOf(currentState.sidePaddingPx, safeLeftPx)
        val safeTop = safeTopPx
        val safeRight = w - maxOf(currentState.sidePaddingPx, safeRightPx)
        val safeBottom = h - safeBottomPx
        val contentW = (safeRight - safeLeft).coerceAtLeast(1)
        val contentH = (safeBottom - safeTop).coerceAtLeast(1)
        val density = resources.displayMetrics.density

        layerHolders.forEach { holder ->
            holder.buttons.forEach { [data, view] ->
                val [wrapW, wrapH] = if (data.buttonSize.type == ButtonSize.Type.WRAP_CONTENT) {
                    view.measureWrapContent()
                } else {
                    0 to 0
                }
                val [btnW, btnH] = LayoutPlacementMath.resolveSizePx(data.buttonSize, contentW, contentH, density, wrapW, wrapH)
                val [posX, posY] = LayoutPlacementMath.resolvePositionPx(data.position, contentW, contentH, btnW, btnH)
                applyFrameBounds(view, safeLeft + posX, safeTop + posY, btnW, btnH, Gravity.TOP or Gravity.LEFT)
            }

            holder.textBoxes.forEach { [data, view] ->
                val [wrapW, wrapH] = if (data.buttonSize.type == ButtonSize.Type.WRAP_CONTENT) {
                    view.measureWrapContent()
                } else {
                    0 to 0
                }
                val [boxW, boxH] = LayoutPlacementMath.resolveSizePx(data.buttonSize, contentW, contentH, density, wrapW, wrapH)
                val [posX, posY] = LayoutPlacementMath.resolvePositionPx(data.position, contentW, contentH, boxW, boxH)
                applyFrameBounds(view, safeLeft + posX, safeTop + posY, boxW, boxH, Gravity.TOP or Gravity.LEFT)
            }

            holder.joysticks.forEach { [data, view] ->
                val diameter = LayoutPlacementMath.resolveJoystickDiameterPx(data, contentH, density)
                view.setDiameterPx(diameter)
                val [joyW, joyH] = view.measureTotalSizePx()
                val [posX, posY] = LayoutPlacementMath.resolvePositionPx(data.position, contentW, contentH, joyW, joyH)
                applyFrameBounds(view, safeLeft + posX, safeTop + posY, joyW, joyH, Gravity.TOP or Gravity.LEFT)
            }
        }

        keyboardButtonView?.let { btn ->
            val kbSizePx = dpInt(42f)
            val target = keyboardButtonLayoutParams(kbSizePx)
            applyLayoutParamsSafe(btn, target)
        }
        syncFloatingMouseBounds()
    }

    private fun syncFloatingMouseBounds() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val bounds = resolvedDisplayBounds() ?: return
        val rightMargin = maxOf(currentState.sidePaddingPx, safeRightPx) + dpInt(14f).toFloat()
        floatingMouseView?.updateBounds(
            containerWidth = w,
            containerHeight = h,
            viewportOffsetX = bounds.left,
            viewportOffsetY = bounds.top,
            viewportWidth = bounds.width,
            viewportHeight = bounds.height,
            defaultRightMarginPx = rightMargin,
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
            defaultTopPx = safeTopPx + dpInt(10f).toFloat(),
        )
    }

    private fun keyboardButtonLayoutParams(sizePx: Int): LayoutParams {
        val horizontalSafeEnd = maxOf(currentState.sidePaddingPx, safeRightPx)
        return LayoutParams(sizePx, sizePx, Gravity.TOP or Gravity.END).apply {
            marginEnd = horizontalSafeEnd + dpInt(14f)
            topMargin = safeTopPx + dpInt(12f)
        }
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

    private fun applyLayoutParamsSafe(view: View, target: LayoutParams) {
        val current = view.layoutParams as? LayoutParams
        if (current != null &&
            current.width == target.width &&
            current.height == target.height &&
            current.gravity == target.gravity &&
            current.marginEnd == target.marginEnd &&
            current.topMargin == target.topMargin
        ) {
            return
        }
        val apply = Runnable { view.layoutParams = target }
        if (isInLayout) post(apply) else apply.run()
    }

    private fun syncAllVisibility(immediate: Boolean) {
        layerHolders.forEach { holder ->
            val layer = holder.layer
            val hidden = layerHiddenOverrides[layer.uuid] ?: layer.hide
            val layerVisible = !hidden &&
                !(layer.hideWhenMouse && currentState.mouseConnected) &&
                !(layer.hideWhenGamepad && currentState.gamepadConnected) &&
                matchesVisibility(layer.visibilityType, currentState.inGameplay)

            holder.buttons.forEach { [data, view] ->
                setControlVisible(view, layerVisible && matchesVisibility(data.visibilityType, currentState.inGameplay), immediate)
            }
            holder.textBoxes.forEach { [data, view] ->
                setControlVisible(view, layerVisible && matchesVisibility(data.visibilityType, currentState.inGameplay), immediate)
            }
            holder.joysticks.forEach { [data, view] ->
                setControlVisible(view, layerVisible && matchesVisibility(data.visibilityType, currentState.inGameplay), immediate)
            }
        }
        hotbarView?.let { setControlVisible(it, currentState.inGameplay, immediate) }
        floatingMouseView?.let { setControlVisible(it, isFloatingMouseAllowed(), immediate) }
        syncFloatingCursorVisibility()
        keyboardButtonView?.let { setControlVisible(it, currentState.textInputActive, immediate) }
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
        !currentState.inGameplay && !currentState.mouseConnected && !currentState.gamepadConnected

    private fun matchesVisibility(type: VisibilityType, inGameplay: Boolean): Boolean = when (type) {
        VisibilityType.ALWAYS -> true
        VisibilityType.IN_GAME -> inGameplay
        VisibilityType.IN_MENU -> !inGameplay
    }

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
            }
        } else {
            view.isEnabled = true
        }

        view.animate().cancel()
        if (immediate) {
            view.alpha = if (visible) 1f else 0f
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
                .alpha(1f)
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

    class BackTestBannerHandle internal constructor(
        val root: LinearLayout,
        private val titleView: TextView,
        private val messageView: TextView,
        private val switchButton: TextView,
        private val saveButton: TextView,
        private val saveDefaultBg: GradientDrawable,
        private val saveHighlightBg: GradientDrawable,
    ) {
        fun update(
            title: CharSequence,
            message: CharSequence,
            switchLabel: CharSequence,
            highlightSave: Boolean,
        ) {
            titleView.text = title
            messageView.text = message
            switchButton.text = switchLabel
            saveButton.background = if (highlightSave) saveHighlightBg else saveDefaultBg
        }
    }

    fun createBackTestBanner(
        onSwitchMode: () -> Unit,
        onSave: () -> Unit,
        onDismiss: () -> Unit,
    ): BackTestBannerHandle {
        val padH = dpInt(12f)
        val padV = dpInt(10f)
        val strokePx = OverlayStyle.dp(context, OverlayStyle.BORDER_WIDTH_DP).roundToInt().coerceAtLeast(1)
        val cornerPx = OverlayStyle.dp(context, OverlayStyle.SQUARE_CORNER_DP)

        fun bannerBoxBg(fillColor: Int, borderColor: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerPx
            setColor(fillColor)
            setStroke(strokePx, borderColor)
        }

        fun makeActionChip(label: CharSequence, bg: GradientDrawable, click: () -> Unit): TextView =
            TextView(context).apply {
                text = label
                textSize = 12f
                setTextColor(Color.WHITE)
                isFocusable = false
                isFocusableInTouchMode = false
                isClickable = true
                setPadding(dpInt(10f), dpInt(6f), dpInt(10f), dpInt(6f))
                background = bg
                setOnClickListener { click() }
            }

        val titleView = TextView(context).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val messageView = TextView(context).apply {
            textSize = 12f
            setTextColor(0xD9FFFFFF.toInt())
            setPadding(0, dpInt(4f), 0, dpInt(8f))
        }

        val defaultChipBg = bannerBoxBg(OverlayStyle.BASE_FILL_COLOR, OverlayStyle.OUTER_BORDER_COLOR)
        val saveDefaultBg = bannerBoxBg(OverlayStyle.BASE_FILL_COLOR, OverlayStyle.OUTER_BORDER_COLOR)
        val saveHighlightBg = bannerBoxBg(OverlayStyle.IME_ACCENT_FILL_COLOR, OverlayStyle.IME_ACCENT_BORDER_COLOR)
        val switchButton = makeActionChip("", defaultChipBg, onSwitchMode)
        val saveButton = makeActionChip("可以打开，保存", saveDefaultBg, onSave)
        val closeButton = makeActionChip("关闭", bannerBoxBg(OverlayStyle.BASE_FILL_COLOR, OverlayStyle.OUTER_BORDER_COLOR), onDismiss)

        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isFocusable = false
            isFocusableInTouchMode = false
            addView(switchButton)
            addView(saveButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dpInt(8f)
            })
            addView(closeButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dpInt(8f)
            })
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            setPadding(padH, padV, padH, padV)
            background = bannerBoxBg(OverlayStyle.HINT_FILL_COLOR, OverlayStyle.OUTER_BORDER_COLOR)
            addView(titleView)
            addView(messageView)
            addView(buttonRow)
        }

        return BackTestBannerHandle(
            root = root,
            titleView = titleView,
            messageView = messageView,
            switchButton = switchButton,
            saveButton = saveButton,
            saveDefaultBg = saveDefaultBg,
            saveHighlightBg = saveHighlightBg,
        )
    }

    fun createHintBanner(text: CharSequence): TextView {
        val padH = dpInt(12f)
        val padV = dpInt(10f)
        return TextView(context).apply {
            this.text = text
            setTextColor(Color.WHITE)
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = OverlayStyle.dp(context, OverlayStyle.SQUARE_CORNER_DP)
                setColor(OverlayStyle.HINT_FILL_COLOR)
                setStroke(
                    OverlayStyle.dp(context, OverlayStyle.BORDER_WIDTH_DP).roundToInt().coerceAtLeast(1),
                    OverlayStyle.OUTER_BORDER_COLOR,
                )
            }
        }
    }

    private fun dpInt(value: Float): Int = OverlayStyle.dp(context, value).roundToInt()
}
