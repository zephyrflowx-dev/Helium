package com.helium.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val HeliumColors = lightColorScheme(
    primary = Color(0xFF00ACC1),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F7FA),
    onPrimaryContainer = Color(0xFF1F2D33),
    secondary = Color(0xFFFF6F61),
    onSecondary = Color.White,
    background = Color(0xFFFFFBF5),
    onBackground = Color(0xFF1F2D33),
    surface = Color(0xFFFFFBF5),
    onSurface = Color(0xFF1F2D33),
    surfaceVariant = Color(0xFFF3ECE1),
    onSurfaceVariant = Color(0xFF455A64)
)

@Composable
fun HeliumTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = HeliumColors,
        content = content
    )
}
