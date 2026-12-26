package r3.lexis.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class LexisSemanticColors(
    val scrabbleValid: Color,
    val scrabbleValidContainer: Color,
    val wordInvalid: Color,
    val wordInvalidContainer: Color,
    val tileBadge: Color,
    val tileBadgeText: Color
)

private val LightSemanticColors = LexisSemanticColors(
    scrabbleValid = ScrabbleValidLight,
    scrabbleValidContainer = ScrabbleValidContainerLight,
    wordInvalid = WordInvalidLight,
    wordInvalidContainer = WordInvalidContainerLight,
    tileBadge = TileBadgeLight,
    tileBadgeText = TileBadgeTextLight
)

private val DarkSemanticColors = LexisSemanticColors(
    scrabbleValid = ScrabbleValidDark,
    scrabbleValidContainer = ScrabbleValidContainerDark,
    wordInvalid = WordInvalidDark,
    wordInvalidContainer = WordInvalidContainerDark,
    tileBadge = TileBadgeDark,
    tileBadgeText = TileBadgeTextDark
)

val LocalLexisColors = staticCompositionLocalOf { LightSemanticColors }

private val DarkColorScheme = darkColorScheme(
    primary = DarkInkPrimary,
    onPrimary = DarkInkOnPrimary,
    primaryContainer = DarkInkPrimaryContainer,
    onPrimaryContainer = DarkInkOnPrimaryContainer,
    secondary = DarkWarmSecondary,
    secondaryContainer = DarkWarmSecondaryContainer,
    onSecondaryContainer = DarkWarmOnSecondaryContainer,
    background = NightBackground,
    onBackground = NightOnSurface,
    surface = NightSurface,
    onSurface = NightOnSurface,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = NightOnSurfaceVariant,
    outline = NightOutline,
    outlineVariant = NightOutlineVariant,
    error = WordInvalidDark,
    errorContainer = WordInvalidContainerDark
)

private val LightColorScheme = lightColorScheme(
    primary = InkPrimary,
    onPrimary = InkOnPrimary,
    primaryContainer = InkPrimaryContainer,
    onPrimaryContainer = InkOnPrimaryContainer,
    secondary = WarmSecondary,
    secondaryContainer = WarmSecondaryContainer,
    onSecondaryContainer = WarmOnSecondaryContainer,
    background = PaperBackground,
    onBackground = PaperOnSurface,
    surface = PaperSurface,
    onSurface = PaperOnSurface,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = PaperOnSurfaceVariant,
    outline = PaperOutline,
    outlineVariant = PaperOutlineVariant,
    error = WordInvalidLight,
    errorContainer = WordInvalidContainerLight
)

object LexisThemeExtras {
    val colors: LexisSemanticColors
        @Composable get() = LocalLexisColors.current
}

@Composable
fun LexisTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalLexisColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
