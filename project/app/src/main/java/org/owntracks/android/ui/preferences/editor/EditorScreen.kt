package org.owntracks.android.ui.preferences.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.owntracks.android.R
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

/** Test tags for the configuration editor. */
object EditorTestTags {
  const val EFFECTIVE_CONFIGURATION = "effectiveConfiguration"
  const val KEY = "editorKey"
  const val VALUE = "editorValue"
}

/**
 * Shows the effective configuration as JSON, with ways to export it, import one, or set a value.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    configuration: String,
    preferenceKeys: List<String>,
    snackbarHostState: SnackbarHostState,
    onNavigateUp: () -> Unit,
    onExport: () -> Unit,
    onImportFile: () -> Unit,
    onSetValue: (key: String, value: String) -> Unit,
    modifier: Modifier = Modifier,
) {
  var menuExpanded by remember { mutableStateOf(false) }
  var editing by rememberSaveable { mutableStateOf(false) }

  Scaffold(
      modifier = modifier,
      topBar = {
        TopAppBar(
            title = {
              Text(
                  stringResource(R.string.configurationManagement),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
              )
            },
            colors = ownTracksTopAppBarColors(),
            navigationIcon = {
              IconButton(onClick = onNavigateUp) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.navigateUp),
                )
              }
            },
            actions = {
              Box {
                IconButton(onClick = { menuExpanded = true }) {
                  Icon(
                      Icons.Filled.MoreVert,
                      contentDescription = stringResource(R.string.logViewerMoreOptions),
                  )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                  DropdownMenuItem(
                      text = { Text(stringResource(R.string.exportConfiguration)) },
                      onClick = {
                        menuExpanded = false
                        onExport()
                      },
                  )
                  DropdownMenuItem(
                      text = { Text(stringResource(R.string.importConfig)) },
                      onClick = {
                        menuExpanded = false
                        onImportFile()
                      },
                  )
                  DropdownMenuItem(
                      text = { Text(stringResource(R.string.preferencesEditor)) },
                      onClick = {
                        menuExpanded = false
                        editing = true
                      },
                  )
                }
              }
            },
        )
      },
      snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { padding ->
    SelectionContainer(
        Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
    ) {
      Text(
          configuration,
          fontFamily = FontFamily.Monospace,
          modifier = Modifier.padding(16.dp).testTag(EditorTestTags.EFFECTIVE_CONFIGURATION),
      )
    }
  }

  if (editing) {
    SetValueDialog(
        preferenceKeys = preferenceKeys,
        onSetValue = { key, value ->
          editing = false
          onSetValue(key, value)
        },
        onDismiss = { editing = false },
    )
  }
}

/** Asks for a preference key, suggesting ones that start with what's typed, and a value for it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetValueDialog(
    preferenceKeys: List<String>,
    onSetValue: (key: String, value: String) -> Unit,
    onDismiss: () -> Unit,
) {
  var key by rememberSaveable { mutableStateOf("") }
  var value by rememberSaveable { mutableStateOf("") }
  var suggesting by remember { mutableStateOf(false) }
  val suggestions =
      if (key.isEmpty() || key in preferenceKeys) {
        emptyList()
      } else {
        preferenceKeys.filter { it.startsWith(key, ignoreCase = true) }
      }
  val plainText =
      KeyboardOptions(
          capitalization = KeyboardCapitalization.None,
          autoCorrectEnabled = false,
          keyboardType = KeyboardType.Uri,
      )

  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text(stringResource(R.string.preferencesEditor)) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
          Text(stringResource(R.string.preferencesEditorDescription))
          ExposedDropdownMenuBox(
              expanded = suggesting && suggestions.isNotEmpty(),
              onExpandedChange = { suggesting = it },
          ) {
            OutlinedTextField(
                value = key,
                onValueChange = {
                  key = it
                  suggesting = true
                },
                label = { Text(stringResource(R.string.preferencesEditorKey)) },
                singleLine = true,
                keyboardOptions = plainText,
                modifier =
                    Modifier.fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                        .testTag(EditorTestTags.KEY),
            )
            ExposedDropdownMenu(
                expanded = suggesting && suggestions.isNotEmpty(),
                onDismissRequest = { suggesting = false },
            ) {
              suggestions.forEach { suggestion ->
                DropdownMenuItem(
                    text = { Text(suggestion) },
                    onClick = {
                      key = suggestion
                      suggesting = false
                    },
                )
              }
            }
          }
          OutlinedTextField(
              value = value,
              onValueChange = { value = it },
              label = { Text(stringResource(R.string.preferencesEditorValue)) },
              singleLine = true,
              keyboardOptions = plainText,
              modifier = Modifier.fillMaxWidth().testTag(EditorTestTags.VALUE),
          )
        }
      },
      confirmButton = {
        TextButton(onClick = { onSetValue(key, value) }) { Text(stringResource(R.string.accept)) }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

@Preview
@Composable
private fun EditorScreenPreview() {
  OwnTracksTheme {
    EditorScreen(
        configuration = "{\n  \"_type\": \"configuration\",\n  \"mode\": 0\n}",
        preferenceKeys = listOf("mode", "host"),
        snackbarHostState = remember { SnackbarHostState() },
        onNavigateUp = {},
        onExport = {},
        onImportFile = {},
        onSetValue = { _, _ -> },
    )
  }
}
