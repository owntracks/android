package org.owntracks.android.ui.waypoint

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock
import org.owntracks.android.data.repos.LocationRepo
import org.owntracks.android.data.waypoints.InMemoryWaypointsRepo
import org.owntracks.android.data.waypoints.WaypointModel
import org.owntracks.android.location.LatLng
import org.owntracks.android.location.geofencing.Latitude
import org.owntracks.android.location.geofencing.Longitude

@OptIn(ExperimentalCoroutinesApi::class)
class WaypointViewModelTest {
  private val testDispatcher = StandardTestDispatcher()
  private val mockContext: Context = mock()
  private val locationRepo =
      LocationRepo().apply { currentBlueDotOnMapLocation = LatLng(1.23, 4.56) }

  private val existingWaypoint =
      WaypointModel(
          id = 42,
          description = "Home",
          geofenceLatitude = Latitude(51.5),
          geofenceLongitude = Longitude(-0.1),
          geofenceRadius = 100,
      )

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun TestScope.repo() = InMemoryWaypointsRepo(this, mockContext, testDispatcher)

  private fun viewModel(repo: InMemoryWaypointsRepo, waypointId: Long? = null) =
      WaypointViewModel(
          repo,
          locationRepo,
          SavedStateHandle(
              waypointId?.let { mapOf(WaypointViewModel.WAYPOINT_ID to it) } ?: emptyMap(),
          ),
      )

  /** Regression test for https://github.com/owntracks/android/issues/2130. */
  @Test
  fun `loading an existing waypoint never exposes the current device location as its coordinates`() =
      runTest(testDispatcher) {
        val repo = repo()
        repo.insert(existingWaypoint)

        val viewModel = viewModel(repo, existingWaypoint.id)

        // Before the load from the repo resolves, the form must be empty and locked, rather than
        // showing (and being able to save) the device's location.
        viewModel.uiState.value.run {
          assertTrue(isLoading)
          assertEquals("", latitude)
          assertEquals("", longitude)
          assertFalse(canSave)
          assertFalse(canDelete)
          assertFalse(latitudeInvalid)
        }

        advanceUntilIdle()

        viewModel.uiState.value.run {
          assertFalse(isLoading)
          assertEquals("Home", description)
          assertEquals("51.5000", latitude)
          assertEquals("-0.1000", longitude)
          assertEquals("100", radius)
          assertTrue(canSave)
          assertTrue(canDelete)
        }
      }

  @Test
  fun `creating a new waypoint shows the current device location immediately`() =
      runTest(testDispatcher) {
        val viewModel = viewModel(repo())

        viewModel.uiState.value.run {
          assertFalse(isLoading)
          assertEquals("1.2300", latitude)
          assertEquals("4.5600", longitude)
          assertEquals("20", radius)
          assertFalse(canDelete)
        }
      }

  @Test
  fun `creating a new waypoint at a given place shows that place, not the device location`() =
      runTest(testDispatcher) {
        val viewModel =
            WaypointViewModel(
                repo(),
                locationRepo,
                SavedStateHandle(
                    mapOf(
                        WaypointViewModel.LATITUDE to 51.123,
                        WaypointViewModel.LONGITUDE to -0.456,
                    ),
                ),
            )

        viewModel.uiState.value.run {
          assertFalse(isLoading)
          assertEquals("51.1230", latitude)
          assertEquals("-0.4560", longitude)
          assertEquals("20", radius)
          assertFalse(canDelete)
        }
      }

  @Test
  fun `given an invalid latitude, when checking, then it is invalid and can't be saved`() =
      runTest(testDispatcher) {
        val viewModel = viewModel(repo())
        viewModel.setDescription("test")
        viewModel.setLatitude("1.2.3")
        assertTrue(viewModel.uiState.value.latitudeInvalid)
        assertFalse(viewModel.uiState.value.canSave)
        viewModel.setLatitude("51.5")
        assertFalse(viewModel.uiState.value.latitudeInvalid)
        assertTrue(viewModel.uiState.value.canSave)
      }

  @Test
  fun `given a blank field, when checking, then it can't be saved`() =
      runTest(testDispatcher) {
        val viewModel = viewModel(repo())
        viewModel.setDescription("test")
        viewModel.setRadius("")
        assertFalse(viewModel.uiState.value.canSave)
      }

  @Test
  fun `given a new waypoint, when saving, then it is stored and then the callback runs`() =
      runTest(testDispatcher) {
        val repo = repo()
        val viewModel = viewModel(repo)
        viewModel.setDescription("Office")
        viewModel.setLatitude("51.123")
        viewModel.setLongitude("-0.456")
        viewModel.setRadius("150")
        var saved = false

        viewModel.save { saved = true }
        advanceUntilIdle()

        assertTrue(saved)
        val stored = repo.getAll().single()
        assertEquals("Office", stored.description)
        assertEquals(51.123, stored.geofenceLatitude.value, 1e-9)
        assertEquals(-0.456, stored.geofenceLongitude.value, 1e-9)
        assertEquals(150, stored.geofenceRadius)
      }

  @Test
  fun `given an invalid form, when saving, then nothing is stored`() =
      runTest(testDispatcher) {
        val repo = repo()
        val viewModel = viewModel(repo)
        viewModel.setDescription("")
        var saved = false

        viewModel.save { saved = true }
        advanceUntilIdle()

        assertFalse(saved)
        assertTrue(repo.getAll().isEmpty())
      }

  @Test
  fun `given an existing waypoint, when deleting, then it is removed and then the callback runs`() =
      runTest(testDispatcher) {
        val repo = repo()
        repo.insert(existingWaypoint)
        val viewModel = viewModel(repo, existingWaypoint.id)
        advanceUntilIdle()
        var deleted = false

        viewModel.delete { deleted = true }
        advanceUntilIdle()

        assertTrue(deleted)
        assertNull(repo.get(existingWaypoint.id))
      }
}
