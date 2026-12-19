package org.owntracks.android.ui.status

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import java.time.Instant
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.data.EndpointState
import org.owntracks.android.data.EndpointStatus
import org.owntracks.android.support.DateFormatter
import org.owntracks.android.ui.AppNavigationDrawer
import org.owntracks.android.ui.DrawerDestination
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

/** Test tags for the values on the status screen that tests read back. */
object StatusTestTags {
  const val ENDPOINT_STATE = "statusEndpointState"
  const val ENDPOINT_MESSAGE = "statusEndpointMessage"
}

/** Everything the status screen shows. */
data class StatusUiState(
    val endpointStatus: EndpointStatus,
    val queueLength: Int,
    /** When the last location was published, in epoch millis, or null if there hasn't been one. */
    val lastLocationTime: Long?,
    val serviceStarted: Instant?,
    val batteryOptimizationExempt: Boolean,
    @param:StringRes val locationPermissions: Int,
)

/**
 * The status screen: the endpoint's connection state, the outgoing queue, when the app last
 * reported, and the battery and location permissions that affect background running.
 *
 * @param onOpenBatteryOptimizationSettings called once the user confirms the battery optimization
 *   dialog
 * @param onOpenAppSettings called to show the app's system settings, for location permissions
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusScreen(
    uiState: StatusUiState,
    onNavigate: (DrawerDestination) -> Unit,
    onOpenBatteryOptimizationSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onViewLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val drawerState = rememberDrawerState(DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  var showBatteryDialog by rememberSaveable { mutableStateOf(false) }
  var showLocationPermissionsDialog by rememberSaveable { mutableStateOf(false) }

  AppNavigationDrawer(
      drawerState = drawerState,
      current = DrawerDestination.STATUS,
      onNavigate = onNavigate,
  ) {
    Scaffold(
        modifier = modifier,
        topBar = {
          TopAppBar(
              title = { Text(stringResource(R.string.title_activity_status)) },
              navigationIcon = {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                  Icon(
                      Icons.Filled.Menu,
                      contentDescription = stringResource(R.string.navigation_drawer_open),
                  )
                }
              },
              colors = ownTracksTopAppBarColors(),
          )
        },
    ) { padding ->
      StatusContent(
          uiState = uiState,
          onBatteryOptimizationClick = { showBatteryDialog = true },
          onLocationPermissionsClick = {
            if (uiState.locationPermissions == R.string.statusLocationPermissionsFineBackground) {
              onOpenAppSettings()
            } else {
              showLocationPermissionsDialog = true
            }
          },
          onViewLogs = onViewLogs,
          modifier = Modifier.fillMaxSize().padding(padding),
      )
    }
  }

  if (showBatteryDialog) {
    AlertDialog(
        onDismissRequest = { showBatteryDialog = false },
        icon = {
          Icon(painterResource(R.drawable.ic_baseline_battery_charging_full_24), null)
        },
        title = { Text(stringResource(R.string.batteryOptimizationWhitelistDialogTitle)) },
        text = { Text(stringResource(R.string.batteryOptimizationWhitelistDialogMessage)) },
        confirmButton = {
          TextButton(
              onClick = {
                showBatteryDialog = false
                onOpenBatteryOptimizationSettings()
              },
          ) {
            Text(stringResource(R.string.batteryOptimizationWhitelistDialogButtonLabel))
          }
        },
    )
  }

  if (showLocationPermissionsDialog) {
    AlertDialog(
        onDismissRequest = { showLocationPermissionsDialog = false },
        icon = { Icon(painterResource(R.drawable.ic_baseline_my_location_24), null) },
        title = { Text(stringResource(R.string.statusLocationPermissionsPromptTitle)) },
        text = { Text(stringResource(R.string.statusLocationPermissionsPromptText)) },
        confirmButton = {
          TextButton(
              onClick = {
                showLocationPermissionsDialog = false
                onOpenAppSettings()
              },
          ) {
            Text(stringResource(R.string.statusLocationPermissionsPromptPositiveButton))
          }
        },
        dismissButton = {
          TextButton(onClick = { showLocationPermissionsDialog = false }) {
            Text(stringResource(R.string.statusLocationPermissionsPromptNegativeButton))
          }
        },
    )
  }
}

@Composable
private fun StatusContent(
    uiState: StatusUiState,
    onBatteryOptimizationClick: () -> Unit,
    onLocationPermissionsClick: () -> Unit,
    onViewLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val notAvailable = stringResource(R.string.na)
  val endpoint = uiState.endpointStatus
  Column(modifier = modifier.verticalScroll(rememberScrollState())) {
    StatusItem(
        value = endpoint.getLabel(context),
        hint = stringResource(R.string.status_endpoint_state_hint),
        valueTag = StatusTestTags.ENDPOINT_STATE,
    )
    val endpointMessage =
        if (endpoint.error != null) endpoint.getErrorLabel(context) else endpoint.message
    if (endpointMessage != null) {
      StatusItem(
          value = endpointMessage,
          hint = stringResource(R.string.status_endpoint_state_message_hint),
          valueTag = StatusTestTags.ENDPOINT_MESSAGE,
      )
    }
    StatusItem(
        value = uiState.queueLength.toString(),
        hint = stringResource(R.string.status_endpoint_queue_hint),
    )
    StatusItem(
        value = uiState.lastLocationTime?.let(DateFormatter::formatDate) ?: notAvailable,
        hint = stringResource(R.string.status_last_background_update_hint),
    )
    StatusItem(
        value = uiState.serviceStarted?.let(DateFormatter::formatDate) ?: notAvailable,
        hint = stringResource(R.string.status_background_service_started_hint),
    )
    StatusItem(
        value =
            stringResource(
                if (uiState.batteryOptimizationExempt) {
                  R.string.statusBatteryDozeWhiteListEnabled
                } else {
                  R.string.statusBatteryDozeWhiteListDisabled
                },
            ),
        hint = stringResource(R.string.status_battery_optimization_whitelisted_hint),
        onClick = onBatteryOptimizationClick,
    )
    StatusItem(
        value = stringResource(uiState.locationPermissions),
        hint = stringResource(R.string.statusLocationPermissions),
        onClick = onLocationPermissionsClick,
    )
    HorizontalDivider()
    ListItem(
        headlineContent = { Text(stringResource(R.string.viewLogs)) },
        modifier = Modifier.clickable(onClick = onViewLogs),
    )
  }
}

/** A value, with a line underneath saying what it is. */
@Composable
private fun StatusItem(
    value: String,
    hint: String,
    valueTag: String? = null,
    onClick: (() -> Unit)? = null,
) {
  ListItem(
      headlineContent = {
        Text(value, modifier = if (valueTag != null) Modifier.testTag(valueTag) else Modifier)
      },
      supportingContent = { Text(hint) },
      modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
  )
}

@Preview
@Composable
private fun StatusScreenPreview() {
  OwnTracksTheme {
    StatusScreen(
        uiState =
            StatusUiState(
                endpointStatus = EndpointState.ERROR.withMessage("Connection refused"),
                queueLength = 3,
                lastLocationTime = 1_700_000_000_000L,
                serviceStarted = Instant.ofEpochSecond(1_699_990_000L),
                batteryOptimizationExempt = false,
                locationPermissions = R.string.statusLocationPermissionsFineForeground,
            ),
        onNavigate = {},
        onOpenBatteryOptimizationSettings = {},
        onOpenAppSettings = {},
        onViewLogs = {},
    )
  }
}
