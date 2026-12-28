package org.owntracks.android.ui.status

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.owntracks.android.ui.DrawerProvider
import org.owntracks.android.ui.mixins.ServiceStarter
import org.owntracks.android.ui.status.logs.LogViewerActivity
import org.owntracks.android.ui.theme.OwnTracksTheme

// An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
// light/dark preference to the configuration that OwnTracksTheme reads.
@AndroidEntryPoint
class StatusActivity : AppCompatActivity(), ServiceStarter by ServiceStarter.Impl() {
  @Inject lateinit var drawerProvider: DrawerProvider

  val viewModel: StatusViewModel by viewModels()
  private val batteryOptimizationIntents by lazy { BatteryOptimizingIntents(this) }

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    setContent {
      OwnTracksTheme {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        StatusScreen(
            uiState = uiState,
            onNavigate = drawerProvider::navigate,
            onOpenBatteryOptimizationSettings = {
              startActivity(
                  if (uiState.batteryOptimizationExempt) {
                    batteryOptimizationIntents.settingsIntent
                  } else {
                    batteryOptimizationIntents.directPackageIntent
                  },
              )
            },
            onOpenAppSettings = {
              startActivity(
                  Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = "package:$packageName".toUri()
                  },
              )
            },
            onOpenNotificationSettings = {
              startActivity(
                  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                  } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                      data = "package:$packageName".toUri()
                    }
                  },
              )
            },
            onViewLogs = {
              startActivity(
                  Intent(this, LogViewerActivity::class.java)
                      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
              )
            },
        )
      }
    }
    startService(this)
  }

  override fun onResume() {
    super.onResume()
    viewModel.refreshDozeModeWhitelisted()
    viewModel.refreshLocationPermissions()
    viewModel.refreshNotificationsEnabled()
  }
}
