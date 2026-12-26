package org.owntracks.android.ui.preferences.load

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.owntracks.android.R
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

/** Test tags for the configuration import screen. */
object LoadTestTags {
  const val LIST = "loadConfigList"
  const val IMPORT_ERROR = "loadImportError"
  const val APPLY = "loadApply"
  const val CANCEL = "loadCancel"
}

/**
 * Shows a configuration being imported, what it changes, and asks whether to apply it.
 *
 * @param canNavigateUp whether there's a back arrow: only when opened from within the app
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoadScreen(
    status: ImportStatus,
    items: List<ConfigItem>,
    importError: String?,
    canNavigateUp: Boolean,
    snackbarHostState: SnackbarHostState,
    onNavigateUp: () -> Unit,
    onCancel: () -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
  Scaffold(
      modifier = modifier,
      topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.importConfig)) },
            colors = ownTracksTopAppBarColors(),
            navigationIcon = {
              if (canNavigateUp) {
                IconButton(onClick = onNavigateUp) {
                  Icon(
                      Icons.AutoMirrored.Filled.ArrowBack,
                      contentDescription = stringResource(R.string.navigateUp),
                  )
                }
              }
            },
        )
      },
      bottomBar = {
        if (status == ImportStatus.SUCCESS || status == ImportStatus.FAILED) {
          Surface(tonalElevation = 3.dp, shadowElevation = 4.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
              OutlinedButton(onClick = onCancel, modifier = Modifier.testTag(LoadTestTags.CANCEL)) {
                Text(stringResource(R.string.cancel))
              }
              if (status == ImportStatus.SUCCESS) {
                Button(onClick = onApply, modifier = Modifier.testTag(LoadTestTags.APPLY)) {
                  Text(stringResource(R.string.loadActivityApply))
                }
              }
            }
          }
        }
      },
      snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { padding ->
    Box(Modifier.fillMaxSize().padding(padding)) {
      when (status) {
        // Saving shows the spinner too, until we're closed
        ImportStatus.LOADING,
        ImportStatus.SAVED -> CircularProgressIndicator(Modifier.align(Alignment.Center))
        ImportStatus.SUCCESS -> ConfigItemList(items)
        ImportStatus.FAILED ->
            SelectionContainer(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
              Text(
                  stringResource(R.string.errorPreferencesImportFailed, importError.orEmpty()),
                  modifier = Modifier.padding(16.dp).testTag(LoadTestTags.IMPORT_ERROR),
              )
            }
      }
    }
  }
}

@Composable
private fun ConfigItemList(items: List<ConfigItem>) {
  LazyColumn(Modifier.fillMaxSize().testTag(LoadTestTags.LIST)) {
    itemsIndexed(items) { _, item ->
      when (item) {
        is ConfigItem.Header ->
            Text(
                stringResource(item.labelRes),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
            )
        is ConfigItem.KeyValue ->
            TwoLines(
                first = item.labelRes?.let { stringResource(it) } ?: item.key,
                second =
                    if (item.oldValue != null) {
                      "${item.oldValue} → ${item.newValue}"
                    } else {
                      item.newValue
                    },
            )
        is ConfigItem.Waypoint ->
            TwoLines(
                first = item.description,
                second =
                    buildString {
                      append("%.5f, %.5f".format(item.latitude, item.longitude))
                      item.radius?.let { append(" · radius ${it}m") }
                    },
            )
        is ConfigItem.Summary ->
            Text(
                pluralStringResource(
                    R.plurals.loadActivityUnchangedSettingsCount,
                    item.count,
                    item.count,
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
      }
    }
  }
}

@Composable
private fun TwoLines(first: String, second: String) {
  Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
    Text(first, style = MaterialTheme.typography.bodyLarge)
    Text(
        second,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Preview
@Composable
private fun LoadScreenPreview() {
  OwnTracksTheme {
    LoadScreen(
        status = ImportStatus.SUCCESS,
        items =
            listOf(
                ConfigItem.Header(R.string.loadActivitySectionSettings),
                ConfigItem.KeyValue("host", "mqtt.example.com", "old.example.com"),
                ConfigItem.Summary(12),
                ConfigItem.Header(R.string.loadActivitySectionWaypoints),
                ConfigItem.Waypoint("Home", 51.5, -0.1, 100),
            ),
        importError = null,
        canNavigateUp = true,
        snackbarHostState = remember { SnackbarHostState() },
        onNavigateUp = {},
        onCancel = {},
        onApply = {},
    )
  }
}
