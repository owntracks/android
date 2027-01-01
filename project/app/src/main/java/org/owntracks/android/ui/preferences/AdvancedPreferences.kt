package org.owntracks.android.ui.preferences

import android.content.Intent
import android.os.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ReverseGeocodeProvider
import org.owntracks.android.support.RequirementsChecker

@Composable
fun AdvancedPreferences(
    preferences: Preferences,
    requirementsChecker: RequirementsChecker,
    modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val geocoder by rememberPreference(preferences, Preferences::reverseGeocodeProvider)
  val encryptionKey by rememberPreference(preferences, Preferences::encryptionKey)
  val opencageApiKey by rememberPreference(preferences, Preferences::opencageApiKey)
  var confirmingOpenCage by rememberSaveable { mutableStateOf(false) }
  var hasBackgroundLocation by rememberSaveable {
    mutableStateOf(requirementsChecker.hasBackgroundLocationPermission())
  }
  LifecycleResumeEffect(Unit) {
    hasBackgroundLocation = requirementsChecker.hasBackgroundLocationPermission()
    onPauseOrDispose {}
  }
  PreferenceColumn(modifier) {
    PreferenceCategory(R.string.preferencesCategoryAdvancedLocator)
    IntPreference(
        preferences,
        Preferences::ignoreInaccurateLocations,
        R.string.preferencesIgnoreInaccurateLocations,
        summary = R.string.preferencesIgnoreInaccurateLocationsSummary,
        dialogMessage = R.string.preferencesIgnoreInaccurateLocationsDialog,
    )
    IntPreference(
        preferences,
        Preferences::locatorDisplacement,
        R.string.preferencesLocatorDisplacement,
        summary = R.string.preferencesLocatorDisplacementSummary,
        dialogMessage = R.string.preferencesLocatorDisplacementDialog,
    )
    IntPreference(
        preferences,
        Preferences::locatorInterval,
        R.string.preferencesLocatorInterval,
        summary = R.string.preferencesLocatorIntervalSummary,
        dialogMessage = R.string.preferencesLocatorIntervalDialog,
    )
    IntPreference(
        preferences,
        Preferences::moveModeLocatorInterval,
        R.string.preferencesMoveModeLocatorInterval,
        summary = R.string.preferencesMoveModeLocatorIntervalSummary,
        dialogMessage = R.string.preferencesMoveModeLocatorIntervalDialog,
    )
    SwitchPreference(
        preferences,
        Preferences::pegLocatorFastestIntervalToInterval,
        R.string.preferencesPegLocatorFastestIntervalToInterval,
        R.string.preferencesPegLocatorFastestIntervalToIntervalSummary,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
      SwitchPreference(
          preferences,
          Preferences::useGNSSInSignificantMonitoringMode,
          R.string.preferencesUseGNSSInSignificantMonitoringMode,
          R.string.preferencesUseGNSSInSignificantMonitoringModeSummary,
      )
    }

    PreferenceCategory(R.string.preferencesCategoryAdvancedEncryption)
    TextPreference(
        title = stringResource(R.string.preferencesEncryptionKey),
        value = encryptionKey,
        onValueChange = { preferences.encryptionKey = it },
        summary = stringResource(R.string.preferencesEncryptionKeySummary),
        dialogMessage = stringResource(R.string.preferencesEncryptionKeyDialogMessage),
        maxLength = 32,
    )

    PreferenceCategory(R.string.preferencesCategoryAdvancedMisc)
    SwitchPreference(
        preferences,
        Preferences::autostartOnBoot,
        R.string.preferencesAutostart,
        R.string.preferencesAutostartSummary,
    )
    if (!hasBackgroundLocation) {
      Preference(
          title = null,
          summary = stringResource(R.string.preferencesAdvancedAutostartWarning),
          icon = painterResource(R.drawable.ic_outline_info_24),
          onClick = null,
      )
    }
    ListPreference<ReverseGeocodeProvider>(
        preferences,
        Preferences::reverseGeocodeProvider,
        R.string.preferencesReverseGeocodeProvider,
        stringArrayResource(R.array.geocoders).toList(),
        onSelect = { provider ->
          // OpenCage is sent every location, so that's agreed to first
          if (provider == ReverseGeocodeProvider.OpenCage) confirmingOpenCage = true
          else preferences.reverseGeocodeProvider = provider
        },
    )
    if (geocoder == ReverseGeocodeProvider.OpenCage) {
      val privacyPolicy = stringResource(R.string.opencagePrivacyPolicyUrl)
      Preference(
          title = null,
          summary = stringResource(R.string.preferencesAdvancedOpencagePrivacy),
          icon = painterResource(R.drawable.baseline_privacy_tip_24),
          onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, privacyPolicy.toUri())) },
      )
      TextPreference(
          title = stringResource(R.string.preferencesOpencageGeocoderApiKey),
          value = opencageApiKey,
          onValueChange = { preferences.opencageApiKey = it },
          summary = stringResource(R.string.preferencesOpencageGeocoderApiKeySummary),
          dialogMessage = stringResource(R.string.preferencesOpencageGeocoderApiKeyDialog),
      )
    }
  }
  if (confirmingOpenCage) {
    AlertDialog(
        onDismissRequest = { confirmingOpenCage = false },
        title = { Text(stringResource(R.string.preferencesAdvancedOpencagePrivacyDialogTitle)) },
        text = {
          Text(htmlStringResource(R.string.preferencesAdvancedOpencagePrivacyDialogMessage))
        },
        confirmButton = {
          TextButton(
              onClick = {
                confirmingOpenCage = false
                preferences.reverseGeocodeProvider = ReverseGeocodeProvider.OpenCage
              },
          ) {
            Text(stringResource(R.string.preferencesAdvancedOpencagePrivacyDialogAccept))
          }
        },
        dismissButton = {
          TextButton(onClick = { confirmingOpenCage = false }) {
            Text(stringResource(R.string.preferencesAdvancedOpencagePrivacyDialogCancel))
          }
        },
    )
  }
}
