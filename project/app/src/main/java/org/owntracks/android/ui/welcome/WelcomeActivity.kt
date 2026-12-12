package org.owntracks.android.ui.welcome

import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.ui.map.MapActivity
import org.owntracks.android.ui.mixins.BackgroundLocationPermissionRequester
import org.owntracks.android.ui.mixins.LocationPermissionRequester
import org.owntracks.android.ui.preferences.PreferencesActivity
import org.owntracks.android.ui.theme.OwnTracksTheme

// An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
// light/dark preference to the configuration that OwnTracksTheme reads.
@AndroidEntryPoint
class WelcomeActivity : AppCompatActivity() {
  @Inject lateinit var preferences: Preferences

  @Inject lateinit var playServicesChecker: PlayServicesChecker

  private val viewModel: WelcomeViewModel by viewModels()

  private val locationPermissionRequester =
      LocationPermissionRequester(
          this,
          { viewModel.onLocationPermissionResult(true) },
          { viewModel.onLocationPermissionResult(false) },
      )

  private val backgroundLocationPermissionRequester =
      BackgroundLocationPermissionRequester(
          this,
          { viewModel.onBackgroundLocationPermissionResult(true) },
          { viewModel.onBackgroundLocationPermissionResult(false) },
      )

  private val notificationPermissionRequest =
      registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onNotificationPermissionResult(it)
      }

  override fun onCreate(savedInstanceState: Bundle?) {
    // Light system bar icons on the welcome screen's blue, whatever the theme.
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
    )
    super.onCreate(savedInstanceState)
    if (preferences.setupCompleted) {
      startActivity(
          Intent(this, MapActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK },
      )
      finish()
      return
    }

    val actions =
        WelcomeActions(
            onNext = viewModel::nextPage,
            onBack = viewModel::previousPage,
            onDone = ::openMap,
            onLearnMore = ::openDocumentation,
            onRequestLocationPermission = {
              locationPermissionRequester.requestLocationPermissions(0, this) {
                shouldShowRequestPermissionRationale(it)
              }
            },
            onRequestBackgroundLocationPermission = {
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                backgroundLocationPermissionRequester.requestLocationPermissions(this) { false }
              }
            },
            onRequestNotificationPermission = {
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionRequest.launch(POST_NOTIFICATIONS)
              }
            },
            onFixPlayServices = {
              playServicesChecker.showResolution(this).also { viewModel.refresh() }
            },
            onOpenPreferences = { startActivity(Intent(this, PreferencesActivity::class.java)) },
        )
    setContent {
      OwnTracksTheme {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        WelcomeScreen(uiState = uiState, actions = actions)
      }
    }
  }

  override fun onResume() {
    super.onResume()
    // The user may have changed a permission or fixed Play Services elsewhere
    viewModel.refresh()
  }

  private fun openMap() {
    startActivity(
        Intent(this, MapActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK
        },
    )
  }

  private fun openDocumentation(): Boolean =
      try {
        startActivity(Intent(Intent.ACTION_VIEW, getString(R.string.documentationUrl).toUri()))
        true
      } catch (_: ActivityNotFoundException) {
        false
      }
}
