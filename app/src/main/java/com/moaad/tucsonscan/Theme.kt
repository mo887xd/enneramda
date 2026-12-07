package com.moaad.tucsonscan

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Navy = Color(0xFF002C5F)
val Bg = Color(0xFF0B0F14)
val Panel = Color(0xFF141B24)
val PanelHi = Color(0xFF1B2530)
val Cyan = Color(0xFF00AAD2)
val Silver = Color(0xFFC5CBD3)
val Muted = Color(0xFF7D8896)
val Alert = Color(0xFFE5484D)
val Amber = Color(0xFFF5A524)
val Good = Color(0xFF3DD68C)

@Composable
fun TucsonTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Cyan, onPrimary = Bg, secondary = Silver,
            background = Bg, onBackground = Color.White,
            surface = Panel, onSurface = Color.White, error = Alert
        ),
        content = content
    )
}
