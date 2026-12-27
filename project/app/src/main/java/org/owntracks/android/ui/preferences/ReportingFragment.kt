package org.owntracks.android.ui.preferences

import androidx.compose.runtime.Composable
import dagger.hilt.android.AndroidEntryPoint
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences

@AndroidEntryPoint
class ReportingFragment : ComposePreferenceFragment(R.string.preferencesReporting) {
  @Composable
  override fun ScreenContent() {
    PreferenceColumn {
      SwitchPreference(
          preferences,
          Preferences::extendedData,
          R.string.preferencesPubExtendedData,
          R.string.preferencesPubExtendedDataSummary,
      )
      SwitchPreference(
          preferences,
          Preferences::publishLocationOnConnect,
          R.string.preferencesRepublishOnReconnect,
          R.string.preferencesRepublishOnReconnectSummary,
      )
    }
  }
}
