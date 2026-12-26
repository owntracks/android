package org.owntracks.android.ui.waypoints

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import javax.inject.Named
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.test.SimpleIdlingResource
import org.owntracks.android.test.ThresholdIdlingResourceInterface
import org.owntracks.android.ui.DrawerProvider
import org.owntracks.android.ui.NotificationsStash
import org.owntracks.android.ui.mixins.NotificationsPermissionRequested
import org.owntracks.android.ui.preferences.load.LoadActivity
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.waypoint.WaypointActivity
import org.owntracks.android.ui.waypoint.WaypointViewModel

@AndroidEntryPoint
class WaypointsActivity :
    AppCompatActivity(),
    NotificationsPermissionRequested by NotificationsPermissionRequested.Impl() {

  @Inject lateinit var notificationsStash: NotificationsStash

  @Inject lateinit var drawerProvider: DrawerProvider

  @Inject lateinit var preferences: Preferences

  @Inject
  @Named("outgoingQueueIdlingResource")
  @get:VisibleForTesting
  lateinit var outgoingQueueIdlingResource: ThresholdIdlingResourceInterface

  @Inject
  @Named("publishResponseMessageIdlingResource")
  @get:VisibleForTesting
  lateinit var publishResponseMessageIdlingResource: SimpleIdlingResource

  @Inject
  @Named("waypointsRecyclerViewIdlingResource")
  lateinit var waypointsRecyclerViewIdlingResource: ThresholdIdlingResourceInterface

  private val viewModel: WaypointsViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    postNotificationsPermissionInit(this, preferences, notificationsStash)
    setContent {
      OwnTracksTheme {
        val waypoints by viewModel.waypointsFlow.collectAsStateWithLifecycle()
        // Tests wait on this for the list to show a given number of waypoints
        LaunchedEffect(waypoints) { waypointsRecyclerViewIdlingResource.set(waypoints.size) }
        WaypointsScreen(
            waypoints = waypoints,
            onNavigate = drawerProvider::navigate,
            onAdd = { startActivity(Intent(this, WaypointActivity::class.java)) },
            onImport = { startActivity(Intent(this, LoadActivity::class.java)) },
            onExport = viewModel::exportWaypoints,
            onWaypointClick = {
              startActivity(
                  Intent(this, WaypointActivity::class.java)
                      .putExtra(WaypointViewModel.WAYPOINT_ID, it.id),
              )
            },
        )
      }
    }
  }

  override fun onResume() {
    super.onResume()
    requestNotificationsPermission()
  }
}
