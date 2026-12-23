package org.owntracks.android.model

import androidx.databinding.BaseObservable
import androidx.databinding.Bindable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.owntracks.android.BR
import org.owntracks.android.geocoding.GeocoderProvider
import org.owntracks.android.location.LatLng
import org.owntracks.android.location.toLatLng
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.model.messages.MessageTransition
import org.owntracks.android.net.http.BatteryReport
import org.owntracks.android.net.http.HttpMessageProcessorEndpoint
import timber.log.Timber

class Contact(id: String) : BaseObservable() {
  @get:Bindable val id: String = id.ifEmpty { "NOID" }

  @get:Bindable
  val displayName: String
    get() = name?.ifEmpty { trackerId } ?: trackerId

  /**
   * The topic this contact really publishes to. In HTTP mode [id] is only a pseudo-topic made from
   * the tracker ID, but the Recorder puts the real one in the message body.
   */
  var publishedTopic: String = this.id
    private set

  // Set from a MessageCard
  private var name: String? = null
    private set(value) {
      field = value
      notifyPropertyChanged(BR.displayName)
    }

  @get:Bindable
  var latLng: LatLng? = null
    private set(value) {
      field = value
      notifyPropertyChanged(BR.latLng)
    }

  @get:Bindable
  var locationTimestamp: Long = 0
    private set(value) {
      field = value
      notifyPropertyChanged(BR.locationTimestamp)
    }

  @get:Bindable
  var face: String? = null
    private set(value) {
      field = value
      notifyPropertyChanged(BR.face)
    }

  fun setMessageCard(messageCard: MessageCard) {
    name = messageCard.name
    face = messageCard.face
  }

  fun setLocationFromMessageLocation(messageLocation: MessageLocation): Boolean {
    if (locationTimestamp > messageLocation.timestamp) return false
    Timber.v("update contact:$id, tst:${messageLocation.timestamp}", id, messageLocation.timestamp)
    if (id.startsWith(HttpMessageProcessorEndpoint.HTTPTOPIC)) {
      publishedTopic = messageLocation.visibleTopic.ifBlank { id }
    }
    // The same location again, without its battery level, doesn't make a level we do have wrong
    if (messageLocation.battery != null || locationTimestamp != messageLocation.timestamp) {
      battery = messageLocation.battery
    }
    locationTimestamp = messageLocation.timestamp
    if (latLng != messageLocation.toLatLng()) {
      Timber.v("Contact ${this.id} has moved to $latLng")
      latLng = messageLocation.toLatLng()
    }
    trackerId = messageLocation.trackerId?.take(2) ?: messageLocation.topic.takeLast(2)
    locationAccuracy = messageLocation.accuracy
    altitude = messageLocation.altitude
    velocity = messageLocation.velocity
    inregions = messageLocation.inregions ?: emptyList()
    return true
  }

  /**
   * Fills in the battery level from a report that was fetched separately, unless something newer
   * has come in since.
   */
  fun setBatteryFrom(report: BatteryReport) {
    if (report.timestamp >= locationTimestamp) battery = report.battery
  }

  fun setLocationFromMessageTransition(messageLocation: MessageTransition): Boolean {
    if (locationTimestamp > messageLocation.timestamp) return false
    locationTimestamp = messageLocation.timestamp
    if (latLng != messageLocation.toLatLng()) {
      Timber.v("Contact ${this.id} has moved to $latLng")
      latLng = messageLocation.toLatLng()
    }
    locationAccuracy = messageLocation.accuracy
    return true
  }

  @get:Bindable
  var locationAccuracy: Int = 0
    private set(value) {
      field = value
      notifyPropertyChanged(BR.locationAccuracy)
    }

  @get:Bindable
  var altitude: Int = 0
    private set(value) {
      field = value
      notifyPropertyChanged(BR.altitude)
    }

  @get:Bindable
  var velocity: Int = 0
    private set(value) {
      field = value
      notifyPropertyChanged(BR.velocity)
    }

  @get:Bindable
  var battery: Int? = null
    private set(value) {
      field = value
      notifyPropertyChanged(BR.battery)
    }

  @get:Bindable
  var geocodedLocation: String? = null
    private set(value) {
      field = value
      notifyPropertyChanged(BR.geocodedLocation)
    }

  @get:Bindable
  var inregions: List<String> = emptyList()
    private set(value) {
      field = value
      notifyPropertyChanged(BR.inregions)
      notifyPropertyChanged(BR.inRegionsDisplay)
    }

  /** Comma-separated region names the contact is currently in, or null if not in any. */
  @get:Bindable
  val inRegionsDisplay: String?
    get() = inregions.takeIf { it.isNotEmpty() }?.joinToString(", ")

  @get:Bindable
  var trackerId: String = id.takeLast(2)
    private set(value) {
      field = value
      notifyPropertyChanged(BR.trackerId)
      notifyPropertyChanged(BR.displayName)
    }

  fun geocodeLocation(geocoderProvider: GeocoderProvider, scope: CoroutineScope) {
    latLng?.let { scope.launch { geocodedLocation = geocoderProvider.resolve(it) } }
  }

  override fun toString(): String {
    return "Contact $id ($name)"
  }
}
