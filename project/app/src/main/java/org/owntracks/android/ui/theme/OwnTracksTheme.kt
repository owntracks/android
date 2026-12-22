package org.owntracks.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.owntracks.android.R

/** Trailkeep interface face (Barlow) and people-and-data face (Barlow Semi Condensed). */
val Barlow =
    FontFamily(
        Font(R.font.barlow_regular, FontWeight.Normal),
        Font(R.font.barlow_medium, FontWeight.Medium),
        Font(R.font.barlow_semibold, FontWeight.SemiBold),
        Font(R.font.barlow_bold, FontWeight.Bold),
    )

val BarlowSemiCondensed =
    FontFamily(
        Font(R.font.barlow_semi_condensed_medium, FontWeight.Medium),
        Font(R.font.barlow_semi_condensed_semibold, FontWeight.SemiBold),
        Font(R.font.barlow_semi_condensed_bold, FontWeight.Bold),
    )

private val typography =
    Typography().run {
      copy(
          displayLarge = displayLarge.copy(fontFamily = Barlow),
          displayMedium = displayMedium.copy(fontFamily = Barlow),
          displaySmall = displaySmall.copy(fontFamily = Barlow),
          headlineLarge = headlineLarge.copy(fontFamily = Barlow),
          headlineMedium = headlineMedium.copy(fontFamily = Barlow),
          headlineSmall = headlineSmall.copy(fontFamily = Barlow),
          titleLarge = titleLarge.copy(fontFamily = Barlow, fontWeight = FontWeight.SemiBold),
          titleMedium = titleMedium.copy(fontFamily = Barlow, fontWeight = FontWeight.SemiBold),
          titleSmall = titleSmall.copy(fontFamily = Barlow, fontWeight = FontWeight.SemiBold),
          bodyLarge = bodyLarge.copy(fontFamily = Barlow),
          bodyMedium = bodyMedium.copy(fontFamily = Barlow),
          bodySmall = bodySmall.copy(fontFamily = Barlow),
          labelLarge = labelLarge.copy(fontFamily = Barlow, fontWeight = FontWeight.SemiBold),
          labelMedium = labelMedium.copy(fontFamily = Barlow),
          labelSmall = labelSmall.copy(fontFamily = Barlow),
      )
    }

/**
 * The Compose counterpart of the XML `Theme.Owntracks`. Every color comes from the `tk_*` token
 * resources (values and values-night), the same ones the XML theme uses, so both look alike.
 *
 * Day/night follows the configuration, which `AppCompatDelegate` sets from the app's theme
 * preference, so it must be hosted in an `AppCompatActivity`.
 */
@Composable
fun OwnTracksTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
  val paper = colorResource(R.color.tk_paper)
  val fog = colorResource(R.color.tk_fog)
  val ink = colorResource(R.color.tk_ink)
  val inkMuted = colorResource(R.color.tk_ink_muted)
  val overprint = colorResource(R.color.tk_overprint)
  val onOverprint = colorResource(R.color.tk_on_overprint)
  val line = colorResource(R.color.tk_line)
  val lineStrong = colorResource(R.color.tk_line_strong)
  val base = if (darkTheme) darkColorScheme() else lightColorScheme()
  val colorScheme =
      base.copy(
          primary = overprint,
          onPrimary = onOverprint,
          primaryContainer = fog,
          onPrimaryContainer = ink,
          secondary = overprint,
          onSecondary = onOverprint,
          secondaryContainer = fog,
          onSecondaryContainer = ink,
          tertiary = overprint,
          onTertiary = onOverprint,
          background = paper,
          onBackground = ink,
          surface = paper,
          onSurface = ink,
          surfaceVariant = fog,
          onSurfaceVariant = inkMuted,
          surfaceTint = paper, // no tinted elevation: panels stay paper
          outline = lineStrong,
          outlineVariant = line,
          // Red means "someone needs help" (SOS, crash) only; ordinary errors are ink + icon + text
          error = ink,
          onError = paper,
          surfaceContainerLowest = paper,
          surfaceContainerLow = paper,
          surfaceContainer = paper,
          surfaceContainerHigh = fog,
          surfaceContainerHighest = fog,
      )
  MaterialTheme(colorScheme = colorScheme, typography = typography, content = content)
}
