package com.aljazaari.attendance.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val EmeraldPrimary = Color(0xFF0F5132)
val EmeraldSecondary = Color(0xFF198754)
val GoldAccent = Color(0xFFC59B27)
val CreamBackground = Color(0xFFF7F9F7)
val CardSurface = Color(0xFFFFFFFF)
val SoftEmeraldContainer = Color(0xFFE6F4EC)
val DarkInk = Color(0xFF1A2820)
val MutedInk = Color(0xFF5A6B61)
val ErrorRed = Color(0xFFB3261E)

private val AlJazaariColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color.White,
    primaryContainer = SoftEmeraldContainer,
    onPrimaryContainer = EmeraldPrimary,
    secondary = GoldAccent,
    onSecondary = Color(0xFF1F1600),
    secondaryContainer = Color(0xFFF8EED0),
    onSecondaryContainer = Color(0xFF3E2E00),
    background = CreamBackground,
    onBackground = DarkInk,
    surface = CardSurface,
    onSurface = DarkInk,
    surfaceVariant = Color(0xFFEBF0EC),
    onSurfaceVariant = MutedInk,
    error = ErrorRed,
    onError = Color.White
)

@Composable
fun AlJazaariAttendanceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AlJazaariColorScheme,
        content = content
    )
}
