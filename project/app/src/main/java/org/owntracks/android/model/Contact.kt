package org.owntracks.android.model

import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.owntracks.android.geocoding.GeocoderProvider
import org.owntracks.android.location.LatLng
import org.owntracks.android.location.toLatLng
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.model.messages.MessageTransition
import timber.log.Timber

/**
 * A contact, as the app last heard of it. Its properties change as messages arrive: follow them
 * with [addChangeListener].
 */
class Contact(id: String) {
  /** The properties of a contact that change, as told to its [ChangeListener]s. */
  enum class Property {
    DISPLAY_NAME,
    LAT_LNG,
    LOCATION_TIMESTAMP,
    FACE,
    LOCATION_ACCURACY,
    ALTITUDE,
    VELOCITY,
    BATTERY,
    ACTIVITY,
    GEOCODED_LOCATION,
    INREGIONS,
    IN_REGIONS_DISPLAY,
    TRACKER_ID,
  }

  /** Told when one of [contact]'s properties has changed. Called on the thread that changed it. */
  fun interface ChangeListener {
    fun onChanged(contact: Contact, property: Property)
  }

  private val changeListeners = CopyOnWriteArraySet<ChangeListener>()

  fun addChangeListener(listener: ChangeListener) {
    changeListeners.add(listener)
  }

  fun removeChangeListener(listener: ChangeListener) {
    changeListeners.remove(listener)
  }

  private fun changed(property: Property) {
    changeListeners.forEach { it.onChanged(this, property) }
  }

  val id: String = id.ifEmpty { "NOID" }

  val displayName: String
    get() = name?.ifEmpty { trackerId } ?: trackerId

  /** The name on the contact's card, if they've sent one. */
  var name: String? = null
    private set(value) {
      field = value
      changed(Property.DISPLAY_NAME)
    }

  var latLng: LatLng? = null
    private set(value) {
      field = value
      changed(Property.LAT_LNG)
    }

  var locationTimestamp: Long = 0
    private set(value) {
      field = value
      changed(Property.LOCATION_TIMESTAMP)
    }

  var face: String? = null
    private set(value) {
      field = value
      changed(Property.FACE)
    }

  fun setMessageCard(messageCard: MessageCard) {
    name = messageCard.name
    face = messageCard.face
  }

  fun setLocationFromMessageLocation(messageLocation: MessageLocation): Boolean {
    if (locationTimestamp > messageLocation.timestamp) return false
    Timber.v("update contact:$id, tst:${messageLocation.timestamp}", id, messageLocation.timestamp)
    locationTimestamp = messageLocation.timestamp
    if (latLng != messageLocation.toLatLng()) {
      Timber.v("Contact ${this.id} has moved to $latLng")
      latLng = messageLocation.toLatLng()
    }
    trackerId = messageLocation.trackerId?.take(2) ?: messageLocation.topic.takeLast(2)
    locationAccuracy = messageLocation.accuracy
    altitude = messageLocation.altitude
    velocity = messageLocation.velocity
    battery = messageLocation.battery
    inregions = messageLocation.inregions ?: emptyList()
    latestActivity = ContactActivity.from(messageLocation.motionActivities)
    return true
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

  var locationAccuracy: Int = 0
    private set(value) {
      field = value
      changed(Property.LOCATION_ACCURACY)
    }

  var altitude: Int = 0
    private set(value) {
      field = value
      changed(Property.ALTITUDE)
    }

  var velocity: Int = 0
    private set(value) {
      field = value
      changed(Property.VELOCITY)
    }

  var battery: Int? = null
    private set(value) {
      field = value
      changed(Property.BATTERY)
    }

  // From the most recent location message
  private var latestActivity: ContactActivity? = null
    set(value) {
      field = value
      changed(Property.ACTIVITY)
    }

  /** How the contact is moving, or null if that's unknown or their location is too old. */
  val activity: ContactActivity?
    get() = activityAt(System.currentTimeMillis() / 1000)

  fun activityAt(nowSeconds: Long): ContactActivity? = latestActivity?.takeUnless {
    ContactActivity.isStale(locationTimestamp, nowSeconds)
  }

  var geocodedLocation: String? = null
    private set(value) {
      field = value
      changed(Property.GEOCODED_LOCATION)
    }

  var inregions: List<String> = emptyList()
    private set(value) {
      field = value
      changed(Property.INREGIONS)
      changed(Property.IN_REGIONS_DISPLAY)
    }

  /** Comma-separated region names the contact is currently in, or null if not in any. */
  val inRegionsDisplay: String?
    get() = inregions.takeIf { it.isNotEmpty() }?.joinToString(", ")

  var trackerId: String = id.takeLast(2)
    private set(value) {
      field = value
      changed(Property.TRACKER_ID)
      changed(Property.DISPLAY_NAME)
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
