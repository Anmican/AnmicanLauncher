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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt
import org.anmican.overlay.R

enum class OnboardingStage {
    MENU,
    GAMEPLAY,
}

/**
 * Two-stage first-launch onboarding overlay matching [OverlayStyle]'s dark translucent HUD aesthetic.
 * Blocks underlying touch events while visible so players can read and dismiss intentionally.
 */
@SuppressLint("ViewConstructor")
internal class OverlayOnboardingView(
    context: Context,
) : FrameLayout(context) {

    var onDismissRequested: ((OnboardingStage) -> Unit)? = null

    private var currentStage: OnboardingStage? = null
    private val badgeView: TextView
    private val titleView: TextView
    private val subtitleView: TextView
    private val rowsContainer: LinearLayout
    private val tipView: TextView
    private val confirmButton: TextView

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = true
        visibility = GONE
        alpha = 0f
        setBackgroundColor(0x88000000.toInt())
        // Absorb backdrop clicks so touches never leak into the game surface.
        setOnClickListener { }

        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, 12f)
            setColor(0xF018181C.toInt())
            setStroke(dp(1.5f).coerceAtLeast(1), OverlayStyle.OUTER_BORDER_COLOR)
        }

        val badgeBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, 99f)
            setColor(OverlayStyle.IME_ACCENT_FILL_COLOR)
            setStroke(dp(1f).coerceAtLeast(1), OverlayStyle.IME_ACCENT_BORDER_COLOR)
        }

        badgeView = TextView(context).apply {
            textSize = 11f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10f), dp(3f), dp(10f), dp(3f))
            background = badgeBg
            isFocusable = false
        }

        titleView = TextView(context).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = false
        }

        subtitleView = TextView(context).apply {
            textSize = 12.5f
            setTextColor(0xCCFFFFFF.toInt())
            isFocusable = false
        }

        rowsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
        }

        tipView = TextView(context).apply {
            textSize = 11.5f
            setTextColor(0xB8FFFFFF.toInt())
            setLineSpacing(dp(2f).toFloat(), 1f)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = OverlayStyle.dp(context, 8f)
                setColor(0x18FFFFFF)
            }
            isFocusable = false
        }

        val buttonBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, 8f)
            setColor(OverlayStyle.IME_ACCENT_FILL_COLOR)
            setStroke(dp(1.2f).coerceAtLeast(1), OverlayStyle.IME_ACCENT_BORDER_COLOR)
        }

        confirmButton = TextView(context).apply {
            textSize = 13.5f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            setPadding(dp(18f), dp(9f), dp(18f), dp(9f))
            background = buttonBg
            setOnClickListener {
                val stage = currentStage ?: return@setOnClickListener
                onDismissRequested?.invoke(stage)
            }
        }

        val footerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            isFocusable = false
            addView(confirmButton)
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
            addView(badgeView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(titleView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8f) })
            addView(subtitleView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(2f) })
            addView(rowsContainer, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10f) })
            addView(tipView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10f) })
            addView(footerRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12f) })
        }

        val scrollView = ScrollView(context).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            background = cardBg
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            addView(content)
        }

        val maxCardWidth = dp(420f)
        val margin = dp(20f)
        val availWidth = (context.resources.displayMetrics.widthPixels - margin * 2).coerceAtLeast(dp(260f))
        val cardWidth = minOf(maxCardWidth, availWidth)
        addView(
            scrollView,
            LayoutParams(cardWidth, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(margin, margin, margin, margin)
            },
        )
    }

    fun show(stage: OnboardingStage) {
        currentStage = stage
        renderStage(stage)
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

    private fun renderStage(stage: OnboardingStage) {
        rowsContainer.removeAllViews()
        when (stage) {
            OnboardingStage.MENU -> {
                badgeView.text = context.getString(R.string.overlay_quick_start_menus)
                titleView.text = context.getString(R.string.overlay_welcome_to_anmican_launcher)
                subtitleView.text = context.getString(R.string.overlay_menu_introduction)
                addGestureRow(context.getString(R.string.overlay_tap), context.getString(R.string.overlay_tap_menu))
                addGestureRow(context.getString(R.string.overlay_swipe), context.getString(R.string.overlay_drag_menu))
                addGestureRow(context.getString(R.string.overlay_long_press), context.getString(R.string.overlay_hold_menu))
                addGestureRow(context.getString(R.string.overlay_swipe_vertical), context.getString(R.string.overlay_scroll_through_mods_worlds_or_settings))
                tipView.text = context.getString(R.string.overlay_keyboard_hint)
                confirmButton.text = context.getString(R.string.overlay_got_it)
            }

            OnboardingStage.GAMEPLAY -> {
                badgeView.text = context.getString(R.string.overlay_quick_start_in_game)
                titleView.text = context.getString(R.string.overlay_playing_in_aworld)
                subtitleView.text = context.getString(R.string.overlay_world_introduction)
                addGestureRow(context.getString(R.string.overlay_tap), context.getString(R.string.overlay_tap_world))
                addGestureRow(context.getString(R.string.overlay_swipe), context.getString(R.string.overlay_look_around))
                addGestureRow(context.getString(R.string.overlay_long_press), context.getString(R.string.overlay_hold_world))
                addGestureRow(context.getString(R.string.overlay_swipe_sideways_with_two_fingers), context.getString(R.string.overlay_switch_hotbar))
                tipView.text = context.getString(R.string.overlay_mining_hint)
                confirmButton.text = context.getString(R.string.overlay_play)
            }
        }
    }

    private fun addGestureRow(gesture: String, description: String) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        val tagBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = OverlayStyle.dp(context, 6f)
            setColor(0x28FFFFFF)
            setStroke(dp(1f).coerceAtLeast(1), OverlayStyle.OUTER_BORDER_COLOR)
        }

        val tagView = TextView(context).apply {
            text = gesture
            textSize = 12f
            setTextColor(OverlayStyle.IME_ACCENT_BORDER_COLOR)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = dp(86f)
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            background = tagBg
            isFocusable = false
        }

        val descView = TextView(context).apply {
            text = description
            textSize = 12.5f
            setTextColor(0xE6FFFFFF.toInt())
            isFocusable = false
        }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            setPadding(0, dp(4f), 0, dp(4f))
            addView(tagView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(descView, LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply { marginStart = dp(10f) })
        }
        rowsContainer.addView(row)
    }
}
