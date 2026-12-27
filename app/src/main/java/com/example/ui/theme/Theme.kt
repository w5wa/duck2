package com.example.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val CyberDarkColorScheme =
  darkColorScheme(
    primary = CyberCyan,
    onPrimary = CyberOnCyan,
    primaryContainer = CyberCyanTint,
    onPrimaryContainer = CyberCyan,
    secondary = CyberMagenta,
    onSecondary = CyberOnMagenta,
    secondaryContainer = CyberMagentaTint,
    onSecondaryContainer = CyberMagenta,
    tertiary = CyberMint,
    onTertiary = CyberOnMint,
    tertiaryContainer = CyberMintTint,
    onTertiaryContainer = CyberMint,
    background = CyberVoid,
    onBackground = CyberTextPrimary,
    surface = CyberSurface,
    onSurface = CyberTextPrimary,
    surfaceVariant = CyberSurfaceRaised,
    onSurfaceVariant = CyberTextSecondary,
    outline = CyberBorder,
    outlineVariant = CyberBorderBright,
    error = CyberRed,
    onError = CyberOnMagenta,
    errorContainer = CyberRedTint,
    onErrorContainer = CyberRed,
  )

private val CyberShapes =
  Shapes(
    small = CutCornerShape(6.dp),
    medium = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp),
    large = CutCornerShape(topStart = 16.dp, bottomEnd = 16.dp),
  )

@Composable
fun DuktoCyberTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = CyberDarkColorScheme,
    typography = CyberTypography,
    shapes = CyberShapes,
    content = content,
  )
}
