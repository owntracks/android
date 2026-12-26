package org.owntracks.android.ui.map

import android.app.Application
import android.location.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions
import org.owntracks.android.data.repos.LocationRepo
import org.owntracks.android.location.LatLng
import org.owntracks.android.preferences.InMemoryPreferencesStore
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.support.RequirementsChecker
import org.owntracks.android.test.SimpleIdlingResource

@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModelFirstLocationTest {
  private val dispatcher = UnconfinedTestDispatcher()
  private val application: Application = mock {}
  private val requirementsChecker: RequirementsChecker = mock {
    on { hasLocationPermissions() } doReturn true
    on { isLocationServiceEnabled() } doReturn true
  }

  @Before
  fun setUp() {
    Dispatchers.setMain(dispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun createViewModel() =
      MapViewModel(
          contactsRepo = mock {},
          locationProcessor = mock {},
          messageProcessor = mock {},
          geocoderProvider = mock {},
          preferences = Preferences(InMemoryPreferencesStore(), SimpleIdlingResource("mock", true)),
          locationRepo = LocationRepo(),
          waypointsRepo = mock {},
          application = application,
          requirementsChecker = requirementsChecker,
      )

  private fun TestScope.collectMapCenter(viewModel: MapViewModel): List<LatLng> =
      mutableListOf<LatLng>().also { centers ->
        backgroundScope.launch(dispatcher) { viewModel.mapCenter.toList(centers) }
      }

  private fun locationAt(lat: Double, lon: Double): Location = mock {
    on { latitude } doReturn lat
    on { longitude } doReturn lon
  }

  @Test
  fun `waiting for a first location does not request locations while the UI is not collecting`() =
      runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.requestLocationUpdatesForBlueDot()
        viewModel.onMapReady()
        verifyNoInteractions(application)
      }

  @Test
  fun `the map centers on the first location only`() =
      runTest(dispatcher) {
        val viewModel = createViewModel()
        val centers = collectMapCenter(viewModel)
        viewModel.onMapReady()
        viewModel.centerOnFirstLocationIfAwaited(locationAt(51.0, 1.0))
        viewModel.centerOnFirstLocationIfAwaited(locationAt(52.0, 2.0))
        assertEquals(listOf(LatLng(51.0, 1.0)), centers)
      }

  @Test
  fun `the map does not center on the first location once the user has moved it`() =
      runTest(dispatcher) {
        val viewModel = createViewModel()
        val centers = collectMapCenter(viewModel)
        viewModel.onMapReady()
        viewModel.onMapClick()
        viewModel.centerOnFirstLocationIfAwaited(locationAt(51.0, 1.0))
        assertEquals(emptyList<LatLng>(), centers)
      }
}
