package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val NovaSwarmDarkScheme = darkColorScheme(
    primary = NsCyan,
    onPrimary = NsObsidian,
    primaryContainer = Color(0xFF083344),
    onPrimaryContainer = NsCyan,
    secondary = NsTeal,
    onSecondary = NsObsidian,
    secondaryContainer = Color(0xFF0F2F2E),
    onSecondaryContainer = NsTeal,
    tertiary = NsAmber,
    onTertiary = NsObsidian,
    error = NsCrimson,
    onError = Color.White,
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFCA5A5),
    background = NsObsidian,
    onBackground = NsTextPrimary,
    surface = NsSurface,
    onSurface = NsTextPrimary,
    surfaceVariant = NsSurfaceHigh,
    onSurfaceVariant = NsTextSecondary,
    outline = NsSurfaceBorder,
    outlineVariant = Color(0xFF1A263C),
)

private val NovaSwarmLightScheme = lightColorScheme(
    primary = NsLightPrimary,
    onPrimary = Color.White,
    secondary = Color(0xFF0F766E),
    onSecondary = Color.White,
    error = NsCrimsonDark,
    onError = Color.White,
    background = NsLightBg,
    onBackground = NsLightText,
    surface = NsLightSurface,
    onSurface = NsLightText,
    surfaceVariant = NsLightSurfaceHigh,
    onSurfaceVariant = NsLightMuted,
    outline = Color(0xFFCBD5E1),
)

private val NovaSwarmTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

private val NovaSwarmShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) NovaSwarmDarkScheme else NovaSwarmLightScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = NovaSwarmTypography,
        shapes = NovaSwarmShapes,
        content = content,
    )
}
