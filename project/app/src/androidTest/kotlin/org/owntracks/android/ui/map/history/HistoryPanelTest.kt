package org.owntracks.android.ui.map.history

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.owntracks.android.R
import org.owntracks.android.data.history.HistoryPoint
import org.owntracks.android.data.history.RecorderResult
import org.owntracks.android.data.history.Track
import org.owntracks.android.ui.theme.OwnTracksTheme

@RunWith(AndroidJUnit4::class)
class HistoryPanelTest {
  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun panelStaysTheSameHeightWhateverADayHas() {
    val loading = HistoryUiState("owntracks/jane/phone", "Jane", LocalDate.now())
    val loaded = RecorderResult.Success(emptyList())
    fun day(vararg timestamps: Long): HistoryUiState {
      val track = Track.of(timestamps.map { HistoryPoint(it, 1.0, 2.0) })
      return loading.copy(
          track = track,
          recorder = loaded,
          time = timestamps.last(),
          selected = track.points.last(),
      )
    }
    var state by mutableStateOf(loading)
    var address by mutableStateOf<String?>(null)
    composeTestRule.mainClock.autoAdvance = false
    composeTestRule.setContent {
      OwnTracksTheme {
        Box(Modifier.testTag("panel")) { HistoryPanel(state, address, {}, {}, {}, {}, {}) }
      }
    }
    fun height(): Float {
      composeTestRule.mainClock.advanceTimeByFrame()
      return composeTestRule.onNodeWithTag("panel").getUnclippedBoundsInRoot().height.value
    }

    val expected = height()
    state = day(0, 1200)
    assertEquals("with a stop", expected, height(), 1f)
    address = "1 High Street, ".repeat(10)
    assertEquals("with an address", expected, height(), 1f)
    address = null
    state = day(0)
    assertEquals("with a single point", expected, height(), 1f)
    state = loading.copy(recorder = loaded)
    assertEquals("with nothing", expected, height(), 1f)
    state = loading.copy(recorder = RecorderResult.Unavailable)
    assertEquals("with nothing and no recorder", expected, height(), 1f)
  }

  @Test
  fun previousDayStaysPutWhenGoingThroughTheDays() {
    val today = LocalDate.now()
    var state by mutableStateOf(HistoryUiState("owntracks/jane/phone", "Jane", today))
    composeTestRule.mainClock.autoAdvance = false
    composeTestRule.setContent {
      OwnTracksTheme { HistoryPanel(state, null, {}, {}, {}, {}, {}) }
    }
    val description =
        InstrumentationRegistry.getInstrumentation()
            .targetContext
            .getString(R.string.historyPreviousDay)
    val positions =
        (0L..2L).map {
          state = state.copy(date = today.minusDays(it))
          composeTestRule.mainClock.advanceTimeByFrame()
          composeTestRule
              .onNodeWithContentDescription(description)
              .getUnclippedBoundsInRoot()
              .left
              .value
        }
    assertEquals("yesterday", positions[0], positions[1], 1f)
    assertEquals("the day before", positions[0], positions[2], 1f)
  }
}
