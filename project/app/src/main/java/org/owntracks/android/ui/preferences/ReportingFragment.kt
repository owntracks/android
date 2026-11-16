package org.owntracks.android.ui.preferences

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import javax.inject.Named
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import timber.log.Timber

@AndroidEntryPoint
class ReportingFragment : AbstractPreferenceFragment() {
  @Inject
  @Named("motionActivityRecognitionAvailable")
  @JvmField
  var motionActivityRecognitionAvailable: Boolean = false

  private val sendMotionActivityPreference: SwitchPreferenceCompat?
    get() = findPreference(Preferences::sendMotionActivity.name)

  // Sending the motion activity is only switched on once the permission it needs is granted
  private val activityRecognitionPermissionRequest =
      registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Timber.d("Activity recognition permission granted: $granted")
        if (granted) {
          sendMotionActivityPreference?.isChecked = true
        }
      }

  override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
    super.onCreatePreferences(savedInstanceState, rootKey)
    setPreferencesFromResource(R.xml.preferences_reporting, rootKey)
    sendMotionActivityPreference?.apply {
      isVisible = motionActivityRecognitionAvailable
      onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, newValue ->
        if (newValue == true && needsActivityRecognitionPermission()) {
          activityRecognitionPermissionRequest.launch(Manifest.permission.ACTIVITY_RECOGNITION)
          false
        } else {
          true
        }
      }
    }
  }

  private fun needsActivityRecognitionPermission(): Boolean =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
          ContextCompat.checkSelfPermission(
              requireContext(),
              Manifest.permission.ACTIVITY_RECOGNITION,
          ) != PackageManager.PERMISSION_GRANTED
}
