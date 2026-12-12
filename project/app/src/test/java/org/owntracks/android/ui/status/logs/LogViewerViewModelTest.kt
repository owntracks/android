package org.owntracks.android.ui.status.logs

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.owntracks.android.logging.LogEntry
import org.owntracks.android.logging.TimberInMemoryLogTree
import org.owntracks.android.preferences.InMemoryPreferencesStore
import org.owntracks.android.preferences.Preferences
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
internal class LogViewerViewModelTest {
  private val preferences = Preferences(InMemoryPreferencesStore(), mock())
  private val logFlow = MutableSharedFlow<LogEntry>(replay = TimberInMemoryLogTree.MAX_LOG_ENTRIES)

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    Timber.plant(
        mock<TimberInMemoryLogTree> {
          on { liveLogs } doReturn logFlow
          on { clear() } doAnswer { logFlow.resetReplayCache() }
        },
    )
  }

  @After
  fun tearDown() {
    Timber.uprootAll()
    Dispatchers.resetMain()
  }

  private fun entry(priority: Int, message: String) = LogEntry(priority, "tag", message, "main")

  private fun LogViewerViewModel.shownMessages() = uiState.value.rows.map { it.entry.message }

  @Test
  fun `given debug logging is off, when creating the view model, then debug is not a shown level`() {
    preferences.debugLog = false
    assertEquals(
        setOf(LogLevel.ERROR, LogLevel.WARNING, LogLevel.INFO),
        LogViewerViewModel(preferences).filter.levels,
    )
  }

  @Test
  fun `given debug logging is on, when creating the view model, then every level is shown`() {
    preferences.debugLog = true
    assertEquals(LogLevel.entries.toSet(), LogViewerViewModel(preferences).filter.levels)
  }

  @Test
  fun `given the debug level, when changing it, then the debug preference follows`() {
    val viewModel = LogViewerViewModel(preferences)
    viewModel.setLevelEnabled(LogLevel.DEBUG, true)
    assertTrue(preferences.debugLog)
    viewModel.setLevelEnabled(LogLevel.DEBUG, false)
    assertFalse(preferences.debugLog)
  }

  @Test
  fun `given another level, when disabling it, then the debug preference is unchanged`() {
    preferences.debugLog = true
    val viewModel = LogViewerViewModel(preferences)
    viewModel.setLevelEnabled(LogLevel.INFO, false)
    assertTrue(preferences.debugLog)
    assertFalse(LogLevel.INFO in viewModel.filter.levels)
  }

  @Test
  fun `given a filter, when setting the query, then the levels are kept`() {
    val viewModel = LogViewerViewModel(preferences)
    val levels = viewModel.filter.levels
    viewModel.setQuery("mqtt")
    assertEquals(LogFilter(levels, "mqtt"), viewModel.filter)
  }

  @Test
  fun `given logged entries, when creating the view model, then the shown ones are rows`() {
    preferences.debugLog = false
    logFlow.tryEmit(entry(Log.INFO, "before"))
    val viewModel = LogViewerViewModel(preferences)
    logFlow.tryEmit(entry(Log.DEBUG, "hidden debug"))
    logFlow.tryEmit(entry(Log.ERROR, "after"))
    assertEquals(listOf("before", "after"), viewModel.shownMessages())
  }

  @Test
  fun `given rows, when a filter hides them all, then all entries are hidden`() {
    logFlow.tryEmit(entry(Log.INFO, "connected"))
    val viewModel = LogViewerViewModel(preferences)
    viewModel.setQuery("nothing matches")
    assertEquals(emptyList<String>(), viewModel.shownMessages())
    assertTrue(viewModel.uiState.value.allEntriesHidden)
    assertEquals("nothing matches", viewModel.uiState.value.filter.query)
  }

  @Test
  fun `given rows, when clearing the log, then only later entries are shown`() {
    logFlow.tryEmit(entry(Log.INFO, "old"))
    val viewModel = LogViewerViewModel(preferences)
    viewModel.clearLog()
    assertEquals(emptyList<String>(), viewModel.shownMessages())
    logFlow.tryEmit(entry(Log.INFO, "new"))
    assertEquals(listOf("new"), viewModel.shownMessages())
  }

  @Test
  fun `given a buffer of entries, when the view model replays it, then it publishes one state`() =
      runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        repeat(3) { logFlow.tryEmit(entry(Log.INFO, "entry $it")) }
        val viewModel = LogViewerViewModel(preferences)
        val states = mutableListOf<LogViewerUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
          viewModel.uiState.toList(states)
        }
        advanceUntilIdle()
        assertEquals(listOf(0, 3), states.map { it.rows.size })
      }
}
