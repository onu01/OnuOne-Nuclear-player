package com.example.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
    val localBadge: Color = SourceLocalAccent,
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
    dynamicColorMode: DynamicColorMode = DynamicColorMode.ALBUM_ART,
    albumPalette: AlbumDynamicPalette? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val baseScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    val wallpaperScheme: ColorScheme? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }

    val targetScheme: ColorScheme = when (dynamicColorMode) {
        DynamicColorMode.STUDIO_DEFAULT -> baseScheme
        DynamicColorMode.WALLPAPER -> wallpaperScheme ?: baseScheme
        DynamicColorMode.ALBUM_ART -> {
            if (albumPalette != null) {
                val tokens = AlbumColorExtractor.buildThemeTokens(albumPalette, darkTheme)
                baseScheme.copy(
                    primary = tokens.primary,
                    onPrimary = tokens.onPrimary,
                    primaryContainer = tokens.primaryContainer,
                    onPrimaryContainer = tokens.onPrimaryContainer,
                    secondary = tokens.secondary,
                    onSecondary = tokens.onSecondary,
                    secondaryContainer = tokens.secondaryContainer,
                    onSecondaryContainer = tokens.onSecondaryContainer,
                    tertiary = tokens.tertiary,
                    onTertiary = tokens.onTertiary,
                    tertiaryContainer = tokens.tertiaryContainer,
                    onTertiaryContainer = tokens.onTertiaryContainer,
                    background = tokens.background,
                    surface = tokens.surface,
                    surfaceContainer = tokens.surfaceContainer,
                    surfaceContainerHigh = tokens.surfaceContainerHigh,
                    surfaceVariant = tokens.surfaceVariant,
                    outline = tokens.outline
                )
            } else {
                wallpaperScheme ?: baseScheme
            }
        }
    }

    val animSpec = tween<Color>(durationMillis = 520)
    val primary by animateColorAsState(targetScheme.primary, animSpec, label = "theme_primary")
    val onPrimary by animateColorAsState(targetScheme.onPrimary, animSpec, label = "theme_on_primary")
    val primaryContainer by animateColorAsState(targetScheme.primaryContainer, animSpec, label = "theme_primary_c")
    val onPrimaryContainer by animateColorAsState(targetScheme.onPrimaryContainer, animSpec, label = "theme_on_primary_c")
    val secondary by animateColorAsState(targetScheme.secondary, animSpec, label = "theme_secondary")
    val onSecondary by animateColorAsState(targetScheme.onSecondary, animSpec, label = "theme_on_secondary")
    val secondaryContainer by animateColorAsState(targetScheme.secondaryContainer, animSpec, label = "theme_secondary_c")
    val onSecondaryContainer by animateColorAsState(targetScheme.onSecondaryContainer, animSpec, label = "theme_on_secondary_c")
    val tertiary by animateColorAsState(targetScheme.tertiary, animSpec, label = "theme_tertiary")
    val tertiaryContainer by animateColorAsState(targetScheme.tertiaryContainer, animSpec, label = "theme_tertiary_c")
    val background by animateColorAsState(targetScheme.background, animSpec, label = "theme_bg")
    val surface by animateColorAsState(targetScheme.surface, animSpec, label = "theme_surface")
    val surfaceContainer by animateColorAsState(targetScheme.surfaceContainer, animSpec, label = "theme_surface_c")
    val surfaceContainerHigh by animateColorAsState(targetScheme.surfaceContainerHigh, animSpec, label = "theme_surface_ch")

    val animatedScheme = targetScheme.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        tertiaryContainer = tertiaryContainer,
        background = background,
        surface = surface,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh
    )

    val extended = if (darkTheme) {
        NuclearExtendedColors(
            audiusBadge = SourceAudiusAccent,
            archiveBadge = SourceArchiveAccent,
            radioBadge = SourceRadioAccent,
            itunesBadge = SourceItunesAccent,
            youtubeMusicBadge = SourceYouTubeMusicAccent,
            spotifyBadge = SourceSpotifyAccent,
            podcastBadge = SourcePodcastAccent,
            localBadge = SourceLocalAccent,
            heroScrim = animatedScheme.background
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
            localBadge = Color(0xFF0F766E),
            heroScrim = animatedScheme.background
        )
    }

    CompositionLocalProvider(LocalNuclearColors provides extended) {
        MaterialTheme(
            colorScheme = animatedScheme,
            typography = Typography,
            shapes = NuclearShapes,
            content = content
        )
    }
}
