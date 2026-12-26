package org.owntracks.android.net.http

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.owntracks.android.model.Contact

/**
 * Keeps the battery level of the contact that's showing up to date in HTTP mode, where it's left
 * out of the locations we get. Asks once for each location, however often it's told to refresh.
 *
 * To be used from a single thread.
 */
class BatteryLookup(private val client: LastReportClient, private val scope: CoroutineScope) {
  private var job: Job? = null
  private var lookedUp: Pair<String, Long>? = null

  fun refresh(contact: Contact) {
    if (!contact.id.startsWith(HttpMessageProcessorEndpoint.HTTPTOPIC)) return
    if (contact.isBatteryCurrent) return
    val location = contact.id to contact.locationTimestamp
    if (location == lookedUp) return
    lookedUp = location
    job?.cancel()
    job = scope.launch { contact.setBatteryFromLookup(client.getBattery(contact.publishedTopic)) }
  }

  /** Allows asking again about a location that there was no battery level for. */
  fun reset() {
    lookedUp = null
  }
}
