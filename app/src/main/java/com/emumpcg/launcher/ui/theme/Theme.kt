package com.emumpcg.launcher.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CyberBg = Color(0xFF070B14)
val CyberSurface = Color(0xFF0F172A)
val CyberCard = Color(0xFF131D33)
val CyberBorder = Color(0xFF1E2D4A)
val NeonCyan = Color(0xFF38BDF8)
val NeonPurple = Color(0xFFA855F7)
val NeonGreen = Color(0xFF22C55E)
val NeonAmber = Color(0xFFF59E0B)

private val EmuGamingColors = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Color(0xFF041C2C),
    secondary = NeonPurple,
    onSecondary = Color.White,
    background = CyberBg,
    surface = CyberSurface,
    surfaceVariant = CyberCard,
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8)
)

@Composable
fun EmuMpcgTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EmuGamingColors,
        content = content
    )
}

val DeepObsidian = CyberBg
val SurfaceDark = CyberSurface
val CardDark = CyberCard
