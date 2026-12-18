/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal data class LaunchCurtainTransition(
    val sharedTransitionScope: SharedTransitionScope,
    val animatedVisibilityScope: AnimatedVisibilityScope,
    val landscapeRadius: State<Dp>,
    val editingTransition: Boolean,
    val captionAlpha: State<Float>,
    val launchTransition: Boolean,
    val buttonColor: State<Color>,
    val buttonContentColor: State<Color>,
    val buttonRadius: State<Dp>,
    val homeScrimAlpha: State<Float>,
    val curtainScrimAlpha: State<Float>,
)

internal val LocalLaunchCurtainTransition =
    staticCompositionLocalOf<LaunchCurtainTransition?> { null }
internal val LocalLaunchPresentation = staticCompositionLocalOf<LaunchPresentation?> { null }

internal const val KEY_LAUNCH_CAPTION = "launch-caption"
internal const val KEY_LAUNCH_ACTION = "launch-action"

internal const val LANDSCAPE_TRANSITION_MS = 360
internal const val LAUNCH_TRANSITION_MS = 550
internal val LaunchEasing = FastOutSlowInEasing
internal val HomeLandscapeRadius = 28.dp
internal val EditorLandscapeRadius = 20.dp
internal val HomeLaunchButtonRadius = 20.dp
internal val CurtainLaunchButtonRadius = 28.dp
private data class LandscapeKey(val instanceId: String?)

@Composable
internal fun Modifier.sharedLandscape(instanceId: String?, restingRadius: Dp = HomeLandscapeRadius): Modifier {
    val transition = LocalLaunchCurtainTransition.current
        ?: return clip(RoundedCornerShape(restingRadius))
    val duration = if (transition.launchTransition) LAUNCH_TRANSITION_MS else LANDSCAPE_TRANSITION_MS
    return launcherSharedElement(LandscapeKey(instanceId), duration = duration)
        .clip(RoundedCornerShape(transition.landscapeRadius.value))
}

@Composable
internal fun Modifier.landscapeCaptionOverlay(enabled: Boolean): Modifier {
    val transition = LocalLaunchCurtainTransition.current ?: return this
    if (!enabled || !transition.editingTransition) return this
    return with(transition.sharedTransitionScope) {
        this@landscapeCaptionOverlay
            .renderInSharedTransitionScopeOverlay(zIndexInOverlay = 1f)
            .graphicsLayer {
                alpha = transition.captionAlpha.value
                shape = RoundedCornerShape(bottomStart = HomeLandscapeRadius, bottomEnd = HomeLandscapeRadius)
                clip = true
            }
    }
}

@Composable
internal fun Modifier.launchScrimOverlay(curtain: Boolean): Modifier {
    val transition = LocalLaunchCurtainTransition.current ?: return this
    if (!transition.launchTransition) return this
    return with(transition.sharedTransitionScope) {
        this@launchScrimOverlay.renderInSharedTransitionScopeOverlay(zIndexInOverlay = .5f)
            .graphicsLayer {
                alpha = if (curtain) transition.curtainScrimAlpha.value else transition.homeScrimAlpha.value
                if (!curtain) {
                    shape = RoundedCornerShape(bottomStart = HomeLandscapeRadius, bottomEnd = HomeLandscapeRadius)
                    clip = true
                }
            }
    }
}

@Composable
internal fun Modifier.launcherSharedElement(
    key: Any,
    enabled: Boolean = true,
    zIndexInOverlay: Float = 0f,
    duration: Int = LAUNCH_TRANSITION_MS,
): Modifier {
    if (!enabled) return this
    val transition = LocalLaunchCurtainTransition.current ?: return this
    val bounds = remember(duration) { BoundsTransform { _, _ -> tween(duration, easing = LaunchEasing) } }
    return with(transition.sharedTransitionScope) {
        this@launcherSharedElement.sharedElement(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = transition.animatedVisibilityScope,
            boundsTransform = bounds,
            zIndexInOverlay = zIndexInOverlay,
        )
    }
}

@Composable
internal fun LaunchActionButton(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    curtain: Boolean,
    content: @Composable RowScope.() -> Unit,
) {
    val transition = LocalLaunchCurtainTransition.current
    val morphing = transition?.launchTransition == true
    val colors = MaterialTheme.colorScheme
    val background = if (morphing) transition.buttonColor.value else if (curtain) colors.error else colors.primary
    val foreground = if (morphing) transition.buttonContentColor.value else if (curtain) colors.onError else colors.onPrimary
    val radius = if (morphing) transition.buttonRadius.value
        else if (curtain) CurtainLaunchButtonRadius else HomeLaunchButtonRadius
    // After the morph, measure the curtain button exactly as GameActivity does.
    val shareBounds = !curtain || morphing || transition?.sharedTransitionScope?.isTransitionActive == true
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.launcherSharedElement(KEY_LAUNCH_ACTION, enabled = shareBounds, zIndexInOverlay = 2f)
            .then(modifier),
        shape = RoundedCornerShape(radius),
        colors = ButtonDefaults.buttonColors(
            containerColor = background,
            contentColor = foreground,
            disabledContainerColor = if (morphing) background else background.copy(alpha = .6f),
            disabledContentColor = if (morphing) foreground else foreground.copy(alpha = .8f),
        ),
        content = content,
    )
}
