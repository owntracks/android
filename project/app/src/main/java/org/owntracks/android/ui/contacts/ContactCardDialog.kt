package org.owntracks.android.ui.contacts

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.owntracks.android.R

/** Test tags for the card editor. */
object ContactCardTestTags {
  const val NAME = "contactCardName"
  const val FACE = "contactCardFace"
}

/**
 * Edits our own card, the name and picture other clients show us with.
 *
 * @param encodeFace makes a picked picture into a card face, or null if it can't
 * @param onPublish called with the name and face to publish
 */
@Composable
fun ContactCardDialog(
    contact: ContactRow,
    encodeFace: suspend (Uri) -> String?,
    onPublish: (name: String, face: String?) -> Unit,
    onDismiss: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  var name by rememberSaveable { mutableStateOf(contact.cardName.orEmpty()) }
  var face by rememberSaveable { mutableStateOf(contact.face) }
  var encoding by rememberSaveable { mutableStateOf(false) }
  var pictureError by rememberSaveable { mutableStateOf(false) }
  val pickPicture =
      rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
          encoding = true
          pictureError = false
          scope.launch {
            val encoded = encodeFace(uri)
            if (encoded != null) face = encoded else pictureError = true
            encoding = false
          }
        }
      }

  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text(stringResource(R.string.contactCardTitle)) },
      text = {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(stringResource(R.string.contactCardDescription))
          Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Box(Modifier.size(FACE_PREVIEW_SIZE), contentAlignment = Alignment.Center) {
              if (encoding) CircularProgressIndicator() else FacePreview(face)
            }
            Column {
              TextButton(
                  onClick = {
                    pickPicture.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                  },
                  enabled = !encoding,
              ) {
                Text(stringResource(R.string.contactCardChoosePicture))
              }
              if (face != null) {
                TextButton(onClick = { face = null }, enabled = !encoding) {
                  Text(stringResource(R.string.contactCardRemovePicture))
                }
              }
            }
          }
          if (pictureError) {
            Text(
                stringResource(R.string.contactCardPictureError),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
          }
          OutlinedTextField(
              value = name,
              onValueChange = { name = it },
              label = { Text(stringResource(R.string.contactCardName)) },
              placeholder = { Text(contact.trackerId) },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag(ContactCardTestTags.NAME),
          )
        }
      },
      confirmButton = {
        TextButton(onClick = { onPublish(name, face) }, enabled = !encoding) {
          Text(stringResource(R.string.contactCardPublish))
        }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

/** The face being edited, or a placeholder if there's none or it can't be decoded. */
@Composable
private fun FacePreview(face: String?) {
  val image by produceState<ImageBitmap?>(null, face) { value = face?.let { decodeFace(it) } }
  image?.let {
    Image(
        bitmap = it,
        contentDescription = stringResource(R.string.contact_image),
        modifier =
            Modifier.size(FACE_PREVIEW_SIZE).clip(CircleShape).testTag(ContactCardTestTags.FACE),
    )
  }
      ?: Icon(
          Icons.Filled.AccountCircle,
          contentDescription = null,
          modifier = Modifier.size(FACE_PREVIEW_SIZE),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun decodeFace(face: String): ImageBitmap? =
    withContext(Dispatchers.Default) {
      runCatching { Base64.decode(face) }
          .getOrNull()
          ?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
          ?.asImageBitmap()
    }

private val FACE_PREVIEW_SIZE = 72.dp
