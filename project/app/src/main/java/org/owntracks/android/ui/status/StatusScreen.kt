package org.owntracks.android.ui.status

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.time.Instant
import kotlinx.coroutines.delay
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
  const val QUEUE_LENGTH = "statusQueueLength"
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
    val notificationsEnabled: Boolean,
)

/**
 * The status screen: the endpoint's connection state, the outgoing queue, when the app last
 * reported, and the battery and location permissions that affect background running.
 *
 * @param onOpenBatteryOptimizationSettings called once the user confirms the battery optimization
 *   dialog
 * @param onOpenAppSettings called to show the app's system settings, for location permissions
 * @param onOpenNotificationSettings called to show the app's notification settings
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusScreen(
    uiState: StatusUiState,
    onNavigate: (DrawerDestination) -> Unit,
    onOpenBatteryOptimizationSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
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
          onNotificationsClick = onOpenNotificationSettings,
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
    onNotificationsClick: () -> Unit,
    onViewLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val now by
      produceState(System.currentTimeMillis()) {
        while (true) {
          delay(30_000)
          value = System.currentTimeMillis()
        }
      }
  Column(
      modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    ConnectionCard(uiState.endpointStatus, uiState.queueLength)

    SectionTitle(R.string.preferencesReporting)
    Card(Modifier.fillMaxWidth()) {
      TimeRow(
          icon = rememberVectorPainter(Icons.AutoMirrored.Filled.Send),
          label = R.string.status_last_background_update_hint,
          time = uiState.lastLocationTime,
          now = now,
      )
      HorizontalDivider()
      TimeRow(
          icon = painterResource(R.drawable.ic_baseline_power_settings_new_24),
          label = R.string.status_background_service_started_hint,
          time = uiState.serviceStarted?.toEpochMilli(),
          now = now,
      )
    }

    SectionTitle(R.string.statusSectionPermissions)
    Card(Modifier.fillMaxWidth()) {
      HealthRow(
          health = if (uiState.batteryOptimizationExempt) Health.GOOD else Health.WARNING,
          label = R.string.status_battery_optimization_whitelisted_hint,
          value =
              if (uiState.batteryOptimizationExempt) {
                R.string.statusBatteryDozeWhiteListEnabled
              } else {
                R.string.statusBatteryDozeWhiteListDisabled
              },
          onClick = onBatteryOptimizationClick,
      )
      HorizontalDivider()
      HealthRow(
          health = locationPermissionsHealth(uiState.locationPermissions),
          label = R.string.statusLocationPermissions,
          value = uiState.locationPermissions,
          onClick = onLocationPermissionsClick,
      )
      HorizontalDivider()
      HealthRow(
          health = if (uiState.notificationsEnabled) Health.GOOD else Health.WARNING,
          label = R.string.welcome_notification_permission_title,
          value =
              if (uiState.notificationsEnabled) {
                R.string.statusBatteryDozeWhiteListEnabled
              } else {
                R.string.statusBatteryDozeWhiteListDisabled
              },
          onClick = onNotificationsClick,
      )
    }

    Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
      ListItem(
          headlineContent = { Text(stringResource(R.string.viewLogs)) },
          leadingContent = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
          trailingContent = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
          },
          colors = ListItemDefaults.colors(containerColor = Color.Transparent),
          modifier = Modifier.clickable(onClick = onViewLogs),
      )
    }
  }
}

/** The endpoint's state, with what it last said, tinted by how well it's going. */
@Composable
private fun ConnectionCard(endpoint: EndpointStatus, queueLength: Int) {
  val context = LocalContext.current
  val colors = MaterialTheme.colorScheme
  val (container, content) =
      when (endpoint.state) {
        EndpointState.CONNECTED -> colors.primaryContainer to colors.onPrimaryContainer
        EndpointState.CONNECTING,
        EndpointState.INITIAL -> colors.secondaryContainer to colors.onSecondaryContainer
        EndpointState.ERROR,
        EndpointState.ERROR_CONFIGURATION -> colors.errorContainer to colors.onErrorContainer
        EndpointState.IDLE,
        EndpointState.DISCONNECTED -> colors.surfaceContainerHighest to colors.onSurface
      }
  val message = if (endpoint.error != null) endpoint.getErrorLabel(context) else endpoint.message
  Card(
      modifier = Modifier.fillMaxWidth(),
      colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
  ) {
    Row(
        modifier = Modifier.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Box(
          modifier = Modifier.size(48.dp).clip(CircleShape).background(content.copy(alpha = 0.12f)),
          contentAlignment = Alignment.Center,
      ) {
        when (endpoint.state) {
          EndpointState.CONNECTED -> Icon(Icons.Filled.CheckCircle, contentDescription = null)
          EndpointState.CONNECTING,
          EndpointState.INITIAL -> Icon(Icons.Filled.Refresh, contentDescription = null)
          EndpointState.ERROR ->
              Icon(
                  painterResource(R.drawable.ic_baseline_sync_problem_24),
                  contentDescription = null,
              )
          EndpointState.ERROR_CONFIGURATION ->
              Icon(Icons.Filled.Settings, contentDescription = null)
          EndpointState.IDLE,
          EndpointState.DISCONNECTED -> Icon(Icons.Filled.Info, contentDescription = null)
        }
      }
      Column(Modifier.weight(1f)) {
        Text(
            stringResource(R.string.status_endpoint_state_hint),
            style = MaterialTheme.typography.labelMedium,
        )
        Text(
            endpoint.getLabel(context),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.testTag(StatusTestTags.ENDPOINT_STATE),
        )
        if (message != null) {
          Text(
              message,
              style = MaterialTheme.typography.bodyMedium,
              modifier = Modifier.testTag(StatusTestTags.ENDPOINT_MESSAGE),
          )
        }
      }
    }
    HorizontalDivider(color = content.copy(alpha = 0.12f))
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
          stringResource(R.string.status_endpoint_queue_hint),
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.weight(1f),
      )
      Text(
          queueLength.toString(),
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.testTag(StatusTestTags.QUEUE_LENGTH),
      )
    }
  }
}

@Composable
private fun SectionTitle(@StringRes title: Int) {
  Text(
      stringResource(title),
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.primary,
      modifier = Modifier.padding(start = 16.dp, top = 8.dp),
  )
}

/** When something happened: how long ago, and underneath, the time itself. */
@Composable
private fun TimeRow(
    icon: Painter,
    @StringRes label: Int,
    time: Long?,
    now: Long,
) {
  ListItem(
      overlineContent = { Text(stringResource(label)) },
      headlineContent = {
        Text(
            if (time == null) {
              stringResource(R.string.na)
            } else {
              val ago = now - time
              if (ago < DateUtils.MINUTE_IN_MILLIS) {
                stringResource(R.string.statusJustNow)
              } else {
                DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS)
                    .toString()
              }
            },
        )
      },
      supportingContent = time?.let { { Text(DateFormatter.formatDate(it)) } },
      leadingContent = { Icon(icon, contentDescription = null) },
      colors = ListItemDefaults.colors(containerColor = Color.Transparent),
  )
}

/** How well something that affects running in the background is set up. */
private enum class Health {
  GOOD,
  WARNING,
  BAD,
  UNKNOWN,
}

private fun locationPermissionsHealth(@StringRes permissions: Int): Health =
    when (permissions) {
      R.string.statusLocationPermissionsFineBackground,
      R.string.statusLocationPermissionsCoarseBackground -> Health.GOOD
      R.string.statusLocationPermissionsFineForeground,
      R.string.statusLocationPermissionsCoarseForeground -> Health.WARNING
      R.string.statusLocationPermissionsNone -> Health.BAD
      else -> Health.UNKNOWN
    }

/** A setting that affects running in the background, marked by how well it's set up. */
@Composable
private fun HealthRow(
    health: Health,
    @StringRes label: Int,
    @StringRes value: Int,
    onClick: () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  ListItem(
      overlineContent = { Text(stringResource(label)) },
      headlineContent = { Text(stringResource(value)) },
      leadingContent = {
        when (health) {
          Health.GOOD -> Icon(Icons.Filled.CheckCircle, null, tint = colors.primary)
          Health.WARNING -> Icon(Icons.Filled.Warning, null, tint = colors.tertiary)
          Health.BAD -> Icon(Icons.Filled.Warning, null, tint = colors.error)
          Health.UNKNOWN -> Icon(Icons.Filled.Info, null, tint = colors.onSurfaceVariant)
        }
      },
      trailingContent = {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
      },
      colors = ListItemDefaults.colors(containerColor = Color.Transparent),
      modifier = Modifier.clickable(onClick = onClick),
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
                notificationsEnabled = false,
            ),
        onNavigate = {},
        onOpenBatteryOptimizationSettings = {},
        onOpenAppSettings = {},
        onOpenNotificationSettings = {},
        onViewLogs = {},
    )
  }
}
