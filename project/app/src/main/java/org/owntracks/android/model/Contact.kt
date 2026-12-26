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
import org.owntracks.android.preferences.types.ConnectionMode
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

  @Synchronized
  fun setLocationFromMessageLocation(messageLocation: MessageLocation): Boolean {
    if (locationTimestamp > messageLocation.timestamp) return false
    Timber.v("update contact:$id, tst:${messageLocation.timestamp}", id, messageLocation.timestamp)
    val isHttp =
        messageLocation.modeId == ConnectionMode.HTTP &&
            id.startsWith(HttpMessageProcessorEndpoint.HTTPTOPIC)
    if (isHttp) {
      publishedTopic = messageLocation.visibleTopic.ifBlank { id }
    }
    if (messageLocation.battery != null) {
      battery = messageLocation.battery
      batteryTimestamp = messageLocation.timestamp
    } else if (batteryTimestamp < messageLocation.timestamp && !isHttp) {
      // Over HTTP it's always missing, so the last level stays until it's been looked up
      battery = null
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

  // When the battery level was reported. This can be later than the location, if it was looked up.
  private var batteryTimestamp: Long = 0

  /** Whether the battery level is at least as recent as the location. */
  val isBatteryCurrent: Boolean
    @Synchronized get() = batteryTimestamp >= locationTimestamp

  /**
   * Sets the battery level from the contact's last report, or null if it's not known. A level from
   * before the current location is no use, nor is the one that's showing if there's nothing newer.
   */
  @Synchronized
  fun setBatteryFromLookup(report: BatteryReport?) {
    if (report != null && report.timestamp >= locationTimestamp) {
      battery = report.battery
      batteryTimestamp = report.timestamp
    } else if (batteryTimestamp < locationTimestamp) {
      battery = null
    }
  }

  @Synchronized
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
    latLng?.let { scope.launch { geocode(geocoderProvider) } }
  }

  /** Resolves [latLng] into [geocodedLocation], if there's a location to resolve. */
  suspend fun geocode(geocoderProvider: GeocoderProvider) {
    latLng?.let { geocodedLocation = geocoderProvider.resolve(it) }
  }

  override fun toString(): String {
    return "Contact $id ($name)"
  }
}
