package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme =
  darkColorScheme(
    primary = MinimalPrimary,
    primaryContainer = MinimalPrimaryContainer,
    onPrimary = MinimalOnPrimary,
    secondary = MinimalSecondary,
    secondaryContainer = MinimalSecondaryContainer,
    onSecondary = MinimalOnSecondary,
    tertiary = MinimalTertiary,
    tertiaryContainer = MinimalTertiaryContainer,
    background = Color(0xFF111827), // Deep elegant dark grey for dark mode
    surface = Color(0xFF1F2937),
    onBackground = Color(0xFFF9FAFB),
    onSurface = Color(0xFFF9FAFB)
  )

private val LightColorScheme =
  lightColorScheme(
    primary = MinimalPrimary,
    primaryContainer = MinimalPrimaryContainer,
    onPrimary = MinimalOnPrimary,
    secondary = MinimalSecondary,
    secondaryContainer = MinimalSecondaryContainer,
    onSecondary = MinimalOnSecondary,
    tertiary = MinimalTertiary,
    tertiaryContainer = MinimalTertiaryContainer,
    background = MinimalBackground,
    surface = MinimalSurface,
    onBackground = MinimalTextMain,
    onSurface = MinimalTextMain,
    outline = MinimalOutline
  )

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  // Set default dynamicColor to false to align with our specific Minimalist branding
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }

      darkTheme -> DarkColorScheme
      else -> LightColorScheme
    }

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
