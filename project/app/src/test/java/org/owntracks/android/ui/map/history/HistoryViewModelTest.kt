package org.owntracks.android.ui.map.history

import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.owntracks.android.data.history.FakeHistoryDao
import org.owntracks.android.data.history.HistoryEntity
import org.owntracks.android.data.history.HistoryRepo
import org.owntracks.android.data.history.RecorderClient
import org.owntracks.android.data.history.RecorderResult
import org.owntracks.android.geocoding.GeocoderProvider
import org.owntracks.android.model.Contact

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
  private val dispatcher = UnconfinedTestDispatcher()
  private val dao = FakeHistoryDao()
  private val recorder = mock<RecorderClient>()
  private val geocoder = mock<GeocoderProvider>()
  private val today = LocalDate.now()
  private val morning = today.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()

  @Before fun setUp() = Dispatchers.setMain(dispatcher)

  @After fun tearDown() = Dispatchers.resetMain()

  private suspend fun store(tst: Long, latitude: Double = 1.0) =
      dao.insert(HistoryEntity(TOPIC, tst, latitude, 2.0, 5, 0, null))

  private suspend fun TestScope.viewModel(): HistoryViewModel {
    whenever(recorder.getLocations(any(), any(), any())).thenReturn(RecorderResult.Unavailable)
    whenever(geocoder.resolve(any())).thenReturn("1 High Street")
    val repo =
        HistoryRepo(
            dao,
            recorder,
            mock { on { historyRetentionDays } doReturn 30 },
            backgroundScope,
        )
    return HistoryViewModel(repo, geocoder, dispatcher).also {
      backgroundScope.launch(dispatcher) { it.uiState.collect {} }
    }
  }

  @Test
  fun `opens on today, at the latest point, and keeps up with new ones`() =
      runTest(dispatcher) {
        store(morning + 10)
        val viewModel = viewModel()
        assertNull(viewModel.uiState.value)
        viewModel.open(Contact(TOPIC))
        assertEquals(today, viewModel.uiState.value!!.date)
        assertEquals(morning + 10, viewModel.uiState.value!!.selected!!.timestamp)
        store(morning + 20)
        assertEquals(morning + 20, viewModel.uiState.value!!.selected!!.timestamp)
        viewModel.selectTime(morning + 15)
        assertEquals(morning + 15, viewModel.uiState.value!!.time)
        store(morning + 30)
        assertEquals(morning + 10, viewModel.uiState.value!!.selected!!.timestamp)
        viewModel.close()
        assertNull(viewModel.uiState.value)
      }

  @Test
  fun `shows only the chosen day, and never one that hasn't come yet`() =
      runTest(dispatcher) {
        store(morning - 10)
        store(morning + 10)
        val viewModel = viewModel()
        viewModel.open(Contact(TOPIC))
        viewModel.showDate(today.minusDays(1))
        assertEquals(
            listOf(morning - 10),
            viewModel.uiState.value!!.track.points.map { it.timestamp },
        )
        viewModel.showDate(today.plusDays(1))
        assertEquals(today, viewModel.uiState.value!!.date)
      }

  @Test
  fun `picking a stop goes to its start and looks up its address, until the slider moves`() =
      runTest(dispatcher) {
        store(morning)
        store(morning + 1200)
        store(morning + 1500, latitude = 1.1)
        val viewModel = viewModel()
        viewModel.open(Contact(TOPIC))
        val stop = viewModel.uiState.value!!.track.stops.single()
        viewModel.selectStop(stop)
        assertEquals("1 High Street", viewModel.stopAddress.value)
        assertEquals(stop, viewModel.uiState.value!!.selectedStop)
        viewModel.selectTime(morning + 1500)
        assertNull(viewModel.stopAddress.value)
        assertNull(viewModel.uiState.value!!.selectedStop)
      }

  @Test
  fun `a day is as long as its clock changes make it`() {
    val zone = TimeZone.getDefault()
    TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"))
    try {
      runTest(dispatcher) {
        val viewModel = viewModel()
        viewModel.open(Contact(TOPIC))
        for ((date, hours) in listOf("2025-03-30" to 23, "2025-10-26" to 25)) {
          viewModel.showDate(LocalDate.parse(date))
          val from = LocalDate.parse(date).atStartOfDay(ZoneId.of("Europe/Paris")).toEpochSecond()
          verify(recorder).getLocations(TOPIC, from, from + hours * 3600)
        }
      }
    } finally {
      TimeZone.setDefault(zone)
    }
  }

  @Test
  fun `the track is followed again when there's another day to see`() =
      runTest(dispatcher) {
        val viewModel = viewModel()
        viewModel.open(Contact(TOPIC))
        viewModel.isFollowingTrack = false
        viewModel.showDate(today.minusDays(1))
        assertTrue(viewModel.isFollowingTrack)
      }

  @Test
  fun `retrying asks the recorder again`() =
      runTest(dispatcher) {
        val viewModel = viewModel()
        viewModel.open(Contact(TOPIC))
        viewModel.retry()
        verify(recorder, times(2)).getLocations(any(), any(), any())
      }

  private companion object {
    const val TOPIC = "owntracks/jane/phone"
  }
}
