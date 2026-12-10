package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = AtomicMint,
    onPrimary = OnAtomicMint,
    primaryContainer = AtomicMintContainer,
    onPrimaryContainer = OnAtomicMintContainer,
    secondary = ElectricCyan,
    onSecondary = OnElectricCyan,
    secondaryContainer = ElectricCyanContainer,
    onSecondaryContainer = OnElectricCyanContainer,
    tertiary = SolarAmber,
    onTertiary = OnSolarAmber,
    tertiaryContainer = SolarAmberContainer,
    onTertiaryContainer = OnSolarAmberContainer,
    background = NuclearDarkBackground,
    onBackground = NuclearDarkText,
    surface = NuclearDarkSurface,
    onSurface = NuclearDarkText,
    surfaceVariant = NuclearDarkSurfaceVariant,
    onSurfaceVariant = NuclearDarkTextMuted,
    surfaceContainerLowest = NuclearDarkBackground,
    surfaceContainerLow = NuclearDarkSurface,
    surfaceContainer = NuclearDarkSurfaceContainer,
    surfaceContainerHigh = NuclearDarkSurfaceContainerHigh,
    surfaceContainerHighest = NuclearDarkSurfaceVariant,
    outline = NuclearDarkOutline,
    error = NuclearErrorDark,
    onError = Color.Black
)

private val LightColorScheme = lightColorScheme(
    primary = MintPrimaryLight,
    onPrimary = OnMintPrimaryLight,
    primaryContainer = MintContainerLight,
    onPrimaryContainer = OnMintContainerLight,
    secondary = CyanSecondaryLight,
    onSecondary = OnCyanSecondaryLight,
    secondaryContainer = CyanContainerLight,
    onSecondaryContainer = OnCyanContainerLight,
    tertiary = AmberTertiaryLight,
    onTertiary = OnAmberTertiaryLight,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = OnAmberTertiaryContainerLight,
    background = NuclearLightBackground,
    onBackground = NuclearLightText,
    surface = NuclearLightSurface,
    onSurface = NuclearLightText,
    surfaceVariant = NuclearLightSurfaceVariant,
    onSurfaceVariant = NuclearLightTextMuted,
    surfaceContainerLowest = NuclearLightSurface,
    surfaceContainerLow = NuclearLightBackground,
    surfaceContainer = NuclearLightSurfaceContainer,
    surfaceContainerHigh = NuclearLightSurfaceContainerHigh,
    surfaceContainerHighest = NuclearLightSurfaceVariant,
    outline = NuclearLightOutline,
    error = NuclearErrorLight,
    onError = Color.White
)

@Immutable
data class NuclearExtendedColors(
    val audiusBadge: Color = SourceAudiusAccent,
    val archiveBadge: Color = SourceArchiveAccent,
    val radioBadge: Color = SourceRadioAccent,
    val itunesBadge: Color = SourceItunesAccent,
    val youtubeMusicBadge: Color = SourceYouTubeMusicAccent,
    val spotifyBadge: Color = SourceSpotifyAccent,
    val podcastBadge: Color = SourcePodcastAccent,
    val heroScrim: Color = NuclearDarkBackground
)

val LocalNuclearColors = staticCompositionLocalOf { NuclearExtendedColors() }

val NuclearShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun NuclearTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extended = if (darkTheme) {
        NuclearExtendedColors(
            audiusBadge = SourceAudiusAccent,
            archiveBadge = SourceArchiveAccent,
            radioBadge = SourceRadioAccent,
            itunesBadge = SourceItunesAccent,
            youtubeMusicBadge = SourceYouTubeMusicAccent,
            spotifyBadge = SourceSpotifyAccent,
            podcastBadge = SourcePodcastAccent,
            heroScrim = NuclearDarkBackground
        )
    } else {
        NuclearExtendedColors(
            audiusBadge = Color(0xFF7E22CE),
            archiveBadge = Color(0xFF0284C7),
            radioBadge = Color(0xFF059669),
            itunesBadge = Color(0xFFD97706),
            youtubeMusicBadge = Color(0xFFDC2626),
            spotifyBadge = Color(0xFF15803D),
            podcastBadge = Color(0xFFDB2777),
            heroScrim = NuclearLightBackground
        )
    }

    CompositionLocalProvider(LocalNuclearColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = NuclearShapes,
            content = content
        )
    }
}
