package org.owntracks.android.ui.map.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.owntracks.android.data.history.HistoryPoint
import org.owntracks.android.data.history.HistoryRepo
import org.owntracks.android.data.history.RecorderResult
import org.owntracks.android.data.history.Stop
import org.owntracks.android.data.history.Track
import org.owntracks.android.di.CoroutineScopes
import org.owntracks.android.geocoding.GeocoderProvider
import org.owntracks.android.location.LatLng
import org.owntracks.android.model.Contact

/**
 * One day of a contact's history, as shown over the map.
 *
 * @property recorder null while still waiting for the Recorder
 * @property time what the time slider is on, or null if there's nothing to show
 * @property selected the last point reported by then
 */
data class HistoryUiState(
    val topic: String,
    val name: String,
    val date: LocalDate,
    val track: Track = Track.of(emptyList()),
    val recorder: RecorderResult? = null,
    val time: Long? = null,
    val selected: HistoryPoint? = null,
) {
  val isLoading: Boolean
    get() = recorder == null

  /** The stop they were at, at the selected time */
  val selectedStop: Stop?
    get() = selected?.let { point ->
      track.stops.firstOrNull { point.timestamp in it.arrived..it.left }
    }
}

/** What day of whose history is showing. Changes to this load it again. */
private data class Selection(
    val topic: String,
    val name: String,
    val date: LocalDate,
    val attempt: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel
@Inject
constructor(
    private val historyRepo: HistoryRepo,
    private val geocoderProvider: GeocoderProvider,
    @CoroutineScopes.DefaultDispatcher defaultDispatcher: CoroutineDispatcher,
) : ViewModel() {
  private val selection = MutableStateFlow<Selection?>(null)

  // The time the slider was moved to, or null to stay on the latest point as new ones come in
  private val selectedTime = MutableStateFlow<Long?>(null)

  /** null when history isn't showing. */
  val uiState: StateFlow<HistoryUiState?> =
      combine(
              selection.flatMapLatest { selection ->
                if (selection == null) flowOf(null) else day(selection).flowOn(defaultDispatcher)
              },
              selectedTime,
          ) { state, time ->
            state?.run {
              val shown = time ?: track.points.lastOrNull()?.timestamp
              copy(time = shown, selected = shown?.let(track::pointAt))
            }
          }
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

  /** The track alone, so that moving the slider doesn't draw it all again. */
  val track =
      uiState
          .map { it?.track?.takeIf { track -> track.points.isNotEmpty() } }
          .distinctUntilChanged { old, new -> old === new }

  private val mutableStopAddress = MutableStateFlow<String?>(null)
  val stopAddress: StateFlow<String?> = mutableStopAddress.asStateFlow()
  private var geocodeJob: Job? = null

  private val mutableShowOnMap = MutableSharedFlow<LatLng>(extraBufferCapacity = 1)

  /** Places the map should move to. */
  val showOnMap: SharedFlow<LatLng> = mutableShowOnMap.asSharedFlow()

  /**
   * Whether the map should keep the whole of the track in view, which it does until it's moved
   * elsewhere. Kept here so that rotating the screen doesn't bring the map back to the track.
   */
  var isFollowingTrack = true

  private fun day(selection: Selection) = run {
    val zone = ZoneId.systemDefault()
    historyRepo
        .observe(
            selection.topic,
            selection.date.atStartOfDay(zone).toEpochSecond(),
            selection.date.plusDays(1).atStartOfDay(zone).toEpochSecond(),
        )
        .map {
          HistoryUiState(
              selection.topic,
              selection.name,
              selection.date,
              Track.of(it.points),
              it.recorder,
          )
        }
  }

  fun open(contact: Contact) {
    isFollowingTrack = true
    clearSelectedTime()
    selection.value = Selection(contact.historyTopic, contact.displayName, LocalDate.now())
  }

  fun close() {
    clearSelectedTime()
    selection.value = null
  }

  fun showDate(date: LocalDate) {
    isFollowingTrack = true
    clearSelectedTime()
    selection.value = selection.value?.copy(date = minOf(date, LocalDate.now()))
  }

  fun retry() {
    selection.value = selection.value?.run { copy(attempt = attempt + 1) }
  }

  fun selectTime(timestamp: Long) {
    clearAddress()
    selectedTime.value = timestamp
  }

  /** Moves to the start of a stop, and looks up where it was. */
  fun selectStop(stop: Stop) {
    selectTime(stop.arrived)
    val latLng = LatLng(stop.latitude, stop.longitude)
    mutableShowOnMap.tryEmit(latLng)
    // Only done for a stop that's asked for: geocoders limit how many lookups they'll do
    geocodeJob = viewModelScope.launch {
      mutableStopAddress.value = geocoderProvider.resolve(latLng)
    }
  }

  private fun clearSelectedTime() {
    clearAddress()
    selectedTime.value = null
  }

  private fun clearAddress() {
    geocodeJob?.cancel()
    mutableStopAddress.value = null
  }
}
