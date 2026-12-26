package org.owntracks.android.ui.contacts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyBlocking
import org.owntracks.android.data.repos.ContactsRepo
import org.owntracks.android.data.repos.ContactsRepoChange
import org.owntracks.android.geocoding.GeocoderProvider
import org.owntracks.android.model.Contact
import org.owntracks.android.model.messages.MessageBase
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.preferences.InMemoryPreferencesStore
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.preferences.types.StringMaxTwoAlphaNumericChars
import org.owntracks.android.services.MessageProcessor
import org.owntracks.android.test.NoopThresholdIdlingResource
import org.owntracks.android.test.SimpleIdlingResource

@OptIn(ExperimentalCoroutinesApi::class)
class ContactsViewModelTest {
  private val testDispatcher = StandardTestDispatcher()
  private val repoEvents = MutableSharedFlow<ContactsRepoChange>()
  private val testContacts = (1..5).associate { "testContact$it" to Contact("testContact$it") }

  private val mockContactsRepo: ContactsRepo = mock {
    on { all } doReturn testContacts
    on { repoChangedEvent } doReturn repoEvents
  }
  // Our location topic is owntracks/me/phone
  private val preferences =
      Preferences(InMemoryPreferencesStore(), SimpleIdlingResource("mock", true)).apply {
        mode = ConnectionMode.MQTT
        username = "me"
        deviceId = "phone"
        tid = StringMaxTwoAlphaNumericChars("mp")
      }
  private val mockMessageProcessor: MessageProcessor = mock()
  private val mockGeocoderProvider: GeocoderProvider = mock {
    onBlocking { resolve(any()) } doReturn "Somewhere"
  }

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun viewModel() =
      ContactsViewModel(
          mockContactsRepo,
          mockGeocoderProvider,
          preferences,
          mock(),
          mock(),
          mockMessageProcessor,
          NoopThresholdIdlingResource(),
      )

  private fun locatedContact(id: String, timestamp: Long) =
      Contact(id).apply {
        setLocationFromMessageLocation(
            MessageLocation().apply {
              latitude = 51.0
              longitude = 0.0
              this.timestamp = timestamp
              trackerId = id.take(2)
            },
        )
      }

  @Test
  fun `Contacts ViewModel outputs full list of contacts to view`() {
    assertEquals(5, viewModel().contacts.value.size)
  }

  @Test
  fun `added contacts are listed most recently located first, with their geocoded location`() =
      runTest(testDispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        repoEvents.emit(ContactsRepoChange.ContactAdded(locatedContact("older", 100)))
        repoEvents.emit(ContactsRepoChange.ContactAdded(locatedContact("newer", 200)))
        advanceUntilIdle()

        val rows = viewModel.contacts.value
        assertEquals(7, rows.size)
        assertEquals(listOf("newer", "older"), rows.take(2).map { it.id })
        assertEquals("Somewhere", rows.first().location)
      }

  @Test
  fun `only the contact publishing on our location topic is marked as this device`() =
      runTest(testDispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        repoEvents.emit(ContactsRepoChange.ContactAdded(locatedContact("owntracks/me/phone", 100)))
        advanceUntilIdle()

        assertEquals(
            listOf("owntracks/me/phone"),
            viewModel.contacts.value.filter { it.isCurrentDevice }.map { it.id },
        )
      }

  @Test
  fun `publishing our card sends it and shows it on our own contact`() =
      runTest(testDispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.publishCard("owntracks/me/phone", "  Me  ", "aGVsbG8=")
        advanceUntilIdle()

        val sent = argumentCaptor<MessageBase>()
        verify(mockMessageProcessor).queueMessageForSending(sent.capture())
        val card = sent.firstValue as MessageCard
        assertEquals("Me", card.name)
        assertEquals("aGVsbG8=", card.face)
        assertEquals("mp", card.trackerId)
        verifyBlocking(mockContactsRepo) {
          update(eq("owntracks/me/phone"), argThat<MessageCard> { name == "Me" })
        }
      }

  @Test
  fun `publishing a blank name sends a card with no name, so we're shown by tracker ID`() =
      runTest(testDispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.publishCard("owntracks/me/phone", "   ", null)
        advanceUntilIdle()

        val sent = argumentCaptor<MessageBase>()
        verify(mockMessageProcessor).queueMessageForSending(sent.capture())
        assertNull((sent.firstValue as MessageCard).name)
      }

  @Test
  fun `clearing the repo empties the list`() =
      runTest(testDispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        repoEvents.emit(ContactsRepoChange.AllCleared)
        advanceUntilIdle()

        assertEquals(emptyList<ContactRow>(), viewModel.contacts.value)
      }
}
