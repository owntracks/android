package org.owntracks.android.ui.contacts

import android.net.Uri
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
import org.owntracks.android.model.isCurrentDeviceContact
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.services.MessageProcessor
import org.owntracks.android.support.ContactFaceEncoder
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
    /** The name on the contact's card, if they've sent one. */
    val cardName: String? = null,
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
    private val faceEncoder: ContactFaceEncoder,
    private val messageProcessor: MessageProcessor,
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

  /** Makes the picture at [uri] into a card face, or null if it can't be read as a picture. */
  suspend fun encodeFace(uri: Uri): String? = faceEncoder.encode(uri)

  /**
   * Publishes our card, so that other clients show us with [name] and [face], and shows it here on
   * [contactId], our own contact, at once rather than once it comes back from the endpoint.
   */
  fun publishCard(contactId: String, name: String, face: String?) {
    fun card() =
        MessageCard().apply {
          this.name = name.trim().ifEmpty { null }
          this.face = face
          trackerId = preferences.tid.value
        }
    messageProcessor.queueMessageForSending(card())
    viewModelScope.launch { contactsRepo.update(contactId, card()) }
  }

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
    return shown.values
        .map {
          ContactRow(
              id = it.id,
              displayName = it.displayName,
              location = it.inRegionsDisplay ?: it.geocodedLocation,
              locationTimestamp = it.locationTimestamp,
              face = it.face,
              trackerId = it.trackerId,
              cardName = it.name,
              isCurrentDevice = preferences.isCurrentDeviceContact(it.id),
          )
        }
        .sortedByDescending { it.locationTimestamp }
  }
}
