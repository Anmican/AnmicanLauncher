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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.HorizontalScrollView
import org.anmican.overlay.model.OverlayDisplayConstraints
import kotlin.math.roundToInt
import org.anmican.overlay.R
import org.anmican.overlay.model.OverlayDisplaySettings

enum class OnboardingStage {
    MENU,
    GAMEPLAY,
}

/**
 * Two-stage first-launch onboarding overlay with pinned header/footer (never clipped on
 * landscape phones), quick display setup (side padding + render scale) in MENU stage,
 * and explicit Back = ESC guidance.
 */
@SuppressLint("ViewConstructor")
internal class OverlayOnboardingView(
    context: Context,
    initialDisplaySettings: OverlayDisplaySettings = OverlayDisplaySettings(),
    private var displayConstraints: OverlayDisplayConstraints = OverlayDisplayConstraints(),
) : FrameLayout(context) {

    var onDismissRequested: ((OnboardingStage) -> Unit)? = null
    var onQuickDisplaySettingsChanged: ((OverlayDisplaySettings) -> Unit)? = null

    private var currentStage: OnboardingStage? = null
    private var currentDisplaySettings = initialDisplaySettings.clamped()

    private val cardWidthPx: Int
    private val useTwoColumns: Boolean
    private val bodyScroll: ScrollView
    private val badgeView: TextView
    private val titleView: TextView
    private val subtitleView: TextView
    private val quickDisplayCard: LinearLayout
    private val paddingAutoChip: TextView
    private val paddingFullChip: TextView
    private val scaleChips: RenderScaleChips
    private val rowsContainer: LinearLayout
    private val tipView: TextView
    private val footerHintView: TextView
    private val confirmButton: TextView

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = true
        visibility = GONE
        alpha = 0f
        setBackgroundColor(OverlayStyle.SCRIM_COLOR)
        setOnClickListener { }

        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        val maxCardWidth = dp(600f)
        val margin = dp(14f)
        val availWidth = (context.resources.displayMetrics.widthPixels - margin * 2).coerceAtLeast(dp(280f))
        cardWidthPx = minOf(maxCardWidth, availWidth)
        useTwoColumns = cardWidthPx >= dp(430f)

        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PANEL_DP)
            setColor(OverlayStyle.PANEL_BG_COLOR)
            setStroke(dp(OverlayStyle.BORDER_WIDTH_DP).coerceAtLeast(1), OverlayStyle.PANEL_BORDER_COLOR)
        }

        val badgeBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
            setColor(OverlayStyle.ACCENT_SOFT_FILL_COLOR)
            setStroke(dp(1f).coerceAtLeast(1), 0x598AB8FF)
        }

        badgeView = TextView(context).apply {
            textSize = 11f
            setTextColor(OverlayStyle.ACCENT_BORDER_COLOR)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10f), dp(3f), dp(10f), dp(3f))
            background = badgeBg
            isFocusable = false
        }

        titleView = TextView(context).apply {
            textSize = 16.5f
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = false
        }

        subtitleView = TextView(context).apply {
            textSize = 12f
            setTextColor(OverlayStyle.TEXT_SECONDARY_COLOR)
            isFocusable = false
        }

        val headerTopRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            addView(badgeView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(titleView, LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply { marginStart = dp(8f) })
        }

        val headerSection = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
            setPadding(dp(16f), dp(11f), dp(16f), dp(7f))
            addView(headerTopRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(subtitleView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(3f) })
        }

        paddingAutoChip = makeChoiceChip(context.getString(R.string.overlay_quick_padding_auto)) {
            updateQuickDisplay(currentDisplaySettings.copy(sidePaddingPx = null))
        }
        paddingFullChip = makeChoiceChip(context.getString(R.string.overlay_quick_padding_full)) {
            updateQuickDisplay(currentDisplaySettings.copy(sidePaddingPx = 0))
        }
        scaleChips = RenderScaleChips(
            makeChip = { click -> makeChoiceChip("", click) },
            style = ::styleChoiceChip,
        ) { scale ->
            updateQuickDisplay(currentDisplaySettings.copy(renderScale = scale))
        }

        quickDisplayCard = buildQuickDisplayCard(::dp)

        rowsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
        }

        tipView = TextView(context).apply {
            textSize = 11.5f
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            setLineSpacing(dp(1.5f).toFloat(), 1f)
            setPadding(dp(11f), dp(7f), dp(11f), dp(7f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_CONTROL_DP)
                setColor(OverlayStyle.ACCENT_SOFT_FILL_COLOR)
                setStroke(dp(1f).coerceAtLeast(1), 0x4D8AB8FF)
            }
            isFocusable = false
        }

        val bodyContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
            setPadding(dp(16f), dp(2f), dp(16f), dp(8f))
            addView(quickDisplayCard, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(6f) })
            addView(rowsContainer, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(tipView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6f) })
        }

        bodyScroll = ScrollView(context).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(bodyContent, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        val footerDivider = View(context).apply {
            setBackgroundColor(0x18FFFFFF)
        }

        footerHintView = TextView(context).apply {
            text = context.getString(R.string.overlay_footer_settings_hint)
            textSize = 11f
            setTextColor(OverlayStyle.TEXT_MUTED_COLOR)
            isFocusable = false
        }

        val buttonBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_PILL_DP)
            setColor(OverlayStyle.ACCENT_PRIMARY_COLOR)
        }

        confirmButton = TextView(context).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            setPadding(dp(20f), dp(8f), dp(20f), dp(8f))
            background = buttonBg
            setOnClickListener {
                val stage = currentStage ?: return@setOnClickListener
                onDismissRequested?.invoke(stage)
            }
        }

        val footerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            setPadding(dp(16f), dp(8f), dp(16f), dp(10f))
            addView(footerHintView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12f)
            })
            addView(confirmButton)
        }

        val card = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxH = (context.resources.displayMetrics.heightPixels - dp(24f)).coerceAtLeast(dp(240f))
                val specH = MeasureSpec.getSize(heightMeasureSpec)
                val cappedH = if (specH > 0) minOf(specH, maxH) else maxH
                super.onMeasure(
                    widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(cappedH, MeasureSpec.AT_MOST),
                )
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = false
            background = cardBg
            addView(headerSection, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(bodyScroll, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ))
            addView(footerDivider, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1f).coerceAtLeast(1),
            ))
            addView(footerRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
        }

        addView(
            card,
            LayoutParams(cardWidthPx, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(margin, dp(12f), margin, dp(12f))
            },
        )
        syncDisplayChipStates()
    }

    fun syncDisplaySettings(
        settings: OverlayDisplaySettings,
        constraints: OverlayDisplayConstraints = displayConstraints,
    ) {
        displayConstraints = constraints
        currentDisplaySettings = settings.clamped()
        syncDisplayChipStates()
    }

    fun show(stage: OnboardingStage) {
        currentStage = stage
        renderStage(stage)
        bodyScroll.scrollTo(0, 0)
        bodyScroll.post { bodyScroll.scrollTo(0, 0) }
        animate().cancel()
        visibility = VISIBLE
        alpha = 0f
        animate()
            .alpha(1f)
            .setDuration(OverlayStyle.FADE_DURATION_MS)
            .start()
    }

    fun dismiss() {
        if (visibility != VISIBLE) return
        currentStage = null
        animate().cancel()
        animate()
            .alpha(0f)
            .setDuration(OverlayStyle.FADE_DURATION_MS)
            .withEndAction {
                visibility = GONE
                alpha = 0f
            }
            .start()
    }

    private fun buildQuickDisplayCard(dp: (Float) -> Int): LinearLayout {
        fun makeGroup(labelRes: Int, chips: List<View>): LinearLayout {
            val label = TextView(context).apply {
                text = context.getString(labelRes)
                textSize = 11f
                setTextColor(OverlayStyle.TEXT_MUTED_COLOR)
                isFocusable = false
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = false
                chips.forEachIndexed { idx, chip ->
                    addView(chip, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        if (idx > 0) marginStart = dp(5f)
                    })
                }
            }
            return LinearLayout(context).apply {
                orientation = if (useTwoColumns) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                gravity = if (useTwoColumns) Gravity.CENTER_VERTICAL else Gravity.START
                isFocusable = false
                addView(label)
                addView(HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(row)
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (useTwoColumns) marginStart = dp(6f) else topMargin = dp(4f)
                })
            }
        }

        val paddingGroup = makeGroup(R.string.overlay_quick_padding_label, listOf(paddingAutoChip, paddingFullChip))
        val scaleGroup = makeGroup(R.string.overlay_quick_scale_label, scaleChips.views)

        val controlsRow = LinearLayout(context).apply {
            orientation = if (useTwoColumns) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (useTwoColumns) Gravity.CENTER_VERTICAL else Gravity.START
            isFocusable = false
            if (useTwoColumns) {
                addView(paddingGroup, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(scaleGroup, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(10f) })
            } else {
                addView(paddingGroup)
                addView(scaleGroup, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(6f) })
            }
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
            setPadding(dp(11f), dp(7f), dp(11f), dp(7f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_CONTROL_DP)
                setColor(OverlayStyle.SUBCARD_BG_COLOR)
                setStroke(dp(1f).coerceAtLeast(1), OverlayStyle.SUBCARD_BORDER_COLOR)
            }
            addView(controlsRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
        }
    }

    private fun makeChoiceChip(label: String, onClick: () -> Unit): TextView {
        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()
        return TextView(context).apply {
            text = label
            textSize = 11.5f
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
            setOnClickListener { onClick() }
        }
    }

    private fun styleChoiceChip(chip: TextView, selected: Boolean) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()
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

    private fun updateQuickDisplay(next: OverlayDisplaySettings) {
        currentDisplaySettings = next.clamped()
        syncDisplayChipStates()
        onQuickDisplaySettingsChanged?.invoke(currentDisplaySettings)
    }

    private fun syncDisplayChipStates() {
        val isAuto = currentDisplaySettings.sidePaddingPx == null
        val isFull = currentDisplaySettings.sidePaddingPx == 0
        styleChoiceChip(paddingAutoChip, isAuto)
        styleChoiceChip(paddingFullChip, isFull)
        scaleChips.sync(displayConstraints, currentDisplaySettings)
    }

    private fun renderStage(stage: OnboardingStage) {
        rowsContainer.removeAllViews()
        when (stage) {
            OnboardingStage.MENU -> {
                badgeView.text = context.getString(R.string.overlay_quick_start_menus)
                titleView.text = context.getString(R.string.overlay_welcome_to_anmican_launcher)
                subtitleView.text = context.getString(R.string.overlay_menu_introduction)
                quickDisplayCard.visibility = VISIBLE
                syncDisplayChipStates()
                addGesturePairs(
                    listOf(
                        context.getString(R.string.overlay_tap) to context.getString(R.string.overlay_tap_menu),
                        context.getString(R.string.overlay_swipe) to context.getString(R.string.overlay_drag_menu),
                        context.getString(R.string.overlay_long_press) to context.getString(R.string.overlay_hold_menu),
                        context.getString(R.string.overlay_swipe_vertical) to context.getString(R.string.overlay_scroll_through_mods_worlds_or_settings),
                    ),
                )
                tipView.text = context.getString(R.string.overlay_back_esc_banner_menu)
                confirmButton.text = context.getString(R.string.overlay_got_it)
            }

            OnboardingStage.GAMEPLAY -> {
                badgeView.text = context.getString(R.string.overlay_quick_start_in_game)
                titleView.text = context.getString(R.string.overlay_playing_in_aworld)
                subtitleView.text = context.getString(R.string.overlay_world_introduction)
                quickDisplayCard.visibility = GONE
                addGesturePairs(
                    listOf(
                        context.getString(R.string.overlay_tap) to context.getString(R.string.overlay_tap_world),
                        context.getString(R.string.overlay_swipe) to context.getString(R.string.overlay_look_around),
                        context.getString(R.string.overlay_long_press) to context.getString(R.string.overlay_hold_world),
                        context.getString(R.string.overlay_swipe_sideways_with_two_fingers) to context.getString(R.string.overlay_switch_hotbar),
                    ),
                )
                tipView.text = context.getString(R.string.overlay_mining_hint)
                confirmButton.text = context.getString(R.string.overlay_play)
            }
        }
    }

    private fun addGesturePairs(items: List<Pair<String, String>>) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        if (!useTwoColumns) {
            items.forEachIndexed { idx, (gesture, desc) ->
                rowsContainer.addView(
                    makeGestureCard(gesture, desc, ::dp),
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { if (idx > 0) topMargin = dp(6f) },
                )
            }
            return
        }

        items.chunked(2).forEachIndexed { rowIdx, pair ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                isFocusable = false
                addView(
                    makeGestureCard(pair[0].first, pair[0].second, ::dp),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f),
                )
                if (pair.size > 1) {
                    addView(
                        makeGestureCard(pair[1].first, pair[1].second, ::dp),
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                            marginStart = dp(8f)
                        },
                    )
                } else {
                    addView(
                        View(context),
                        LinearLayout.LayoutParams(0, 0, 1f).apply { marginStart = dp(8f) },
                    )
                }
            }
            rowsContainer.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { if (rowIdx > 0) topMargin = dp(6f) },
            )
        }
    }

    private fun makeGestureCard(
        gesture: String,
        description: String,
        dp: (Float) -> Int,
    ): LinearLayout {
        val title = TextView(context).apply {
            text = gesture
            textSize = 12f
            setTextColor(OverlayStyle.ACCENT_BORDER_COLOR)
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = false
        }
        val desc = TextView(context).apply {
            text = description
            textSize = 11.5f
            setTextColor(OverlayStyle.TEXT_PRIMARY_COLOR)
            setLineSpacing(dp(1.5f).toFloat(), 1f)
            isFocusable = false
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = OverlayStyle.dp(context, OverlayStyle.RADIUS_CONTROL_DP)
                setColor(OverlayStyle.SUBCARD_BG_COLOR)
                setStroke(dp(1f).coerceAtLeast(1), OverlayStyle.SUBCARD_BORDER_COLOR)
            }
            addView(title)
            addView(desc, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(2f) })
        }
    }
}
