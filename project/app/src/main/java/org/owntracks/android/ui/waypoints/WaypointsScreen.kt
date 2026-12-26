package org.owntracks.android.ui.waypoints

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import java.time.Instant
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.data.waypoints.WaypointModel
import org.owntracks.android.location.geofencing.Geofence
import org.owntracks.android.support.relativeTimeSpanString
import org.owntracks.android.ui.AppNavigationDrawer
import org.owntracks.android.ui.DrawerDestination
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

/** Test tags for the waypoints list. */
object WaypointsTestTags {
  const val LIST = "waypointsList"

  /** Each row is tagged with this followed by its index in the list. */
  const val ROW_PREFIX = "waypointRow_"
  const val TITLE = "waypointTitle"
}

/**
 * The waypoints list, with actions to add, import and export waypoints.
 *
 * @param onImport called to import waypoints from a file
 * @param onExport called to send the waypoints to the endpoint
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaypointsScreen(
    waypoints: List<WaypointModel>,
    onNavigate: (DrawerDestination) -> Unit,
    onAdd: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onWaypointClick: (WaypointModel) -> Unit,
    modifier: Modifier = Modifier,
) {
  val drawerState = rememberDrawerState(DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  var menuExpanded by remember { mutableStateOf(false) }

  AppNavigationDrawer(
      drawerState = drawerState,
      current = DrawerDestination.WAYPOINTS,
      onNavigate = onNavigate,
  ) {
    Scaffold(
        modifier = modifier,
        topBar = {
          TopAppBar(
              title = { Text(stringResource(R.string.title_activity_waypoints)) },
              navigationIcon = {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                  Icon(
                      Icons.Filled.Menu,
                      contentDescription = stringResource(R.string.navigation_drawer_open),
                  )
                }
              },
              actions = {
                IconButton(onClick = onAdd) {
                  Icon(
                      painterResource(R.drawable.ic_baseline_add_24),
                      contentDescription = stringResource(R.string.addWaypoint),
                  )
                }
                Box {
                  IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.logViewerMoreOptions),
                    )
                  }
                  DropdownMenu(
                      expanded = menuExpanded,
                      onDismissRequest = { menuExpanded = false },
                  ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.waypointsImport)) },
                        onClick = {
                          menuExpanded = false
                          onImport()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.exportWaypointsToEndpoint)) },
                        onClick = {
                          menuExpanded = false
                          onExport()
                        },
                    )
                  }
                }
              },
              colors = ownTracksTopAppBarColors(),
          )
        },
    ) { padding ->
      if (waypoints.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
          Text(stringResource(R.string.waypointListPlaceholder))
        }
      } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag(WaypointsTestTags.LIST),
            contentPadding = padding,
        ) {
          itemsIndexed(waypoints, key = { _, it -> it.tst }) { index, waypoint ->
            WaypointRow(
                waypoint = waypoint,
                onClick = { onWaypointClick(waypoint) },
                modifier = Modifier.testTag(WaypointsTestTags.ROW_PREFIX + index),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun WaypointRow(
    waypoint: WaypointModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
  ListItem(
      headlineContent = {
        Text(
            waypoint.description,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag(WaypointsTestTags.TITLE),
        )
      },
      supportingContent = { Text(stringResource(transitionLabel(waypoint.lastTransition))) },
      trailingContent =
          waypoint.lastTriggered?.let {
            { Text(relativeTimeSpanString(it), style = MaterialTheme.typography.labelSmall) }
          },
      modifier = modifier.clickable(onClick = onClick),
  )
}

private fun transitionLabel(transition: Int): Int =
    when (transition) {
      Geofence.GEOFENCE_TRANSITION_ENTER -> R.string.waypoint_region_inside
      Geofence.GEOFENCE_TRANSITION_EXIT -> R.string.waypoint_region_outside
      else -> R.string.waypoint_region_unknown
    }

@Preview
@Composable
private fun WaypointsScreenPreview() {
  OwnTracksTheme {
    WaypointsScreen(
        waypoints =
            listOf(
                WaypointModel(
                    description = "Home",
                    lastTransition = Geofence.GEOFENCE_TRANSITION_ENTER,
                    lastTriggered = Instant.now(),
                    tst = Instant.ofEpochSecond(1),
                ),
                WaypointModel(description = "Work", tst = Instant.ofEpochSecond(2)),
            ),
        onNavigate = {},
        onAdd = {},
        onImport = {},
        onExport = {},
        onWaypointClick = {},
    )
  }
}
