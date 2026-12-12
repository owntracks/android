package org.owntracks.android.ui.waypoint

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import org.owntracks.android.ui.theme.OwnTracksTheme

/**
 * Creates a waypoint, or edits the one whose id is in the [WaypointViewModel.WAYPOINT_ID] extra.
 *
 * An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
 * light/dark preference to the configuration that OwnTracksTheme reads.
 */
@AndroidEntryPoint
class WaypointActivity : AppCompatActivity() {
  private val viewModel: WaypointViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    setContent {
      OwnTracksTheme {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        WaypointScreen(
            uiState = uiState,
            onDescriptionChange = viewModel::setDescription,
            onLatitudeChange = viewModel::setLatitude,
            onLongitudeChange = viewModel::setLongitude,
            onRadiusChange = viewModel::setRadius,
            // Finish once the change is stored, so the list behind shows it.
            onSave = { viewModel.save(::finish) },
            onDelete = { viewModel.delete(::finish) },
            onNavigateUp = ::finish,
        )
      }
    }
  }
}
