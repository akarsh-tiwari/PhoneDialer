package com.phonedialer.app.ui.theme

import androidx.compose.ui.graphics.Color

// Google Phone / Material 3 Blue Palette
val GoogleBlue = Color(0xFF1A73E8)
val GoogleBlueDark = Color(0xFF8AB4F8)
val GoogleBlueContainer = Color(0xFFD3E3FD)
val GoogleBlueContainerDark = Color(0xFF004A77)

val CallAcceptGreen = Color(0xFF1E8E3E)
val CallEndRed = Color(0xFFD93025)
val RecordingRed = Color(0xFFEA4335)
val MissedCallRed = Color(0xFFD93025)
val OutgoingGreen = Color(0xFF1E8E3E)
val IncomingBlue = Color(0xFF1A73E8)

// Pastel avatar colors matching Google Contacts / Google Dialer
val AvatarColors = listOf(
    Color(0xFF1A73E8),
    Color(0xFF1E8E3E),
    Color(0xFFE37400),
    Color(0xFF9334E6),
    Color(0xFFD93025),
    Color(0xFF007B83),
    Color(0xFFC2185B),
    Color(0xFF5F6368)
)

fun avatarColorFor(seed: String): Color {
    val index = kotlin.math.abs(seed.hashCode()) % AvatarColors.size
    return AvatarColors[index]
}
