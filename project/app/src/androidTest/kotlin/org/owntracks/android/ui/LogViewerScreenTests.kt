package org.owntracks.android.ui

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.owntracks.android.R
import org.owntracks.android.logging.LogEntry
import org.owntracks.android.ui.status.logs.LogFilter
import org.owntracks.android.ui.status.logs.LogLevel
import org.owntracks.android.ui.status.logs.LogRow
import org.owntracks.android.ui.status.logs.LogViewerScreen
import org.owntracks.android.ui.status.logs.LogViewerUiState
import org.owntracks.android.ui.theme.OwnTracksTheme

@SmallTest
@RunWith(AndroidJUnit4::class)
class LogViewerScreenTests {
  @get:Rule val composeRule = createComposeRule()

  private fun string(id: Int) =
      InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

  private val rows =
      listOf(
          LogRow(0, LogEntry(Log.INFO, "MessageProcessor", "Connected to broker", "main", Date(0))),
          LogRow(1, LogEntry(Log.ERROR, "BackgroundService", "Could not publish", "main", Date(1))),
      )

  private var levelChange: Pair<LogLevel, Boolean>? = null
  private var cleared = false

  private fun setContent(uiState: LogViewerUiState) = setContent { uiState }

  private fun setContent(uiState: () -> LogViewerUiState) {
    composeRule.setContent {
      OwnTracksTheme {
        LogViewerScreen(
            uiState = uiState(),
            onNavigateUp = {},
            onQueryChange = {},
            onLevelEnabledChange = { level, enabled -> levelChange = level to enabled },
            onClearLog = { cleared = true },
            onShare = {},
        )
      }
    }
  }

  @Test
  fun given_rows_when_shown_then_each_message_is_displayed() {
    setContent(LogViewerUiState(rows = rows))
    composeRule.onNodeWithText("Connected to broker", substring = true).assertIsDisplayed()
    composeRule.onNodeWithText("Could not publish", substring = true).assertIsDisplayed()
  }

  @Test
  fun given_all_entries_hidden_when_shown_then_the_no_matches_message_is_displayed() {
    setContent(LogViewerUiState(filter = LogFilter(query = "nothing"), allEntriesHidden = true))
    composeRule.onNodeWithText(string(R.string.logViewerNoMatches)).assertIsDisplayed()
  }

  @Test
  fun given_a_shown_level_when_tapping_its_chip_then_it_is_disabled() {
    setContent(LogViewerUiState(rows = rows))
    composeRule.onNodeWithText(string(R.string.logViewerLevelInfo)).performClick()
    assertEquals(LogLevel.INFO to false, levelChange)
  }

  @Test
  fun given_a_hidden_level_when_tapping_its_chip_then_it_is_enabled() {
    setContent(LogViewerUiState(rows = rows, filter = LogFilter(levels = setOf(LogLevel.ERROR))))
    composeRule.onNodeWithText(string(R.string.logViewerLevelDebug)).performClick()
    assertEquals(LogLevel.DEBUG to true, levelChange)
  }

  @Test
  fun given_the_search_action_when_typing_then_the_query_changes() {
    var uiState by mutableStateOf(LogViewerUiState(rows = rows))
    composeRule.setContent {
      OwnTracksTheme {
        LogViewerScreen(
            uiState = uiState,
            onNavigateUp = {},
            onQueryChange = { uiState = uiState.copy(filter = uiState.filter.copy(query = it)) },
            onLevelEnabledChange = { _, _ -> },
            onClearLog = {},
            onShare = {},
        )
      }
    }
    composeRule.onNodeWithContentDescription(string(R.string.logViewerSearch)).performClick()
    composeRule.onNodeWithText(string(R.string.logViewerSearch)).performTextInput("mqtt")
    composeRule.waitForIdle()
    assertEquals("mqtt", uiState.filter.query)
  }

  private fun numberedRows(count: Int) =
      List(count) { LogRow(it.toLong(), LogEntry(Log.INFO, "Tag", "entry $it end", "main")) }

  private fun row(n: Int) = composeRule.onNodeWithText("entry $n end", substring = true)

  private fun scrollBackWithMouseWheel() =
      composeRule.onNode(hasScrollToIndexAction()).performMouseInput {
        moveTo(center)
        scroll(-2000f)
      }

  @Test
  fun given_the_list_is_at_the_bottom_when_an_entry_arrives_then_it_is_shown() {
    var uiState by mutableStateOf(LogViewerUiState(rows = numberedRows(100)))
    setContent { uiState }
    row(99).assertIsDisplayed()
    uiState = LogViewerUiState(rows = numberedRows(101))
    row(100).assertIsDisplayed()
  }

  @Test
  fun given_the_list_is_scrolled_back_with_a_mouse_wheel_when_an_entry_arrives_then_it_stays_put() {
    var uiState by mutableStateOf(LogViewerUiState(rows = numberedRows(100)))
    setContent { uiState }
    scrollBackWithMouseWheel()
    uiState = LogViewerUiState(rows = numberedRows(101))
    row(100).assertDoesNotExist()
  }

  @Test
  fun given_the_list_is_scrolled_back_when_jumping_to_latest_then_the_latest_entry_is_shown() {
    var uiState by mutableStateOf(LogViewerUiState(rows = numberedRows(100)))
    setContent { uiState }
    scrollBackWithMouseWheel()
    composeRule
        .onNodeWithContentDescription(string(R.string.logViewerJumpToLatestDescription))
        .performClick()
    row(99).assertIsDisplayed()
  }

  @Test
  fun given_the_clear_menu_item_when_confirming_then_the_log_is_cleared() {
    setContent(LogViewerUiState(rows = rows))
    composeRule.onNodeWithContentDescription(string(R.string.logViewerMoreOptions)).performClick()
    composeRule.onNodeWithText(string(R.string.clear_log)).performClick()
    composeRule.onNodeWithText(string(R.string.logViewerClearTitle)).assertIsDisplayed()
    composeRule.onNodeWithText(string(R.string.clear_log)).performClick()
    assertTrue(cleared)
  }
}
