package org.owntracks.android.data.repos

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.owntracks.android.model.messages.MessageCmd
import org.owntracks.android.model.messages.MessageRequest
import org.owntracks.android.model.messages.Tour
import timber.log.Timber

/** What the server's said about this device's tours, from its replies to the device's requests. */
@Singleton
class ToursRepo @Inject constructor() {
  private val mutableTours = MutableStateFlow<List<Tour>?>(null)

  /** This device's tours, newest first, as the server last listed them, or null if it hasn't. */
  val tours: StateFlow<List<Tour>?> = mutableTours.asStateFlow()

  private val mutableCreations = MutableSharedFlow<TourCreation>(extraBufferCapacity = 8)

  /** What became of each request for a new tour. */
  val creations: SharedFlow<TourCreation> = mutableCreations.asSharedFlow()

  private val mutableAnswered = MutableSharedFlow<String>(extraBufferCapacity = 8)

  /** Each request, such as [MessageRequest.TOURS], as the server answers it. */
  val answered: SharedFlow<String> = mutableAnswered.asSharedFlow()

  /** Takes in the server's [response] to one of this device's requests. */
  fun onResponse(response: MessageCmd) {
    response.request?.let { mutableAnswered.tryEmit(it) }
    when (response.request) {
      MessageRequest.TOURS -> {
        val tours = response.tours.orEmpty()
        Timber.d("Server listed ${tours.size} tours")
        mutableTours.value = tours.newestFirst()
      }
      MessageRequest.TOUR -> {
        val tour = response.tour
        if (response.status == SUCCESS && tour?.uuid != null && tour.url != null) {
          Timber.d("Server made tour ${tour.uuid}")
          mutableTours.update { tours ->
            tours?.filterNot { it.uuid == tour.uuid }?.plus(tour)?.newestFirst()
          }
          mutableCreations.tryEmit(TourCreation.Created(tour))
        } else {
          Timber.w("Server couldn't make a tour: ${response.status} ${response.error}")
          mutableCreations.tryEmit(TourCreation.Failed(response.status, response.error))
        }
      }
      else -> Timber.w("Response to an unknown request: ${response.request}")
    }
  }

  /** Forgets the tour [uuid], which has been asked to be deleted: servers don't say when it is. */
  fun onDeleteRequested(uuid: String) {
    mutableTours.update { tours -> tours?.filterNot { it.uuid == uuid } }
  }

  private fun List<Tour>.newestFirst() = sortedByDescending { it.fromInstant }

  companion object {
    private const val SUCCESS = 200
  }
}

/** What became of a request for a new tour. */
sealed interface TourCreation {
  data class Created(val tour: Tour) : TourCreation

  data class Failed(val status: Int?, val error: String?) : TourCreation
}
