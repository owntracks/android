package org.owntracks.android.ui.contacts

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.time.Instant
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.support.relativeTimeSpanString
import org.owntracks.android.ui.AppNavigationDrawer
import org.owntracks.android.ui.DrawerDestination
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

/** Test tags for the contacts list. */
object ContactsTestTags {
  const val LIST = "contactsList"

  /** Each row is tagged with this followed by its index in the list. */
  const val ROW_PREFIX = "contactRow_"
  const val NAME = "contactName"
  const val LOCATION = "contactLocation"
  const val LOCATION_DATE = "contactLocationDate"
  const val CURRENT_DEVICE = "contactCurrentDevice"
}

/**
 * The contacts list.
 *
 * @param loadImage loads a contact's picture; rows show none until it's loaded
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    contacts: List<ContactRow>,
    onNavigate: (DrawerDestination) -> Unit,
    onContactClick: (ContactRow) -> Unit,
    loadImage: suspend (ContactRow) -> ImageBitmap?,
    encodeFace: suspend (Uri) -> String?,
    onPublishCard: (contactId: String, name: String, face: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
  val drawerState = rememberDrawerState(DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  // The contact whose card is being edited, which can only be our own
  var editingCardOf by rememberSaveable { mutableStateOf<String?>(null) }

  AppNavigationDrawer(
      drawerState = drawerState,
      current = DrawerDestination.CONTACTS,
      onNavigate = onNavigate,
  ) {
    Scaffold(
        modifier = modifier,
        topBar = {
          TopAppBar(
              title = { Text(stringResource(R.string.title_activity_contacts)) },
              navigationIcon = {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                  Icon(
                      Icons.Filled.Menu,
                      contentDescription = stringResource(R.string.navigation_drawer_open),
                  )
                }
              },
              colors = ownTracksTopAppBarColors(),
          )
        },
    ) { padding ->
      if (contacts.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
          Text(stringResource(R.string.contactsListPlaceholder))
        }
      } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag(ContactsTestTags.LIST),
            contentPadding = padding,
        ) {
          itemsIndexed(contacts, key = { _, it -> it.id }) { index, contact ->
            ContactRowItem(
                contact = contact,
                loadImage = loadImage,
                onClick = {
                  if (contact.isCurrentDevice) editingCardOf = contact.id
                  else onContactClick(contact)
                },
                modifier = Modifier.testTag(ContactsTestTags.ROW_PREFIX + index),
            )
          }
        }
      }
    }
  }

  contacts
      .firstOrNull { it.id == editingCardOf }
      ?.let { contact ->
        ContactCardDialog(
            contact = contact,
            encodeFace = encodeFace,
            onPublish = { name, face ->
              editingCardOf = null
              onPublishCard(contact.id, name, face)
            },
            onDismiss = { editingCardOf = null },
        )
      }
}

@Composable
private fun ContactRowItem(
    contact: ContactRow,
    loadImage: suspend (ContactRow) -> ImageBitmap?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
  // The picture is drawn from the card's face, or the tracker ID if there's no face
  val image by
      produceState<ImageBitmap?>(null, contact.id, contact.face, contact.trackerId) {
        value = loadImage(contact)
      }
  ListItem(
      leadingContent = {
        Box(Modifier.size(40.dp)) {
          image?.let {
            Image(
                bitmap = it,
                contentDescription = stringResource(R.string.contact_image),
                modifier = Modifier.size(40.dp),
            )
          }
        }
      },
      headlineContent = {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
              contact.displayName,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f, fill = false).testTag(ContactsTestTags.NAME),
          )
          if (contact.isCurrentDevice) {
            Spacer(Modifier.width(8.dp))
            CurrentDeviceLabel()
          }
        }
      },
      supportingContent = {
        Text(
            contact.location ?: stringResource(R.string.na),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag(ContactsTestTags.LOCATION),
        )
      },
      // A contact we've only had a card from has no location, so no time for one
      trailingContent =
          contact.locationTimestamp
              .takeIf { it > 0 }
              ?.let {
                {
                  Text(
                      relativeTimeSpanString(Instant.ofEpochSecond(it)),
                      style = MaterialTheme.typography.labelSmall,
                      modifier = Modifier.testTag(ContactsTestTags.LOCATION_DATE),
                  )
                }
              },
      modifier = modifier.clickable(onClick = onClick),
  )
}

/** Marks the contact that's this device. */
@Composable
private fun CurrentDeviceLabel() {
  Surface(
      shape = MaterialTheme.shapes.small,
      color = MaterialTheme.colorScheme.secondaryContainer,
  ) {
    Text(
        stringResource(R.string.contactsListCurrentDevice),
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        modifier =
            Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                .testTag(ContactsTestTags.CURRENT_DEVICE),
    )
  }
}

@Preview
@Composable
private fun ContactsScreenPreview() {
  OwnTracksTheme {
    ContactsScreen(
        contacts =
            listOf(
                ContactRow(
                    "a",
                    "Alice",
                    "Home",
                    Instant.now().epochSecond,
                    null,
                    "al",
                    isCurrentDevice = true,
                ),
                ContactRow("b", "Bob", null, Instant.now().epochSecond - 86_400, null, "bo"),
            ),
        onNavigate = {},
        onContactClick = {},
        loadImage = { null },
        encodeFace = { null },
        onPublishCard = { _, _, _ -> },
    )
  }
}
