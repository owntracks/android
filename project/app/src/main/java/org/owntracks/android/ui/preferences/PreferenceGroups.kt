package org.owntracks.android.ui.preferences

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.Preferences.Companion.EXPERIMENTAL_FEATURES
import org.owntracks.android.support.RequirementsChecker
import timber.log.Timber

@Composable
fun MapPreferences(preferences: Preferences, modifier: Modifier = Modifier) {
  PreferenceColumn(modifier) {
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

/**
 * What to send, and when.
 *
 * @param motionActivityRecognitionAvailable whether the device can tell how it's moving
 */
@Composable
fun ReportingPreferences(
    preferences: Preferences,
    motionActivityRecognitionAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
  PreferenceColumn(modifier) {
    SwitchPreference(
        preferences,
        Preferences::extendedData,
        R.string.preferencesPubExtendedData,
        R.string.preferencesPubExtendedDataSummary,
    )
    if (motionActivityRecognitionAvailable) SendMotionActivityPreference(preferences)
    SwitchPreference(
        preferences,
        Preferences::publishLocationOnConnect,
        R.string.preferencesRepublishOnReconnect,
        R.string.preferencesRepublishOnReconnectSummary,
    )
  }
}

/** Sending the motion activity is only switched on once the permission it needs is granted. */
@Composable
private fun SendMotionActivityPreference(preferences: Preferences) {
  val context = LocalContext.current
  val sendMotionActivity by rememberPreference(preferences, Preferences::sendMotionActivity)
  val permissionRequest =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Timber.d("Activity recognition permission granted: $granted")
        if (granted) preferences.sendMotionActivity = true
      }
  SwitchPreference(
      title = stringResource(R.string.preferencesSendMotionActivity),
      summary = stringResource(R.string.preferencesSendMotionActivitySummary),
      checked = sendMotionActivity,
      onCheckedChange = { on ->
        if (
            on &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACTIVITY_RECOGNITION,
                ) != PackageManager.PERMISSION_GRANTED
        ) {
          permissionRequest.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        } else {
          preferences.sendMotionActivity = on
        }
      },
  )
}

/**
 * Which notifications to show. They can only be chosen while the app may show notifications; until
 * then, a row leads to the app's notification settings.
 */
@Composable
fun NotificationPreferences(
    preferences: Preferences,
    requirementsChecker: RequirementsChecker,
    modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var allowed by rememberSaveable {
    mutableStateOf(requirementsChecker.hasNotificationPermissions())
  }
  // They may have been allowed in the settings this leads to
  LifecycleResumeEffect(Unit) {
    allowed = requirementsChecker.hasNotificationPermissions()
    onPauseOrDispose {}
  }
  PreferenceColumn(modifier) {
    if (!allowed) {
      Preference(
          title = stringResource(R.string.preferencesNotificationPermissionRequest),
          summary = stringResource(R.string.preferencesNotificationPermissionRequestSummary),
          icon = painterResource(R.drawable.ic_baseline_warning_24),
          onClick = { context.startActivity(notificationSettingsIntent(context)) },
      )
    }
    PreferenceCategory(R.string.preferencesCategoryNotificationOngoing)
    SwitchPreference(
        preferences,
        Preferences::notificationLocation,
        R.string.preferencesNotificationLocation,
        R.string.preferencesNotificationLocationSummary,
        enabled = allowed,
    )
    PreferenceCategory(R.string.preferencesCategoryNotificationBackground)
    SwitchPreference(
        preferences,
        Preferences::notificationEvents,
        R.string.preferencesNotificationEvents,
        R.string.preferencesNotificationEventsSummary,
        enabled = allowed,
    )
    PreferenceCategory(R.string.preferencesCategoryNotificationErrors)
    SwitchPreference(
        preferences,
        Preferences::notificationGeocoderErrors,
        R.string.preferencesNotificationGeocoderErrors,
        R.string.preferencesNotificationGeocoderErrorsSummary,
        enabled = allowed,
    )
  }
}

/** The app's own notification settings, or before Android 8, its app info. */
private fun notificationSettingsIntent(context: Context): Intent =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
          .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
      Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = "package:${context.packageName}".toUri()
      }
    }

/** What other apps on the device, and the endpoint, may do to the app. */
@Composable
fun RemoteControlPreferences(preferences: Preferences, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val allowIntentControl by rememberPreference(preferences, Preferences::allowIntentControl)
  val intentAuthKey by rememberPreference(preferences, Preferences::intentAuthKey)
  val allowConfiguration by
      rememberPreference(preferences, Preferences::allowConfigurationByURIAndConfigFile)
  var confirmingConfiguration by rememberSaveable { mutableStateOf(false) }
  PreferenceColumn(modifier) {
    PreferenceCategory(R.string.preferencesCategoryRemoteControlDevice)
    SwitchPreference(
        preferences,
        Preferences::allowIntentControl,
        R.string.preferencesAllowIntentControl,
        R.string.preferencesAllowIntentControlSummary,
    )
    Preference(
        title = stringResource(R.string.preferencesIntentAuthKey),
        summary = intentAuthKey,
        enabled = allowIntentControl,
        onClick = {
          (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(
              ClipData.newPlainText("intentAuthKey", intentAuthKey),
          )
          // From Android 13, the system says itself that something was copied
          if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, R.string.intentAuthKeyCopied, Toast.LENGTH_SHORT).show()
          }
        },
    )
    SwitchPreference(
        title = stringResource(R.string.preferencesAllowConfigurationByURIAndConfigFile),
        summary = stringResource(R.string.preferencesAllowConfigurationByURIAndConfigFileSummary),
        checked = allowConfiguration,
        onCheckedChange = { on ->
          // Turning it on lets other apps change the configuration, so it's confirmed first
          if (on) confirmingConfiguration = true
          else preferences.allowConfigurationByURIAndConfigFile = false
        },
    )
    PreferenceCategory(R.string.preferencesCategoryRemoteControlEndpoint)
    SwitchPreference(
        preferences,
        Preferences::cmd,
        R.string.preferencesRemoteCommand,
        R.string.preferencesRemoteCommandSummary,
    )
    SwitchPreference(
        preferences,
        Preferences::remoteConfiguration,
        R.string.preferencesRemoteConfiguration,
        R.string.preferencesRemoteConfigurationSummary,
    )
  }
  if (confirmingConfiguration) {
    AlertDialog(
        onDismissRequest = { confirmingConfiguration = false },
        icon = { Icon(painterResource(R.drawable.ic_baseline_warning_24), null) },
        title = {
          Text(stringResource(R.string.preferencesAllowConfigurationByURIAndConfigFileWarningTitle))
        },
        text = {
          Text(
              stringResource(
                  R.string.preferencesAllowConfigurationByURIAndConfigFileWarningMessage,
              ),
          )
        },
        confirmButton = {
          TextButton(
              onClick = {
                confirmingConfiguration = false
                preferences.allowConfigurationByURIAndConfigFile = true
              },
          ) {
            Text(stringResource(R.string.enable))
          }
        },
        dismissButton = {
          TextButton(onClick = { confirmingConfiguration = false }) {
            Text(stringResource(R.string.cancel))
          }
        },
    )
  }
}

@Composable
fun ExperimentalPreferences(preferences: Preferences, modifier: Modifier = Modifier) {
  val enabled by rememberPreference(preferences, Preferences::experimentalFeatures)
  PreferenceColumn(modifier) {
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
