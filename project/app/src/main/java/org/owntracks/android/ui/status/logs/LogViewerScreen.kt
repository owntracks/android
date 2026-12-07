package org.owntracks.android.ui.status.logs

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Date
import org.owntracks.android.R
import org.owntracks.android.logging.LogEntry
import org.owntracks.android.ui.theme.OwnTracksTheme

/** Colours for each log level's tag. */
data class LogPalette(
    val default: Color,
    val debug: Color,
    val info: Color,
    val warning: Color,
    val error: Color,
) {
  fun forPriority(priority: Int): Color =
      when (priority) {
        Log.DEBUG -> debug
        Log.ERROR -> error
        Log.INFO -> info
        Log.WARN -> warning
        else -> default
      }
}

@Composable
private fun rememberLogPalette(): LogPalette {
  val default = MaterialTheme.colorScheme.primary
  val debug = colorResource(R.color.log_debug_tag_color)
  val info = colorResource(R.color.log_info_tag_color)
  val warning = colorResource(R.color.log_warning_tag_color)
  val error = colorResource(R.color.log_error_tag_color)
  return remember(default, debug, info, warning, error) {
    LogPalette(default, debug, info, warning, error)
  }
}

private val levelLabels =
    mapOf(
        LogLevel.ERROR to R.string.logViewerLevelError,
        LogLevel.WARNING to R.string.logViewerLevelWarning,
        LogLevel.INFO to R.string.logViewerLevelInfo,
        LogLevel.DEBUG to R.string.logViewerLevelDebug,
    )

/** The log viewer screen. Stateless apart from UI-only state (search box, scroll, dialogs). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogViewerScreen(
    uiState: LogViewerUiState,
    onNavigateUp: () -> Unit,
    onQueryChange: (String) -> Unit,
    onLevelEnabledChange: (LogLevel, Boolean) -> Unit,
    onClearLog: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val listState = rememberLazyListState()
  // Whether the list keeps up with new entries. Scrolling back stops it; reaching the bottom, or
  // jumping to latest, restarts it.
  var following by rememberSaveable { mutableStateOf(true) }
  var searching by rememberSaveable { mutableStateOf(uiState.filter.query.isNotEmpty()) }
  var showClearDialog by rememberSaveable { mutableStateOf(false) }

  // Drags, flings and mouse wheels all reach the list through nested scroll, while the list's own
  // scrollToItem doesn't. A positive y is a scroll back towards the oldest entry.
  val stopFollowingOnScrollBack =
      remember(listState) {
        object : NestedScrollConnection {
          override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (available.y > 0 && listState.canScrollBackward) following = false
            return Offset.Zero
          }
        }
      }
  LaunchedEffect(listState) {
    snapshotFlow { listState.canScrollForward }.collect { if (!it) following = true }
  }
  // Keyed on the size and last row rather than the rows, which would be compared in full each time.
  LaunchedEffect(uiState.rows.size, uiState.rows.lastOrNull()?.id, following) {
    if (following) listState.scrollToLatest(uiState.rows.size)
  }

  fun jumpToLatest() {
    following = true
  }

  fun closeSearch() {
    searching = false
    onQueryChange("")
    jumpToLatest()
  }

  BackHandler(enabled = searching) { closeSearch() }

  Scaffold(
      modifier = modifier,
      contentWindowInsets = WindowInsets.safeDrawing,
      topBar = {
        LogViewerTopBar(
            searching = searching,
            query = uiState.filter.query,
            onSearch = { searching = true },
            onCloseSearch = ::closeSearch,
            onQueryChange = {
              onQueryChange(it)
              jumpToLatest()
            },
            onNavigateUp = onNavigateUp,
            onClear = { showClearDialog = true },
        )
      },
      floatingActionButton = {
        Column(horizontalAlignment = Alignment.End) {
          AnimatedVisibility(
              visible = listState.canScrollForward,
              enter = fadeIn(),
              exit = fadeOut(),
          ) {
            SmallFloatingActionButton(
                onClick = ::jumpToLatest,
                modifier = Modifier.padding(end = 8.dp, bottom = 8.dp),
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
              Icon(
                  painterResource(R.drawable.ic_baseline_arrow_downward_24),
                  contentDescription = stringResource(R.string.logViewerJumpToLatestDescription),
              )
            }
          }
          ExtendedFloatingActionButton(
              onClick = onShare,
              icon = { Icon(painterResource(R.drawable.ic_baseline_share_24), null) },
              text = { Text(stringResource(R.string.shareLogs)) },
          )
        }
      },
  ) { innerPadding ->
    Column(Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding())) {
      LevelChips(
          levels = uiState.filter.levels,
          onLevelEnabledChange = { level, enabled ->
            onLevelEnabledChange(level, enabled)
            jumpToLatest()
          },
      )
      Box(Modifier.fillMaxSize().nestedScroll(stopFollowingOnScrollBack)) {
        LogList(
            rows = uiState.rows,
            listState = listState,
            // Room for the share button below the last entry, as well as the navigation bar.
            contentPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding() + 80.dp),
        )
        if (uiState.allEntriesHidden) {
          Text(
              stringResource(R.string.logViewerNoMatches),
              modifier = Modifier.align(Alignment.Center).padding(16.dp),
          )
        }
      }
    }
  }

  if (showClearDialog) {
    AlertDialog(
        onDismissRequest = { showClearDialog = false },
        title = { Text(stringResource(R.string.logViewerClearTitle)) },
        text = { Text(stringResource(R.string.logViewerClearMessage)) },
        confirmButton = {
          TextButton(
              onClick = {
                showClearDialog = false
                onClearLog()
                jumpToLatest()
              }
          ) {
            Text(stringResource(R.string.clear_log))
          }
        },
        dismissButton = {
          TextButton(onClick = { showClearDialog = false }) {
            Text(stringResource(R.string.cancel))
          }
        },
    )
  }
}

/** Scrolls to the end of the last row, even when that row is taller than the list. */
private suspend fun LazyListState.scrollToLatest(rowCount: Int) {
  if (rowCount > 0) scrollToItem(rowCount - 1, scrollOffset = Int.MAX_VALUE)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogViewerTopBar(
    searching: Boolean,
    query: String,
    onSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onQueryChange: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onClear: () -> Unit,
) {
  var menuExpanded by remember { mutableStateOf(false) }
  TopAppBar(
      title = {
        if (searching) {
          SearchField(query, onQueryChange)
        } else {
          Text(stringResource(R.string.logViewerActivityTitle))
        }
      },
      navigationIcon = {
        IconButton(onClick = onNavigateUp) {
          Icon(
              Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.logViewerNavigateUp),
          )
        }
      },
      actions = {
        if (searching) {
          IconButton(onClick = onCloseSearch) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.logViewerCloseSearch),
            )
          }
        } else {
          IconButton(onClick = onSearch) {
            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.logViewerSearch))
          }
        }
        Box {
          IconButton(onClick = { menuExpanded = true }) {
            Icon(
                Icons.Filled.MoreVert,
                contentDescription = stringResource(R.string.logViewerMoreOptions),
            )
          }
          DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.clear_log)) },
                onClick = {
                  menuExpanded = false
                  onClear()
                },
            )
          }
        }
      },
      colors =
          TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.primary,
              titleContentColor = MaterialTheme.colorScheme.onPrimary,
              navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
              actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
          ),
  )
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
  val focusRequester = remember { FocusRequester() }
  val focusManager = LocalFocusManager.current
  val onPrimary = MaterialTheme.colorScheme.onPrimary
  LaunchedEffect(Unit) { focusRequester.requestFocus() }
  TextField(
      value = query,
      onValueChange = onQueryChange,
      modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
      placeholder = { Text(stringResource(R.string.logViewerSearch)) },
      singleLine = true,
      keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
      keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
      colors =
          TextFieldDefaults.colors(
              focusedContainerColor = Color.Transparent,
              unfocusedContainerColor = Color.Transparent,
              focusedIndicatorColor = Color.Transparent,
              unfocusedIndicatorColor = Color.Transparent,
              focusedTextColor = onPrimary,
              unfocusedTextColor = onPrimary,
              cursorColor = onPrimary,
              focusedPlaceholderColor = onPrimary.copy(alpha = 0.7f),
              unfocusedPlaceholderColor = onPrimary.copy(alpha = 0.7f),
          ),
  )
}

@Composable
private fun LevelChips(levels: Set<LogLevel>, onLevelEnabledChange: (LogLevel, Boolean) -> Unit) {
  Row(
      modifier =
          Modifier.fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    LogLevel.entries.forEach { level ->
      val selected = level in levels
      FilterChip(
          selected = selected,
          onClick = { onLevelEnabledChange(level, !selected) },
          label = { Text(stringResource(levelLabels.getValue(level))) },
          leadingIcon =
              if (selected) {
                { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
              } else {
                null
              },
      )
    }
  }
}

@Composable
private fun LogList(rows: List<LogRow>, listState: LazyListState, contentPadding: PaddingValues) {
  val palette = rememberLogPalette()
  LazyColumn(
      state = listState,
      contentPadding = contentPadding,
      modifier = Modifier.fillMaxSize(),
  ) {
    itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
      LogRowItem(row.entry, palette)
      if (index < rows.lastIndex) HorizontalDivider()
    }
  }
}

private val stackFrameRegex = Regex("^at${Typography.nbsp}")

@Composable
private fun LogRowItem(entry: LogEntry, palette: LogPalette) {
  val tagColor = palette.forPriority(entry.priority)
  val lines = remember(entry, tagColor) { entry.toDisplayLines(tagColor) }
  val style =
      MaterialTheme.typography.bodySmall.copy(
          fontFamily = FontFamily.Monospace,
          fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurface,
      )
  SelectionContainer {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)) {
      lines.forEach { (text, isStackFrame) ->
        Text(
            text,
            style = style,
            modifier = if (isStackFrame) Modifier.padding(start = 16.dp) else Modifier,
        )
      }
    }
  }
}

/**
 * Splits [LogEntry.toString] into lines, with the priority and tag in bold and [tagColor], and
 * whether each line is a stack frame (to be indented).
 */
private fun LogEntry.toDisplayLines(tagColor: Color): List<Pair<AnnotatedString, Boolean>> {
  val text = toString()
  val (tagStart, tagEnd) = sliceLength()
  var lineStart = 0
  return text.split('\n').map { line ->
    val start = lineStart
    lineStart += line.length + 1
    val annotated = buildAnnotatedString {
      val boldStart = (tagStart - start).coerceIn(0, line.length)
      val boldEnd = (tagEnd - start).coerceIn(0, line.length)
      append(line.substring(0, boldStart))
      withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = tagColor)) {
        append(line.substring(boldStart, boldEnd))
      }
      append(line.substring(boldEnd))
    }
    annotated to stackFrameRegex.containsMatchIn(line)
  }
}

private val previewEntries =
    listOf(
        LogEntry(Log.INFO, "MessageProcessor", "Connected to broker", "main", Date(0)),
        LogEntry(
            Log.DEBUG,
            "LocationProcessor",
            "Received location fix, accuracy 12m",
            "main",
            Date(1_000),
        ),
        LogEntry(
            Log.WARN,
            "MQTTMessageProcessorEndpoint",
            "Keepalive timed out, reconnecting",
            "mqtt",
            Date(2_000),
        ),
        LogEntry(
            Log.ERROR,
            "BackgroundService",
            "Could not publish\n\tat org.owntracks.android.Foo.bar(Foo.kt:12)\n\tat org.owntracks.android.Baz.qux(Baz.kt:34)",
            "main",
            Date(3_000),
        ),
    )

@Preview(name = "Light", showBackground = true)
@Preview(
    name = "Dark",
    showBackground = true,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LogViewerScreenPreview() {
  OwnTracksTheme {
    LogViewerScreen(
        uiState =
            LogViewerUiState(
                rows = previewEntries.mapIndexed { i, e -> LogRow(i.toLong(), e) },
                filter = LogFilter(),
            ),
        onNavigateUp = {},
        onQueryChange = {},
        onLevelEnabledChange = { _, _ -> },
        onClearLog = {},
        onShare = {},
    )
  }
}

@Preview(name = "No matches", showBackground = true)
@Composable
private fun LogViewerScreenNoMatchesPreview() {
  OwnTracksTheme {
    LogViewerScreen(
        uiState =
            LogViewerUiState(
                filter = LogFilter(levels = setOf(LogLevel.ERROR), query = "nothing"),
                allEntriesHidden = true,
            ),
        onNavigateUp = {},
        onQueryChange = {},
        onLevelEnabledChange = { _, _ -> },
        onClearLog = {},
        onShare = {},
    )
  }
}
