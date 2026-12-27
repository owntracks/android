package org.owntracks.android.ui.preferences

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import dagger.hilt.android.AndroidEntryPoint
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.Preferences.Companion.EXPERIMENTAL_FEATURES

@AndroidEntryPoint
class ExperimentalFragment : ComposePreferenceFragment(R.string.preferencesExperimental) {
  @Composable
  override fun ScreenContent() {
    val enabled by rememberPreference(preferences, Preferences::experimentalFeatures)
    PreferenceColumn {
      EXPERIMENTAL_FEATURES.forEach { feature ->
        SwitchPreference(
            title = feature,
            checked = feature in enabled,
            onCheckedChange = { on ->
              preferences.experimentalFeatures = if (on) enabled + feature else enabled - feature
            },
        )
      }
    }
  }
}
