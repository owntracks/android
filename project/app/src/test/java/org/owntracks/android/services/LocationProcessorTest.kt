package org.owntracks.android.services

import android.content.Context
import android.location.Location
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.owntracks.android.data.repos.LocationRepo
import org.owntracks.android.data.waypoints.InMemoryWaypointsRepo
import org.owntracks.android.data.waypoints.WaypointModel
import org.owntracks.android.data.waypoints.WaypointsRepo
import org.owntracks.android.location.geofencing.Geofence
import org.owntracks.android.location.geofencing.Latitude
import org.owntracks.android.location.geofencing.Longitude
import org.owntracks.android.model.messages.MessageBase
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.model.messages.MessageTransition
import org.owntracks.android.net.WifiInfoProvider
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.preferences.types.StringMaxTwoAlphaNumericChars
import org.owntracks.android.support.DeviceMetricsProvider
import org.owntracks.android.test.SimpleIdlingResource

class LocationProcessorTest {
  @Test
  fun `given disabled threshold, speed is not implausible`() {
    assertFalse(isImplausibleSpeed(100000.0, 1000, 0))
  }

  @Test
  fun `given plausible slow move, speed is not implausible`() {
    assertFalse(isImplausibleSpeed(100.0, 60000, 10))
  }

  @Test
  fun `given teleport move, speed is implausible`() {
    assertTrue(isImplausibleSpeed(24140.16, 5000, 500))
  }

  @Test
  fun `given zero time delta, speed is not implausible`() {
    assertFalse(isImplausibleSpeed(1000.0, 0, 10))
  }

  @Test
  fun `given negative time delta, speed is not implausible`() {
    assertFalse(isImplausibleSpeed(1000.0, -1000, 10))
  }

  /** Regression test for https://github.com/owntracks/android/issues/2034 review follow-up. */
  @Test
  fun `RESPONSE trigger is not dropped by the implausible speed filter`() = runTest {
    val preferences =
        mock<Preferences> {
          on { maxImplausibleSpeedKmh } doReturn 50
          on { ignoreInaccurateLocations } doReturn 0
          on { discardNetworkLocationThresholdSeconds } doReturn 0
          on { fusedRegionDetection } doReturn false
          on { monitoring } doReturn MonitoringMode.Significant
          on { tid } doReturn StringMaxTwoAlphaNumericChars("AB")
        }
    val messageProcessor = mock<MessageProcessor>()
    val locationProcessor =
        LocationProcessor(
            messageProcessor,
            preferences,
            LocationRepo(),
            InMemoryWaypointsRepo(this, mock<Context>(), Dispatchers.Unconfined),
            mock<DeviceMetricsProvider>(),
            mock<WifiInfoProvider>(),
            this,
            Dispatchers.Unconfined,
            SimpleIdlingResource("publishResponseMessageIdlingResource", false),
            SimpleIdlingResource("mockLocationIdlingResource", false),
            false,
        )

    val firstLocation =
        mock<Location> {
          on { time } doReturn 1_000_000L
          on { provider } doReturn "gps"
          on { accuracy } doReturn 5f
        }
    locationProcessor.onLocationChanged(firstLocation, MessageLocation.ReportType.DEFAULT)

    // ~50km in 5 seconds - far beyond the 50km/h mocked ceiling - but a RESPONSE to an explicit
    // "reportLocation" request must still be published, never silently dropped.
    val secondLocation =
        mock<Location> {
          on { time } doReturn 1_005_000L
          on { provider } doReturn "gps"
          on { accuracy } doReturn 5f
          on { distanceTo(firstLocation) } doReturn 50_000f
        }
    locationProcessor.onLocationChanged(secondLocation, MessageLocation.ReportType.RESPONSE)

    val captor = argumentCaptor<MessageBase>()
    verify(messageProcessor, times(2)).queueMessageForSending(captor.capture())
    assertEquals(
        MessageLocation.ReportType.RESPONSE,
        (captor.secondValue as MessageLocation).trigger,
    )
  }

  private fun TestScope.buildLocationProcessor(
      messageProcessor: MessageProcessor,
      discardThresholdSeconds: Int,
  ): LocationProcessor {
    val preferences =
        mock<Preferences> {
          on { maxImplausibleSpeedKmh } doReturn 0
          on { ignoreInaccurateLocations } doReturn 0
          on { discardNetworkLocationThresholdSeconds } doReturn discardThresholdSeconds
          on { fusedRegionDetection } doReturn false
          on { monitoring } doReturn MonitoringMode.Significant
          on { tid } doReturn StringMaxTwoAlphaNumericChars("AB")
        }
    return LocationProcessor(
        messageProcessor,
        preferences,
        LocationRepo(),
        InMemoryWaypointsRepo(this, mock<Context>(), Dispatchers.Unconfined),
        mock<DeviceMetricsProvider>(),
        mock<WifiInfoProvider>(),
        this,
        Dispatchers.Unconfined,
        SimpleIdlingResource("publishResponseMessageIdlingResource", false),
        SimpleIdlingResource("mockLocationIdlingResource", false),
        false,
    )
  }

  /**
   * A network fix landing shortly after a high-accuracy one is the case
   * `discardNetworkLocationThresholdSeconds` exists to suppress.
   */
  @Test
  fun `given a recent gps fix, a following network fix is discarded`() = runTest {
    val messageProcessor = mock<MessageProcessor>()
    val locationProcessor = buildLocationProcessor(messageProcessor, 30)

    val gpsLocation =
        mock<Location> {
          on { time } doReturn 1_000_000L
          on { provider } doReturn "gps"
          on { accuracy } doReturn 5f
        }
    locationProcessor.onLocationChanged(gpsLocation, MessageLocation.ReportType.DEFAULT)

    val networkLocation =
        mock<Location> {
          on { time } doReturn 1_005_000L
          on { provider } doReturn "network"
          on { accuracy } doReturn 500f
        }
    locationProcessor.onLocationChanged(networkLocation, MessageLocation.ReportType.DEFAULT)

    verify(messageProcessor, times(1)).queueMessageForSending(any())
  }

  /**
   * The inverse must not happen: a gps fix converging shortly after a poor network fix is exactly
   * the better location we want to publish. Regression test for
   * https://github.com/owntracks/android/issues/2289
   */
  @Test
  fun `given a recent network fix, a following gps fix is still published`() = runTest {
    val messageProcessor = mock<MessageProcessor>()
    val locationProcessor = buildLocationProcessor(messageProcessor, 30)

    val networkLocation =
        mock<Location> {
          on { time } doReturn 1_000_000L
          on { provider } doReturn "network"
          on { accuracy } doReturn 500f
        }
    locationProcessor.onLocationChanged(networkLocation, MessageLocation.ReportType.DEFAULT)

    val gpsLocation =
        mock<Location> {
          on { time } doReturn 1_005_000L
          on { provider } doReturn "gps"
          on { accuracy } doReturn 5f
        }
    locationProcessor.onLocationChanged(gpsLocation, MessageLocation.ReportType.DEFAULT)

    verify(messageProcessor, times(2)).queueMessageForSending(any())
  }

  /**
   * WaypointsRepo test double that returns copies on reads (matching Room) and optionally suspends
   * before persisting updates so concurrent transition races can be tested deterministically.
   */
  private class CopyingWaypointsRepo(
      initialWaypoints: List<WaypointModel>,
      private val onBeforeUpdate: (suspend (Int, WaypointModel) -> Unit)? = null,
  ) :
      WaypointsRepo(
          mock<Context>(),
          SimpleIdlingResource("waypointsMigrationIdlingResource", false),
      ) {
    private val stored = initialWaypoints.map { it.copy() }.toMutableList()
    var getAllCalls = 0
      private set

    var updateCalls = 0
      private set

    private fun snapshot(waypoint: WaypointModel): WaypointModel {
      val waypointLocation = mock<Location>()
      return spy(waypoint.copy()).also { doReturn(waypointLocation).whenever(it).getLocation() }
    }

    override suspend fun get(id: Long): WaypointModel? =
        stored.firstOrNull { it.id == id }?.let(::snapshot)

    override suspend fun getByTst(instant: Instant): WaypointModel? =
        stored.firstOrNull { it.tst == instant }?.let(::snapshot)

    override suspend fun getAll(): List<WaypointModel> {
      getAllCalls++
      return stored.map(::snapshot)
    }

    override suspend fun clearImpl() {
      stored.clear()
    }

    override suspend fun insertImpl(waypointModel: WaypointModel): Long {
      stored.add(waypointModel.copy())
      return waypointModel.id
    }

    override suspend fun insertAllImpl(waypoints: List<WaypointModel>) {
      stored.addAll(waypoints.map { it.copy() })
    }

    override suspend fun updateImpl(waypointModel: WaypointModel): Long {
      val callNumber = ++updateCalls
      onBeforeUpdate?.invoke(callNumber, waypointModel)
      val index = stored.indexOfFirst { it.id == waypointModel.id }
      if (index >= 0) {
        stored[index] = waypointModel.copy()
      } else {
        stored.add(waypointModel.copy())
      }
      return waypointModel.id
    }

    override suspend fun deleteImpl(waypointModel: WaypointModel) {
      stored.removeAll { it.id == waypointModel.id }
    }

    override val migrationCompleteFlow: StateFlow<Boolean> = MutableStateFlow(true)
  }

  private fun mockFix(timeMillis: Long, distanceMeters: Float): Location =
      mock<Location> {
        on { time } doReturn timeMillis
        on { provider } doReturn "gps"
        on { accuracy } doReturn 5f
        on { distanceTo(any()) } doReturn distanceMeters
      }

  private fun TestScope.buildSoftwareGeofenceLocationProcessor(
      queuedMessages: MutableList<MessageBase>,
      waypointsRepo: WaypointsRepo,
      locationRepo: LocationRepo = LocationRepo(),
      dwellSeconds: Int = 0,
      monitoringMode: MonitoringMode = MonitoringMode.Significant,
      ioDispatcher: CoroutineDispatcher = StandardTestDispatcher(testScheduler),
  ): LocationProcessor {
    val preferences =
        mock<Preferences> {
          on { maxImplausibleSpeedKmh } doReturn 0
          on { ignoreInaccurateLocations } doReturn 0
          on { discardNetworkLocationThresholdSeconds } doReturn 0
          on { fusedRegionDetection } doReturn true
          on { regionTransitionDwellSeconds } doReturn dwellSeconds
          on { monitoring } doReturn monitoringMode
          on { tid } doReturn StringMaxTwoAlphaNumericChars("AB")
        }
    val messageProcessor =
        mock<MessageProcessor> {
          on { queueMessageForSending(any()) } doAnswer
              { invocation ->
                queuedMessages.add(invocation.getArgument(0))
                Unit
              }
        }
    return LocationProcessor(
        messageProcessor,
        preferences,
        locationRepo,
        waypointsRepo,
        mock<DeviceMetricsProvider>(),
        mock<WifiInfoProvider>(),
        this,
        ioDispatcher,
        SimpleIdlingResource("publishResponseMessageIdlingResource", false),
        SimpleIdlingResource("mockLocationIdlingResource", false),
        false,
    )
  }

  private fun homeWaypoint(lastTransition: Int): WaypointModel =
      WaypointModel(
          id = 1L,
          description = "Home",
          geofenceLatitude = Latitude(51.5),
          geofenceLongitude = Longitude(-0.1),
          geofenceRadius = 100,
          lastTransition = lastTransition,
          tst = Instant.ofEpochSecond(1_700_000_000L),
      )

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun `at zero dwell, two concurrent fresh enter fixes serialize through persistence and emit one enter`() =
      runTest {
        val firstUpdateStarted = CompletableDeferred<Unit>()
        val allowFirstUpdateToFinish = CompletableDeferred<Unit>()
        val waypointsRepo =
            CopyingWaypointsRepo(listOf(homeWaypoint(Geofence.GEOFENCE_TRANSITION_EXIT))) {
                callNumber,
                _ ->
              if (callNumber == 1) {
                firstUpdateStarted.complete(Unit)
                allowFirstUpdateToFinish.await()
              }
            }
        val queuedMessages = mutableListOf<MessageBase>()
        val locationProcessor =
            buildSoftwareGeofenceLocationProcessor(
                queuedMessages = queuedMessages,
                waypointsRepo = waypointsRepo,
                dwellSeconds = 0,
            )

        val firstFix = mockFix(timeMillis = 1_000_000L, distanceMeters = 10f)
        val secondFix = mockFix(timeMillis = 1_001_000L, distanceMeters = 10f)

        val firstJob = launch {
          locationProcessor.onLocationChanged(firstFix, MessageLocation.ReportType.DEFAULT)
        }
        val secondJob = launch {
          locationProcessor.onLocationChanged(secondFix, MessageLocation.ReportType.DEFAULT)
        }

        runCurrent()
        assertTrue(firstUpdateStarted.isCompleted)
        assertEquals(1, waypointsRepo.getAllCalls)

        allowFirstUpdateToFinish.complete(Unit)
        advanceUntilIdle()
        firstJob.join()
        secondJob.join()

        assertEquals(2, waypointsRepo.getAllCalls)
        val transitions = queuedMessages.filterIsInstance<MessageTransition>()
        val locations = queuedMessages.filterIsInstance<MessageLocation>()
        assertEquals(1, transitions.size)
        assertEquals(Geofence.GEOFENCE_TRANSITION_ENTER, transitions.single().getTransition())
        assertEquals(MessageTransition.TRIGGER_LOCATION, transitions.single().trigger)
        assertEquals(2, locations.size)
        assertTrue(locations.all { it.inregions == listOf("Home") })
        assertEquals(Geofence.GEOFENCE_TRANSITION_ENTER, waypointsRepo.get(1L)?.lastTransition)
      }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun `at zero dwell, two concurrent fresh leave fixes serialize through persistence and emit one leave`() =
      runTest {
        val firstUpdateStarted = CompletableDeferred<Unit>()
        val allowFirstUpdateToFinish = CompletableDeferred<Unit>()
        val waypointsRepo =
            CopyingWaypointsRepo(listOf(homeWaypoint(Geofence.GEOFENCE_TRANSITION_ENTER))) {
                callNumber,
                _ ->
              if (callNumber == 1) {
                firstUpdateStarted.complete(Unit)
                allowFirstUpdateToFinish.await()
              }
            }
        val queuedMessages = mutableListOf<MessageBase>()
        val locationProcessor =
            buildSoftwareGeofenceLocationProcessor(
                queuedMessages = queuedMessages,
                waypointsRepo = waypointsRepo,
                dwellSeconds = 0,
            )

        val firstFix = mockFix(timeMillis = 1_000_000L, distanceMeters = 500f)
        val secondFix = mockFix(timeMillis = 1_001_000L, distanceMeters = 500f)

        val firstJob = launch {
          locationProcessor.onLocationChanged(firstFix, MessageLocation.ReportType.DEFAULT)
        }
        val secondJob = launch {
          locationProcessor.onLocationChanged(secondFix, MessageLocation.ReportType.DEFAULT)
        }

        runCurrent()
        assertTrue(firstUpdateStarted.isCompleted)
        assertEquals(1, waypointsRepo.getAllCalls)

        allowFirstUpdateToFinish.complete(Unit)
        advanceUntilIdle()
        firstJob.join()
        secondJob.join()

        assertEquals(2, waypointsRepo.getAllCalls)
        val transitions = queuedMessages.filterIsInstance<MessageTransition>()
        val locations = queuedMessages.filterIsInstance<MessageLocation>()
        assertEquals(1, transitions.size)
        assertEquals(Geofence.GEOFENCE_TRANSITION_EXIT, transitions.single().getTransition())
        assertEquals(MessageTransition.TRIGGER_LOCATION, transitions.single().trigger)
        assertEquals(2, locations.size)
        assertTrue(locations.all { it.inregions == emptyList<String>() })
        assertEquals(Geofence.GEOFENCE_TRANSITION_EXIT, waypointsRepo.get(1L)?.lastTransition)
      }

  @Test
  fun `republishing an old stored location via ping broadcasts location without triggering a transition`() =
      runTest {
        val waypointsRepo =
            CopyingWaypointsRepo(listOf(homeWaypoint(Geofence.GEOFENCE_TRANSITION_EXIT)))
        val locationRepo = LocationRepo()
        val oldStoredLocation = mockFix(timeMillis = 1_000_000L, distanceMeters = 10f)
        locationRepo.setCurrentPublishedLocation(oldStoredLocation)

        val queuedMessages = mutableListOf<MessageBase>()
        val locationProcessor =
            buildSoftwareGeofenceLocationProcessor(
                queuedMessages = queuedMessages,
                waypointsRepo = waypointsRepo,
                locationRepo = locationRepo,
                dwellSeconds = 0,
            )

        locationProcessor.publishLocationMessage(MessageLocation.ReportType.PING)

        val transitions = queuedMessages.filterIsInstance<MessageTransition>()
        val locations = queuedMessages.filterIsInstance<MessageLocation>()
        assertEquals(0, transitions.size)
        assertEquals(1, locations.size)
        assertEquals(MessageLocation.ReportType.PING, locations.single().trigger)
        assertEquals(emptyList<String>(), locations.single().inregions)
        assertEquals(Geofence.GEOFENCE_TRANSITION_EXIT, waypointsRepo.get(1L)?.lastTransition)
      }

  @Test
  fun `republishing an old stored location on MQTT connect broadcasts location without triggering a transition`() =
      runTest {
        val waypointsRepo =
            CopyingWaypointsRepo(listOf(homeWaypoint(Geofence.GEOFENCE_TRANSITION_ENTER)))
        val locationRepo = LocationRepo()
        val oldStoredLocation = mockFix(timeMillis = 1_000_000L, distanceMeters = 500f)
        locationRepo.setCurrentPublishedLocation(oldStoredLocation)

        val queuedMessages = mutableListOf<MessageBase>()
        val locationProcessor =
            buildSoftwareGeofenceLocationProcessor(
                queuedMessages = queuedMessages,
                waypointsRepo = waypointsRepo,
                locationRepo = locationRepo,
                dwellSeconds = 0,
            )

        locationProcessor.publishLocationMessage(MessageLocation.ReportType.DEFAULT)

        val transitions = queuedMessages.filterIsInstance<MessageTransition>()
        val locations = queuedMessages.filterIsInstance<MessageLocation>()
        assertEquals(0, transitions.size)
        assertEquals(1, locations.size)
        assertEquals(MessageLocation.ReportType.DEFAULT, locations.single().trigger)
        assertEquals(listOf("Home"), locations.single().inregions)
        assertEquals(Geofence.GEOFENCE_TRANSITION_ENTER, waypointsRepo.get(1L)?.lastTransition)
      }

  @Test
  fun `positive dwell still requires elapsed window and is unaffected by stored location ping`() =
      runTest {
        val waypointsRepo =
            CopyingWaypointsRepo(listOf(homeWaypoint(Geofence.GEOFENCE_TRANSITION_EXIT)))
        val queuedMessages = mutableListOf<MessageBase>()
        val locationProcessor =
            buildSoftwareGeofenceLocationProcessor(
                queuedMessages = queuedMessages,
                waypointsRepo = waypointsRepo,
                dwellSeconds = 120,
            )

        locationProcessor.onLocationChanged(
            mockFix(timeMillis = 1_000_000L, distanceMeters = 10f),
            MessageLocation.ReportType.DEFAULT,
        )
        locationProcessor.publishLocationMessage(MessageLocation.ReportType.PING)
        locationProcessor.onLocationChanged(
            mockFix(timeMillis = 1_060_000L, distanceMeters = 10f),
            MessageLocation.ReportType.DEFAULT,
        )

        assertEquals(0, queuedMessages.filterIsInstance<MessageTransition>().size)
        assertEquals(3, queuedMessages.filterIsInstance<MessageLocation>().size)

        locationProcessor.onLocationChanged(
            mockFix(timeMillis = 1_120_000L, distanceMeters = 10f),
            MessageLocation.ReportType.DEFAULT,
        )

        val transitions = queuedMessages.filterIsInstance<MessageTransition>()
        val locations = queuedMessages.filterIsInstance<MessageLocation>()
        assertEquals(1, transitions.size)
        assertEquals(Geofence.GEOFENCE_TRANSITION_ENTER, transitions.single().getTransition())
        assertEquals(4, locations.size)
        assertEquals(listOf("Home"), locations.last().inregions)
      }

  @Test
  fun `manual mode still publishes user location and commits transition while suppressing ping`() =
      runTest {
        val waypointsRepo =
            CopyingWaypointsRepo(listOf(homeWaypoint(Geofence.GEOFENCE_TRANSITION_EXIT)))
        val queuedMessages = mutableListOf<MessageBase>()
        val locationProcessor =
            buildSoftwareGeofenceLocationProcessor(
                queuedMessages = queuedMessages,
                waypointsRepo = waypointsRepo,
                dwellSeconds = 0,
                monitoringMode = MonitoringMode.Manual,
            )

        locationProcessor.onLocationChanged(
            mockFix(timeMillis = 1_000_000L, distanceMeters = 10f),
            MessageLocation.ReportType.USER,
        )
        locationProcessor.publishLocationMessage(MessageLocation.ReportType.PING)

        val transitions = queuedMessages.filterIsInstance<MessageTransition>()
        val locations = queuedMessages.filterIsInstance<MessageLocation>()
        assertEquals(1, transitions.size)
        assertEquals(Geofence.GEOFENCE_TRANSITION_ENTER, transitions.single().getTransition())
        assertEquals(1, locations.size)
        assertEquals(MessageLocation.ReportType.USER, locations.single().trigger)
        assertEquals(listOf("Home"), locations.single().inregions)
      }

  private suspend fun TestScope.publishConcurrently(
      vararg updates: Pair<Long, MessageLocation.ReportType>,
      locationRepo: LocationRepo = LocationRepo(),
  ): List<MessageLocation> {
    val queuedMessages = mutableListOf<MessageBase>()
    val locationProcessor =
        buildSoftwareGeofenceLocationProcessor(
            queuedMessages = queuedMessages,
            waypointsRepo = CopyingWaypointsRepo(emptyList()),
            locationRepo = locationRepo,
        )
    updates
        .map { (timeMillis, reportType) ->
          val fix = mockFix(timeMillis = timeMillis, distanceMeters = 0f)
          launch { locationProcessor.onLocationChanged(fix, reportType) }
        }
        .forEach { it.join() }
    return queuedMessages.filterIsInstance<MessageLocation>()
  }

  @Test
  fun `the same fix delivered twice concurrently is only published once`() = runTest {
    val published =
        publishConcurrently(
            1_000_000L to MessageLocation.ReportType.DEFAULT,
            1_000_000L to MessageLocation.ReportType.DEFAULT,
        )
    assertEquals(1, published.size)
  }

  @Test
  fun `an older fix arriving while a newer one is being published is dropped`() = runTest {
    val locationRepo = LocationRepo()
    val published =
        publishConcurrently(
            1_001_000L to MessageLocation.ReportType.DEFAULT,
            1_000_000L to MessageLocation.ReportType.DEFAULT,
            locationRepo = locationRepo,
        )
    assertEquals(1, published.size)
    assertEquals(1_001_000L, locationRepo.currentLocationTime)
  }

  @Test
  fun `a user report of a fix that is already being published is still sent`() = runTest {
    val published =
        publishConcurrently(
            1_000_000L to MessageLocation.ReportType.DEFAULT,
            1_000_000L to MessageLocation.ReportType.USER,
        )
    assertEquals(
        listOf(MessageLocation.ReportType.DEFAULT, MessageLocation.ReportType.USER),
        published.map { it.trigger },
    )
  }
}
