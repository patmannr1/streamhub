package tv.streamhub.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.tv.material3.ColorScheme
import androidx.tv.material3.darkColorScheme

/**
 * "Kino-Dunkel mit Gold": fast-schwarzer Grund, anthrazitfarbene Flächen, ein warmer Gold-Akzent für
 * Fokus, Auswahl und Fortschritt. Bewusst nur ein Akzent - Poster und Backdrops liefern die Farbe,
 * nicht die Oberfläche.
 */
object StreamHubColors {
    val Background = Color(0xFF0A0A0C)
    val Surface = Color(0xFF141417)
    val SurfaceVariant = Color(0xFF1E1E23)
    val OnSurface = Color(0xFFF2F2F2)
    val OnSurfaceVariant = Color(0xFFA8A8B0)

    val Gold = Color(0xFFE0B45C)
    val GoldBright = Color(0xFFF0C86E)
    val OnGold = Color(0xFF1A1300)
    val GoldContainer = Color(0xFF3A2E12)
    val OnGoldContainer = Color(0xFFF5DFA6)
    val GoldMuted = Color(0xFFC9A96E)
    val OnGoldMuted = Color(0xFF1C1500)
    val GoldMutedContainer = Color(0xFF2A2418)
    val OnGoldMutedContainer = Color(0xFFE8D8B0)

    val Steel = Color(0xFF8FA3B8)
    val OnSteel = Color(0xFF0D141B)
    val SteelContainer = Color(0xFF22303C)
    val OnSteelContainer = Color(0xFFD6E2EE)

    val Error = Color(0xFFFF6B6B)
    val OnError = Color(0xFF2B0000)
    val ErrorContainer = Color(0xFF4A1515)
    val OnErrorContainer = Color(0xFFFFD6D6)

    val Border = Color(0xFF33333A)
    val BorderVariant = Color(0xFF26262C)

    /** Werte außerhalb des Material-Schemas (Overlays, Balken, Glow). */
    val goldGlow = Gold.copy(alpha = 0.35f)
    val overlayScrim = Color.Black.copy(alpha = 0.8f)
    val progressTrack = Color.White.copy(alpha = 0.25f)
}

val StreamHubColorScheme: ColorScheme = darkColorScheme(
    primary = StreamHubColors.Gold,
    onPrimary = StreamHubColors.OnGold,
    primaryContainer = StreamHubColors.GoldContainer,
    onPrimaryContainer = StreamHubColors.OnGoldContainer,
    inversePrimary = Color(0xFF7A5A1A),
    secondary = StreamHubColors.GoldMuted,
    onSecondary = StreamHubColors.OnGoldMuted,
    secondaryContainer = StreamHubColors.GoldMutedContainer,
    onSecondaryContainer = StreamHubColors.OnGoldMutedContainer,
    tertiary = StreamHubColors.Steel,
    onTertiary = StreamHubColors.OnSteel,
    tertiaryContainer = StreamHubColors.SteelContainer,
    onTertiaryContainer = StreamHubColors.OnSteelContainer,
    background = StreamHubColors.Background,
    onBackground = StreamHubColors.OnSurface,
    surface = StreamHubColors.Surface,
    onSurface = StreamHubColors.OnSurface,
    surfaceVariant = StreamHubColors.SurfaceVariant,
    onSurfaceVariant = StreamHubColors.OnSurfaceVariant,
    surfaceTint = StreamHubColors.Gold,
    inverseSurface = StreamHubColors.OnSurface,
    inverseOnSurface = StreamHubColors.Surface,
    error = StreamHubColors.Error,
    onError = StreamHubColors.OnError,
    errorContainer = StreamHubColors.ErrorContainer,
    onErrorContainer = StreamHubColors.OnErrorContainer,
    border = StreamHubColors.Border,
    borderVariant = StreamHubColors.BorderVariant,
    scrim = Color.Black,
)
