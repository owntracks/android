package org.owntracks.android.support

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.core.graphics.scale
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.owntracks.android.di.CoroutineScopes
import timber.log.Timber

/** Makes a picture into a contact card's face: a small square PNG, base64-encoded. */
class ContactFaceEncoder
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    @param:CoroutineScopes.IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
  /** The face for the picture at [uri], or null if it can't be read as a picture. */
  suspend fun encode(uri: Uri): String? =
      withContext(ioDispatcher) {
        try {
          decode(uri)?.let(::square)?.let(::toBase64Png)
        } catch (e: Exception) {
          Timber.w(e, "Couldn't make a contact face from $uri")
          null
        }
      }

  /** Decodes the picture no bigger than we need, keeping its aspect ratio. */
  private fun decode(uri: Uri): Bitmap? =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        // ImageDecoder also turns photos the right way up, from their EXIF orientation
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) {
            decoder,
            info,
            _ ->
          val scale = DECODE_SIZE_PX.toFloat() / min(info.size.width, info.size.height)
          if (scale < 1) {
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
          }
          // A hardware bitmap can't be cropped and compressed
          decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
      } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
          BitmapFactory.decodeStream(it, null, bounds)
        }
        val shortSide = min(bounds.outWidth, bounds.outHeight)
        if (shortSide <= 0) {
          null
        } else {
          var sampleSize = 1
          while (shortSide / (sampleSize * 2) >= DECODE_SIZE_PX) sampleSize *= 2
          context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(
                it,
                null,
                BitmapFactory.Options().apply { inSampleSize = sampleSize },
            )
          }
        }
      }

  /** The middle square of [bitmap], at the face's size. */
  private fun square(bitmap: Bitmap): Bitmap {
    val side = min(bitmap.width, bitmap.height)
    return Bitmap.createBitmap(
            bitmap,
            (bitmap.width - side) / 2,
            (bitmap.height - side) / 2,
            side,
            side,
        )
        .scale(FACE_SIZE_PX, FACE_SIZE_PX)
  }

  @OptIn(ExperimentalEncodingApi::class)
  private fun toBase64Png(bitmap: Bitmap): String =
      ByteArrayOutputStream().use {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        Base64.encode(it.toByteArray())
      }

  companion object {
    /** The face's width and height: enough for the 48dp a contact's picture is shown at. */
    const val FACE_SIZE_PX = 128

    /** How small the picture's short side is decoded at, before it's scaled to the face. */
    private const val DECODE_SIZE_PX = FACE_SIZE_PX * 2
  }
}
