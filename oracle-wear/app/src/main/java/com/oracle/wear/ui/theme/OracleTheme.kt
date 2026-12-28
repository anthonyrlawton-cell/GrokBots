package com.oracle.wear.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.MaterialTheme

object OracleColors {
    val BgCanvas = Color(0xFF000000)
    val SurfaceChip = Color(0xFF161A20)
    val SurfaceBorder = Color(0xFF2B323D)
    val TextPrimary = Color(0xFFF4F7FA)
    val TextSecondary = Color(0xFF9AA6B8)
    val AccentReady = Color(0xFF38BDF8)
    val AccentConnecting = Color(0xFF60A5FA)
    val AccentListening = Color(0xFF2DD4BF)
    val AccentThinking = Color(0xFFA78BFA)
    val AccentSpeaking = Color(0xFF5EEAD4)
    val AccentStop = Color(0xFFEF4444)
    val AccentWarn = Color(0xFFF59E0B)
    val AccentError = Color(0xFFF87171)
    val StateDisconnected = Color(0xFF64748B)
    val StateDisconnectedLabel = Color(0xFF94A3B8)
    val OrbDarkCenter = Color(0xFF0D1117)
}

@Composable
fun OracleTheme(content: @Composable () -> Unit) {
    MaterialTheme(content = content)
}
