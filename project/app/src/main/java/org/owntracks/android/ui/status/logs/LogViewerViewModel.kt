package org.owntracks.android.ui.status.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.owntracks.android.logging.TimberInMemoryLogTree
import org.owntracks.android.preferences.Preferences
import timber.log.Timber

/** What the log viewer shows. */
data class LogViewerUiState(
    val rows: List<LogRow> = emptyList(),
    val filter: LogFilter = LogFilter(),
    val allEntriesHidden: Boolean = false,
)

@HiltViewModel
class LogViewerViewModel @Inject constructor(private val preferences: Preferences) : ViewModel() {
  private val timberInMemoryLogTree =
      Timber.forest().filterIsInstance(TimberInMemoryLogTree::class.java).first()

  private val logLines =
      LogLines(
          TimberInMemoryLogTree.MAX_LOG_ENTRIES,
          LogFilter(
              levels =
                  LogLevel.entries.toSet().let {
                    if (preferences.debugLog) it else it - LogLevel.DEBUG
                  },
          ),
      )

  private val mutableUiState = MutableStateFlow(snapshot())
  val uiState: StateFlow<LogViewerUiState> = mutableUiState.asStateFlow()

  val filter: LogFilter
    get() = logLines.filter

  private var collectorJob: Job? = null

  // Bumped for each log entry added. Publishing from it on the non-immediate main dispatcher
  // conflates a burst, such as the replay of the whole buffer, into one new state.
  private val logsChanged = MutableStateFlow(0L)

  init {
    viewModelScope.launch(Dispatchers.Main) { logsChanged.collect { publish() } }
    restartLogCollector()
  }

  /** (Re)reads the whole log, as the flow replays its buffer to each new collector. */
  private fun restartLogCollector() {
    collectorJob?.cancel()
    logLines.clear()
    publish()
    collectorJob = viewModelScope.launch {
      timberInMemoryLogTree.liveLogs.collect {
        logLines.add(it)
        logsChanged.value++
      }
    }
  }

  private fun snapshot() =
      LogViewerUiState(logLines.rows.toList(), logLines.filter, logLines.allEntriesHidden)

  private fun publish() {
    mutableUiState.value = snapshot()
  }

  fun clearLog() {
    timberInMemoryLogTree.clear()
    restartLogCollector()
  }

  fun isDebugEnabled(): Boolean = preferences.debugLog

  fun setLevelEnabled(level: LogLevel, enabled: Boolean) {
    logLines.filter =
        filter.copy(levels = if (enabled) filter.levels + level else filter.levels - level)
    if (level == LogLevel.DEBUG) {
      preferences.debugLog = enabled
    }
    publish()
  }

  fun setQuery(query: String) {
    logLines.filter = filter.copy(query = query)
    publish()
  }
}
