/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

internal val LightColorScheme = lightColorScheme(
    primary = Color(0xFF246BCE),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCEDFFF),
    onPrimaryContainer = Color(0xFF15365F),
    secondary = Color(0xFF52657F),
    secondaryContainer = Color(0xFFCCDEF9),
    onSecondaryContainer = Color(0xFF233B59),
    tertiary = Color(0xFF8A632D),
    background = Color(0xFFE9EEF6),
    onBackground = Color(0xFF192B42),
    surface = Color(0xFFFAFCFF),
    onSurface = Color(0xFF192B42),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF8FAFF),
    surfaceContainerHigh = Color(0xFFDDE8F8),
    surfaceContainerHighest = Color(0xFFD3E1F5),
    onSurfaceVariant = Color(0xFF53647B),
    outline = Color(0xFF74849B),
    outlineVariant = Color(0xFFCAD7EA)
)

internal val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFA6C8FF),
    onPrimary = Color(0xFF07315F),
    primaryContainer = Color(0xFF214875),
    onPrimaryContainer = Color(0xFFD7E7FF),
    secondary = Color(0xFFB5C8E3),
    secondaryContainer = Color(0xFF304660),
    onSecondaryContainer = Color(0xFFD8E7FB),
    tertiary = Color(0xFFE8C18A),
    background = Color(0xFF101824),
    onBackground = Color(0xFFE1EAF8),
    surface = Color(0xFF141E2D),
    onSurface = Color(0xFFE1EAF8),
    surfaceContainerLow = Color(0xFF203045),
    surfaceContainer = Color(0xFF203047),
    surfaceContainerHigh = Color(0xFF293B53),
    surfaceContainerHighest = Color(0xFF32465F),
    onSurfaceVariant = Color(0xFFB7C6DC),
    outline = Color(0xFF8195B0),
    outlineVariant = Color(0xFF3D506B)
)

internal val LightSuccessColor = Color(0xFF237A48)
internal val DarkSuccessColor = Color(0xFF8BD8A8)

internal val LocalSuccessColor = staticCompositionLocalOf { LightSuccessColor }

internal val ColorScheme.success: Color
    @Composable get() = LocalSuccessColor.current
