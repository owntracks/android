package org.owntracks.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import org.owntracks.android.R

// Material 3 tones around the brand blue (OTPrimaryBlue, #3f72b5). Material 3 fills any role left
// unset from its default purple palette, so containers and surfaces are set here too.
private val Blue90 = Color(0xFFD6E3FF)
private val Blue10 = Color(0xFF001B3E)
private val Blue30 = Color(0xFF224A85)

private val lightNeutrals =
    lightColorScheme(
        background = Color(0xFFF9F9FF),
        onBackground = Color(0xFF191C20),
        surface = Color(0xFFF9F9FF),
        onSurface = Color(0xFF191C20),
        surfaceVariant = Color(0xFFE0E2EC),
        onSurfaceVariant = Color(0xFF44474E),
        surfaceTint = Color(0xFF3F72B5),
        outline = Color(0xFF74777F),
        outlineVariant = Color(0xFFC4C6D0),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF3F3FA),
        surfaceContainer = Color(0xFFEDEDF4),
        surfaceContainerHigh = Color(0xFFE7E8EE),
        surfaceContainerHighest = Color(0xFFE2E2E9),
    )

private val darkNeutrals =
    darkColorScheme(
        background = Color(0xFF111318),
        onBackground = Color(0xFFE2E2E9),
        surface = Color(0xFF111318),
        onSurface = Color(0xFFE2E2E9),
        surfaceVariant = Color(0xFF44474E),
        onSurfaceVariant = Color(0xFFC4C6D0),
        surfaceTint = Color(0xFFAAC7FF),
        outline = Color(0xFF8E9099),
        outlineVariant = Color(0xFF44474E),
        surfaceContainerLowest = Color(0xFF0C0E13),
        surfaceContainerLow = Color(0xFF191C20),
        surfaceContainer = Color(0xFF1D2024),
        surfaceContainerHigh = Color(0xFF282A2F),
        surfaceContainerHighest = Color(0xFF33353A),
    )

/**
 * The Compose counterpart of the XML `Theme.Owntracks`, for screens built in Compose: the brand
 * blue as primary and secondary (as that theme has), with matching containers and neutrals.
 *
 * Day/night follows the configuration, which `AppCompatDelegate` sets from the app's theme
 * preference, so it must be hosted in an `AppCompatActivity`.
 */
@Composable
fun OwnTracksTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
  val brand = colorResource(R.color.OTPrimaryBlue)
  val colorScheme =
      if (darkTheme) {
        darkNeutrals.copy(
            primary = brand,
            onPrimary = Color.White,
            primaryContainer = Blue30,
            onPrimaryContainer = Blue90,
            secondary = brand,
            onSecondary = Color.White,
            secondaryContainer = Blue30,
            onSecondaryContainer = Blue90,
        )
      } else {
        lightNeutrals.copy(
            primary = brand,
            onPrimary = Color.White,
            primaryContainer = Blue90,
            onPrimaryContainer = Blue10,
            secondary = brand,
            onSecondary = Color.White,
            secondaryContainer = Blue90,
            onSecondaryContainer = Blue10,
        )
      }
  MaterialTheme(colorScheme = colorScheme, content = content)
}
