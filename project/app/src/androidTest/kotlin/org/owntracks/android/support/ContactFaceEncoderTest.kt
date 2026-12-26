package org.owntracks.android.support

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalEncodingApi::class)
class ContactFaceEncoderTest {
  private val context = getInstrumentation().targetContext
  private val encoder = ContactFaceEncoder(context, Dispatchers.IO)

  private fun file(name: String, write: (File) -> Unit) =
      File(context.cacheDir, name).also(write).let(Uri::fromFile)

  @Test
  fun a_picture_becomes_a_small_square_png() = runBlocking {
    val photo =
        file("face-test.jpg") { f ->
          f.outputStream().use {
            Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
                .apply { eraseColor(Color.RED) }
                .compress(Bitmap.CompressFormat.JPEG, 90, it)
          }
        }

    val bytes = Base64.decode(checkNotNull(encoder.encode(photo)))

    assertArrayEquals("PNG".toByteArray(), bytes.copyOfRange(1, 4))
    val face = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
    assertEquals(ContactFaceEncoder.FACE_SIZE_PX, face.width)
    assertEquals(ContactFaceEncoder.FACE_SIZE_PX, face.height)
  }

  @Test
  fun something_that_isnt_a_picture_makes_no_face() = runBlocking {
    val notAPicture = file("face-test.txt") { it.writeText("not a picture") }
    assertNull(encoder.encode(notAPicture))
  }
}
