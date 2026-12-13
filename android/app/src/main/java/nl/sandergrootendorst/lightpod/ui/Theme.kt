package nl.sandergrootendorst.lightpod.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// Benaderingen van Apple's systeemkleuren in de donkere stand; exact afstemmen in fase 3.
val Mint = Color(0xFF66D4CF)
val Teal = Color(0xFF40C8E0)

// De donkergroene kaartkleur uit ContentView.swift: Color(red: 0.045, green: 0.20, blue: 0.19).
val CardGreen = Color(0xFF0B3330)

// Apple's .secondary voor tekst in de donkere stand: wit met 60% dekking.
val Secondary = Color.White.copy(alpha = 0.6f)

private val colors = darkColorScheme(
    primary = Mint,
    onPrimary = Color.Black,
    secondary = Teal,
    onSecondary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
)

@Composable
fun LightpodTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors) {
        // Tekst zonder eigen kleur is wit, net als .primary op iOS. Zonder dit tekent Compose
        // buiten een Surface zwarte tekst, die op de zwarte achtergrond onzichtbaar is.
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
