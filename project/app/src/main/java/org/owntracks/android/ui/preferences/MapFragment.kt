package org.owntracks.android.ui.preferences

import androidx.compose.runtime.Composable
import dagger.hilt.android.AndroidEntryPoint
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences

@AndroidEntryPoint
class MapFragment : ComposePreferenceFragment(R.string.preferencesMap) {
  @Composable
  override fun ScreenContent() {
    PreferenceColumn {
      SwitchPreference(
          preferences,
          Preferences::showRegionsOnMap,
          R.string.preferencesShowWaypointsOnMap,
          R.string.preferencesShowWaypointsOnMapSummary,
      )
      SwitchPreference(
          preferences,
          Preferences::enableMapRotation,
          R.string.preferencesEnableMapRotation,
          R.string.preferencesEnableMapRotationSummary,
      )
    }
  }
}
