package org.owntracks.android.ui.waypoint

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.owntracks.android.R
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

/** Test tags for the waypoint form's fields. */
object WaypointTestTags {
  const val DESCRIPTION = "waypointDescription"
  const val LATITUDE = "waypointLatitude"
  const val LONGITUDE = "waypointLongitude"
  const val RADIUS = "waypointRadius"
}

private const val COORDINATE_CHARACTERS = "-0123456789."

/** Creates or edits a waypoint: a description, a position and a radius. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaypointScreen(
    uiState: WaypointUiState,
    onDescriptionChange: (String) -> Unit,
    onLatitudeChange: (String) -> Unit,
    onLongitudeChange: (String) -> Unit,
    onRadiusChange: (String) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
  var showDeleteDialog by rememberSaveable { mutableStateOf(false) }

  Scaffold(
      modifier = modifier,
      contentWindowInsets = WindowInsets.safeDrawing,
      topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.title_activity_waypoint)) },
            navigationIcon = {
              IconButton(onClick = onNavigateUp) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.navigateUp),
                )
              }
            },
            actions = {
              IconButton(onClick = { showDeleteDialog = true }, enabled = uiState.canDelete) {
                Icon(
                    painterResource(R.drawable.ic_baseline_delete_24),
                    contentDescription = stringResource(R.string.deleteWaypointTitle),
                )
              }
              IconButton(onClick = onSave, enabled = uiState.canSave) {
                Icon(
                    painterResource(R.drawable.ic_baseline_done_24),
                    contentDescription = stringResource(R.string.save),
                )
              }
            },
            colors = ownTracksTopAppBarColors(),
        )
      },
  ) { innerPadding ->
    Column(
        modifier =
            Modifier.fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      WaypointField(
          value = uiState.description,
          onValueChange = onDescriptionChange,
          label = R.string.description,
          enabled = !uiState.isLoading,
          testTag = WaypointTestTags.DESCRIPTION,
          // No suggestions: a waypoint's name is often a place name or a code.
          keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
      )
      WaypointField(
          value = uiState.latitude,
          onValueChange = { onLatitudeChange(it.filter(COORDINATE_CHARACTERS::contains)) },
          label = R.string.latitude,
          enabled = !uiState.isLoading,
          testTag = WaypointTestTags.LATITUDE,
          keyboardOptions =
              KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
          error = R.string.invalidLatitudeError.takeIf { uiState.latitudeInvalid },
      )
      WaypointField(
          value = uiState.longitude,
          onValueChange = { onLongitudeChange(it.filter(COORDINATE_CHARACTERS::contains)) },
          label = R.string.longitude,
          enabled = !uiState.isLoading,
          testTag = WaypointTestTags.LONGITUDE,
          keyboardOptions =
              KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
          error = R.string.invalidLongitudeError.takeIf { uiState.longitudeInvalid },
      )
      WaypointField(
          value = uiState.radius,
          onValueChange = { onRadiusChange(it.filter(Char::isDigit)) },
          label = R.string.radius,
          enabled = !uiState.isLoading,
          testTag = WaypointTestTags.RADIUS,
          keyboardOptions =
              KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
      )
    }
  }

  if (showDeleteDialog) {
    AlertDialog(
        onDismissRequest = { showDeleteDialog = false },
        title = { Text(stringResource(R.string.deleteWaypointTitle)) },
        text = { Text(stringResource(R.string.deleteWaypointConfirmationText)) },
        confirmButton = {
          TextButton(
              onClick = {
                showDeleteDialog = false
                onDelete()
              },
          ) {
            Text(stringResource(R.string.deleteWaypointConfirmationButtonLabel))
          }
        },
        dismissButton = {
          TextButton(onClick = { showDeleteDialog = false }) {
            Text(stringResource(R.string.cancel))
          }
        },
    )
  }
}

@Composable
private fun WaypointField(
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    enabled: Boolean,
    testTag: String,
    keyboardOptions: KeyboardOptions,
    @StringRes error: Int? = null,
) {
  TextField(
      value = value,
      onValueChange = onValueChange,
      modifier = Modifier.fillMaxWidth().testTag(testTag),
      enabled = enabled,
      label = { Text(stringResource(label)) },
      isError = error != null,
      supportingText = error?.let { { Text(stringResource(it)) } },
      singleLine = true,
      keyboardOptions = keyboardOptions,
  )
}

@Preview(name = "New waypoint")
@Composable
private fun WaypointScreenPreview() {
  OwnTracksTheme {
    WaypointScreen(
        uiState =
            WaypointUiState(
                description = "Home",
                latitude = "51.5014",
                longitude = "-0.1419",
                radius = "100",
            ),
        onDescriptionChange = {},
        onLatitudeChange = {},
        onLongitudeChange = {},
        onRadiusChange = {},
        onSave = {},
        onDelete = {},
        onNavigateUp = {},
    )
  }
}

@Preview(name = "Invalid latitude")
@Composable
private fun WaypointScreenInvalidPreview() {
  OwnTracksTheme {
    WaypointScreen(
        uiState =
            WaypointUiState(
                description = "Home",
                latitude = "51.5.1",
                longitude = "-0.1419",
                radius = "100",
                isExistingWaypoint = true,
            ),
        onDescriptionChange = {},
        onLatitudeChange = {},
        onLongitudeChange = {},
        onRadiusChange = {},
        onSave = {},
        onDelete = {},
        onNavigateUp = {},
    )
  }
}
