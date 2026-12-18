package nl.sandergrootendorst.lightpod.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// Apple's systeemkleuren in de donkere stand, zoals de iOS-app ze toont (de app is altijd donker).
// Bron: Apple's Human Interface Guidelines, "Color", tabel "System colors", waarden van juni 2025
// (iOS 26). Op oudere iOS-versies zijn mint en teal iets anders.
/**
 * De accentkleur van de hele app: het lichtere blauwgroen uit Ralfs ontwerp
 * "Lightpod – compact redesign" (#63E6E2), op iOS en Android gelijk.
 */
val Mint = Color(0xFF63E6E2)

/** .teal: R0 G210 B224. Voor wat er nu speelt, de tabbladen en de playlistknop. */
val Teal = Color(0xFF00D2E0)

/** .red (de knop met role: .destructive): R255 G69 B58. Voor wegvegen (sinds iOS 21645f8). */
val Destructive = Color(0xFFFF453A)

// Grijstinten uit Ralfs ontwerp.
/** Bijzaken: podcast en datum, gewone tabbladen, pictogrammen. */
val MetaGray = Color(0xFF8E8E93)

/** Randen van de spelerbalk en de tabbladen. */
val BarBorder = Color(0xFF2C2C2E)

/** De tekst en pictogrammen van een leeg scherm (emptyStateText op iOS, sinds 66903e2): wit op 25%. */
val EmptyStateText = Color.White.copy(alpha = 0.25f)

// De donkergroene kaartkleur uit ContentView.swift: Color(red: 0.045, green: 0.20, blue: 0.19).
val CardGreen = Color(0xFF0B3330)

// Apple's .secondary voor tekst in de donkere stand (secondaryLabel): R235 G235 B245 met 60% dekking.
val Secondary = Color(0x99EBEBF5)

/** .secondary.opacity(x) op iOS: de dekking van .secondary maal x. */
fun secondary(opacity: Float): Color = Secondary.copy(alpha = Secondary.alpha * opacity)

// Apple's separator (Divider) in de donkere stand: R84 G84 B88 met 60% dekking.
val Separator = Color(0x99545458)

private val colors = darkColorScheme(
    primary = Mint,
    onPrimary = Color.Black,
    secondary = Teal,
    onSecondary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    outlineVariant = Separator,
)

@Composable
fun LightpodTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors) {
        // Tekst zonder eigen kleur is wit, net als .primary op iOS. Zonder dit tekent Compose
        // buiten een Surface zwarte tekst, die op de zwarte achtergrond onzichtbaar is.
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
