package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// KMK -->
/**
 * Neutral grayscale colors for Mekuri's default theme. The default dark appearance is intentionally
 * low-glare, with crisp white controls and text rather than a saturated accent color.
 */
internal object TachiyomiColorScheme : BaseColorScheme() {

    override val darkScheme = darkColorScheme(
        primary = Color(0xFFE7E7E7),
        onPrimary = Color(0xFF202020),
        primaryContainer = Color(0xFF3A3A3A),
        onPrimaryContainer = Color(0xFFF5F5F5),
        inversePrimary = Color(0xFF555555),
        secondary = Color(0xFFD6D6D6), // Unread badge
        onSecondary = Color(0xFF202020), // Unread badge text
        secondaryContainer = Color(0xFF353535), // Navigation bar selector pill & pro
        onSecondaryContainer = Color(0xFFF5F5F5), // Navigation bar selector icon
        tertiary = Color(0xFF7ADC77), // Downloaded badge
        onTertiary = Color(0xFF003909), // Downloaded badge text
        tertiaryContainer = Color(0xFF005312),
        onTertiaryContainer = Color(0xFF95F990),
        background = Color(0xFF121212),
        onBackground = Color(0xFFF0F0F0),
        surface = Color(0xFF121212),
        onSurface = Color(0xFFF0F0F0),
        surfaceVariant = Color(0xFF1C1C1C), // Navigation bar background (ThemePrefWidget)
        onSurfaceVariant = Color(0xFFC8C8C8),
        surfaceTint = Color(0xFFE7E7E7),
        inverseSurface = Color(0xFFE8E8E8),
        inverseOnSurface = Color(0xFF202020),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF929292),
        outlineVariant = Color(0xFF474747),
        surfaceContainerLowest = Color(0xFF101010),
        surfaceContainerLow = Color(0xFF171717),
        surfaceContainer = Color(0xFF1C1C1C), // Navigation bar background
        surfaceContainerHigh = Color(0xFF242424),
        surfaceContainerHighest = Color(0xFF2B2B2B),
    )

    override val lightScheme = lightColorScheme(
        primary = Color(0xFF292929),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFE4E4E4),
        onPrimaryContainer = Color(0xFF171717),
        inversePrimary = Color(0xFFD2D2D2),
        secondary = Color(0xFF444444), // Unread badge
        onSecondary = Color(0xFFFFFFFF), // Unread badge text
        secondaryContainer = Color(0xFFE4E4E4), // Navigation bar selector pill & progress indicator (remaining)
        onSecondaryContainer = Color(0xFF202020), // Navigation bar selector icon
        tertiary = Color(0xFF006E1B), // Downloaded badge
        onTertiary = Color(0xFFFFFFFF), // Downloaded badge text
        tertiaryContainer = Color(0xFF95F990),
        onTertiaryContainer = Color(0xFF002203),
        background = Color(0xFFFAFAFA),
        onBackground = Color(0xFF1B1B1B),
        surface = Color(0xFFFAFAFA),
        onSurface = Color(0xFF1B1B1B),
        surfaceVariant = Color(0xFFF0F0F0), // Navigation bar background (ThemePrefWidget)
        onSurfaceVariant = Color(0xFF444444),
        surfaceTint = Color(0xFF292929),
        inverseSurface = Color(0xFF303030),
        inverseOnSurface = Color(0xFFF2F2F2),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF757575),
        outlineVariant = Color(0xFFC5C5C5),
        surfaceContainerLowest = Color(0xFFF5F5F5),
        surfaceContainerLow = Color(0xFFF7F7F7),
        surfaceContainer = Color(0xFFF0F0F0), // Navigation bar background
        surfaceContainerHigh = Color(0xFFFCFCFC),
        surfaceContainerHighest = Color(0xFFFCFCFC),
    )
}
// KMK <--
