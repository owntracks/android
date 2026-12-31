package org.owntracks.android.ui.tours

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.owntracks.android.data.repos.TourCreation
import org.owntracks.android.data.repos.ToursRepo
import org.owntracks.android.model.messages.MessageRequest
import org.owntracks.android.model.messages.Tour
import org.owntracks.android.services.MessageProcessor

/** Something about tours to tell the user once. */
sealed interface ToursEvent {
  data class Created(val tour: Tour) : ToursEvent

  data class CreationFailed(val error: String?) : ToursEvent

  /** The server hasn't answered: it may not do tours, or the device may be offline. */
  data object NoReply : ToursEvent
}

@HiltViewModel
class ToursViewModel
@Inject
constructor(
    private val toursRepo: ToursRepo,
    private val messageProcessor: MessageProcessor,
) : ViewModel() {
  /** The device's tours, as the server last listed them, or null if it hasn't. */
  val tours: StateFlow<List<Tour>?> = toursRepo.tours

  private val mutableWaiting = MutableStateFlow(false)

  /** Whether a request is waiting for the server's answer. */
  val waiting: StateFlow<Boolean> = mutableWaiting.asStateFlow()

  private val eventsChannel = Channel<ToursEvent>(Channel.BUFFERED)
  val events = eventsChannel.receiveAsFlow()

  private val awaiting = mutableMapOf<String, Job>()

  init {
    viewModelScope.launch { toursRepo.answered.collect(::onAnswered) }
    viewModelScope.launch {
      toursRepo.creations.collect {
        eventsChannel.send(
            when (it) {
              is TourCreation.Created -> ToursEvent.Created(it.tour)
              is TourCreation.Failed -> ToursEvent.CreationFailed(it.error)
            },
        )
      }
    }
  }

  /** Asks the server for the device's tours. */
  fun refresh() = send(MessageRequest.listTours())

  /** Asks the server for a new tour of the device, labelled [label], from [from] until [to]. */
  fun create(label: String, from: Instant, to: Instant) =
      send(MessageRequest.createTour(Tour.of(label.trim(), from, to)))

  /** Asks the server to delete [tour]. It doesn't say when it has, so it's forgotten here now. */
  fun delete(tour: Tour) {
    val uuid = tour.uuid ?: return
    messageProcessor.queueMessageForSending(MessageRequest.deleteTour(uuid))
    toursRepo.onDeleteRequested(uuid)
  }

  private fun send(request: MessageRequest) {
    val name = request.request ?: return
    messageProcessor.queueMessageForSending(request)
    awaiting.remove(name)?.cancel()
    awaiting[name] = viewModelScope.launch {
      delay(REPLY_TIMEOUT)
      awaiting.remove(name)
      mutableWaiting.value = awaiting.isNotEmpty()
      eventsChannel.send(ToursEvent.NoReply)
    }
    mutableWaiting.value = true
  }

  private fun onAnswered(request: String) {
    awaiting.remove(request)?.cancel()
    mutableWaiting.value = awaiting.isNotEmpty()
  }

  companion object {
    val REPLY_TIMEOUT: Duration = 30.seconds
  }
}
