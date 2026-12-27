/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val FallbackDarkColorScheme = darkColorScheme(
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF1F4788),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFFC2C9D6),
    onSecondary = Color(0xFF2B313B),
    secondaryContainer = Color(0xFF262B35),
    onSecondaryContainer = Color(0xFFE1E6F0),
    tertiary = Color(0xFFF4B8C5),
    onTertiary = Color(0xFF4B252E),
    tertiaryContainer = Color(0xFF643B44),
    onTertiaryContainer = Color(0xFFFFD9E1),
    background = Color(0xFF0A0B0E),
    onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF0E1015),
    surfaceBright = Color(0xFF363A44),
    onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF1E222B),
    onSurfaceVariant = Color(0xFFC0C6D4),
    surfaceContainerLowest = Color(0xFF08090C),
    surfaceContainerLow = Color(0xFF14171E),
    surfaceContainer = Color(0xFF1A1E27),
    surfaceContainerHigh = Color(0xFF222733),
    surfaceContainerHighest = Color(0xFF2B3140),
    outline = Color(0xFF484F5E),
    outlineVariant = Color(0xFF2F3542),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF5C0009),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val ExpressiveCameraShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val ExpressiveCameraTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 64.sp,
        lineHeight = 72.sp,
        letterSpacing = (-1.5).sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    headlineSmallEmphasized = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.25).sp,
    ),
    titleLargeEmphasized = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleMediumEmphasized = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    labelLargeEmphasized = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AviumCameraTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val baseScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context)
    } else {
        FallbackDarkColorScheme
    }

    MaterialExpressiveTheme(
        colorScheme = baseScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = ExpressiveCameraShapes,
        typography = ExpressiveCameraTypography,
        content = content,
    )
}
