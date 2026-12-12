package org.owntracks.android.ui.waypoint

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.owntracks.android.R
import org.owntracks.android.ui.theme.OwnTracksTheme

@SmallTest
@RunWith(AndroidJUnit4::class)
class WaypointScreenTests {
  @get:Rule val composeRule = createComposeRule()

  private fun string(id: Int) =
      InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

  private val existing =
      WaypointUiState(
          description = "Home",
          latitude = "51.5000",
          longitude = "-0.1000",
          radius = "100",
          isExistingWaypoint = true,
      )

  private var deleted = false

  /** Shows the screen with its fields wired to [state], as the view model does. */
  private fun setContent(initial: WaypointUiState): () -> WaypointUiState {
    var state by mutableStateOf(initial)
    composeRule.setContent {
      OwnTracksTheme {
        WaypointScreen(
            uiState = state,
            onDescriptionChange = { state = state.copy(description = it) },
            onLatitudeChange = { state = state.copy(latitude = it) },
            onLongitudeChange = { state = state.copy(longitude = it) },
            onRadiusChange = { state = state.copy(radius = it) },
            onSave = {},
            onDelete = { deleted = true },
            onNavigateUp = {},
        )
      }
    }
    return { state }
  }

  @Test
  fun given_an_existing_waypoint_when_confirming_delete_then_it_is_deleted() {
    setContent(existing)
    composeRule.onNodeWithContentDescription(string(R.string.deleteWaypointTitle)).performClick()
    composeRule
        .onNodeWithText(string(R.string.deleteWaypointConfirmationButtonLabel))
        .performClick()
    assertTrue(deleted)
  }

  @Test
  fun given_an_existing_waypoint_when_cancelling_delete_then_it_is_kept() {
    setContent(existing)
    composeRule.onNodeWithContentDescription(string(R.string.deleteWaypointTitle)).performClick()
    composeRule.onNodeWithText(string(R.string.cancel)).performClick()
    assertFalse(deleted)
  }

  @Test
  fun given_a_new_waypoint_when_shown_then_it_cannot_be_deleted() {
    setContent(existing.copy(isExistingWaypoint = false))
    composeRule
        .onNodeWithContentDescription(string(R.string.deleteWaypointTitle))
        .assertIsNotEnabled()
  }

  @Test
  fun given_a_coordinate_when_typing_letters_then_only_coordinate_characters_are_kept() {
    val state = setContent(existing)
    composeRule.onNodeWithTag(WaypointTestTags.LATITUDE).performTextReplacement("-51.5abc")
    composeRule.onNodeWithTag(WaypointTestTags.RADIUS).performTextReplacement("20.5m")
    assertEquals("-51.5", state().latitude)
    assertEquals("205", state().radius)
  }

  @Test
  fun given_a_loading_waypoint_when_shown_then_nothing_can_be_edited_or_saved() {
    setContent(WaypointUiState(isLoading = true, isExistingWaypoint = true))
    composeRule.onNodeWithTag(WaypointTestTags.LATITUDE).assertIsNotEnabled()
    composeRule.onNodeWithContentDescription(string(R.string.save)).assertIsNotEnabled()
    composeRule
        .onNodeWithContentDescription(string(R.string.deleteWaypointTitle))
        .assertIsNotEnabled()
  }

  @Test
  fun given_an_invalid_latitude_when_shown_then_the_error_is_shown() {
    setContent(existing.copy(latitude = "1.2.3"))
    composeRule.onNodeWithText(string(R.string.invalidLatitudeError)).assertIsDisplayed()
  }
}
