package org.owntracks.android.ui.contacts

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.owntracks.android.data.repos.ContactsRepo
import org.owntracks.android.data.repos.ContactsRepoChange
import org.owntracks.android.geocoding.GeocoderProvider
import org.owntracks.android.model.Contact
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.support.ContactImageBindingAdapter
import org.owntracks.android.test.ThresholdIdlingResourceInterface
import timber.log.Timber

/** One row of the contacts list. */
data class ContactRow(
    val id: String,
    val displayName: String,
    /** The regions the contact is in, else their geocoded location, else null. */
    val location: String?,
    val locationTimestamp: Long,
    /** With [trackerId], what the contact's image is drawn from. */
    val face: String?,
    val trackerId: String,
    /**
     * Whether this is the device the app is running on, seen through its own published locations.
     */
    val isCurrentDevice: Boolean = false,
)

@HiltViewModel
class ContactsViewModel
@Inject
constructor(
    private val contactsRepo: ContactsRepo,
    private val geocoderProvider: GeocoderProvider,
    private val preferences: Preferences,
    private val contactImages: ContactImageBindingAdapter,
    @param:Named("contactsActivityIdlingResource")
    private val contactsIdlingResource: ThresholdIdlingResourceInterface,
) : ViewModel() {
  /**
   * The contacts shown, kept here and changed only from repo events on the main thread, because the
   * repo's own map is changed from other threads.
   */
  private val shown: MutableMap<String, Contact> = contactsRepo.all.toMutableMap()

  private val mutableContacts = MutableStateFlow(rows())

  /** The contacts, most recently located first. */
  val contacts: StateFlow<List<ContactRow>> = mutableContacts.asStateFlow()

  init {
    // Geocode everyone now; after this it's done as their locations change
    shown.values.forEach(::refreshGeocode)
    viewModelScope.launch {
      contactsRepo.repoChangedEvent.collect {
        Timber.v("Received contactUpdatedEvent $it")
        when (it) {
          is ContactsRepoChange.ContactAdded -> {
            shown[it.contact.id] = it.contact
            refreshGeocode(it.contact)
          }
          is ContactsRepoChange.ContactLocationUpdated -> {
            shown[it.contact.id] = it.contact
            refreshGeocode(it.contact)
          }
          is ContactsRepoChange.ContactCardUpdated -> shown[it.contact.id] = it.contact
          is ContactsRepoChange.ContactRemoved -> shown.remove(it.contact.id)
          is ContactsRepoChange.AllCleared -> shown.clear()
        }
        publish()
        contactsIdlingResource.run { if (!isIdleNow) decrement() }
      }
    }
  }

  /** The contact's card picture, or one made from their tracker ID if they've no picture. */
  suspend fun image(row: ContactRow): ImageBitmap? =
      shown[row.id]?.let { contactImages.getBitmapFromCache(it).asImageBitmap() }

  private fun refreshGeocode(contact: Contact) {
    viewModelScope.launch {
      contact.geocode(geocoderProvider)
      publish()
    }
  }

  private fun publish() {
    mutableContacts.value = rows()
  }

  private fun rows(): List<ContactRow> {
    // A contact's ID is the topic it publishes to, so ours is the one we publish locations to
    val currentDeviceId = preferences.pubTopicLocations
    return shown.values
        .map {
          ContactRow(
              id = it.id,
              displayName = it.displayName,
              location = it.inRegionsDisplay ?: it.geocodedLocation,
              locationTimestamp = it.locationTimestamp,
              face = it.face,
              trackerId = it.trackerId,
              isCurrentDevice = it.id == currentDeviceId,
          )
        }
        .sortedByDescending { it.locationTimestamp }
  }
}
