package com.boppi.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.boppi.app.R

private val Lavender = Color(0xFFC2A2FF)
private val Purple = Color(0xFF7048B8)
private val Fredoka = FontFamily(Font(R.font.fredoka_variable))

private val DarkColors = darkColorScheme(
    primary = Lavender,
    onPrimary = Color(0xFF211438),
    secondary = Color(0xFFDAC9FF),
    onSecondary = Color(0xFF211438),
    background = Color(0xFF0D0B12),
    onBackground = Color(0xFFF5F0FC),
    surface = Color(0xFF17141E),
    onSurface = Color(0xFFF5F0FC),
    surfaceVariant = Color(0xFF282331),
    onSurfaceVariant = Color(0xFFC8BFD3),
    outline = Color(0xFF71687D)
)

private val LightColors = lightColorScheme(
    primary = Purple,
    onPrimary = Color.White,
    secondary = Color(0xFF8A68C7),
    onSecondary = Color.White,
    background = Color(0xFFFAF8FD),
    onBackground = Color(0xFF201B29),
    surface = Color.White,
    onSurface = Color(0xFF201B29),
    surfaceVariant = Color(0xFFF0ECF5),
    onSurfaceVariant = Color(0xFF5E5668),
    outline = Color(0xFF857B91)
)

private fun TextStyle.fredoka() = copy(fontFamily = Fredoka)

private val BoppiTypography = Typography().let { type ->
    Typography(
        displayLarge = type.displayLarge.fredoka(), displayMedium = type.displayMedium.fredoka(),
        displaySmall = type.displaySmall.fredoka(), headlineLarge = type.headlineLarge.fredoka(),
        headlineMedium = type.headlineMedium.fredoka(), headlineSmall = type.headlineSmall.fredoka(),
        titleLarge = type.titleLarge.fredoka(), titleMedium = type.titleMedium.fredoka(),
        titleSmall = type.titleSmall.fredoka(), bodyLarge = type.bodyLarge.fredoka(),
        bodyMedium = type.bodyMedium.fredoka(), bodySmall = type.bodySmall.fredoka(),
        labelLarge = type.labelLarge.fredoka(), labelMedium = type.labelMedium.fredoka(),
        labelSmall = type.labelSmall.fredoka()
    )
}

@Composable
fun BoppiTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = BoppiTypography,
        content = content
    )
}
