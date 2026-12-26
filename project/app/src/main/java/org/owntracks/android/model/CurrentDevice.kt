package org.owntracks.android.model

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.owntracks.android.net.http.trackerIdTopic
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode

/**
 * Whether contact [contactId] is this device: whether it's what the endpoint calls us when it sends
 * our own messages back.
 */
fun Preferences.isCurrentDeviceContact(contactId: String): Boolean =
    when (mode) {
      ConnectionMode.MQTT -> contactId == pubTopicLocations
      ConnectionMode.HTTP -> {
        // The Recorder names us owntracks/<user>/<device>, lowercased, from the X-Limit-U and
        // X-Limit-D headers we send; the user comes from the URL first, as it does for them
        val user = url.toHttpUrlOrNull()?.username?.ifEmpty { null } ?: username
        contactId.equals("owntracks/$user/$deviceId", ignoreCase = true) ||
            contactId == trackerIdTopic(tid.value)
      }
    }
