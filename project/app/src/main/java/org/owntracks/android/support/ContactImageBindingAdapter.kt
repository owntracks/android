package org.owntracks.android.support

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.scale
import androidx.databinding.BindingAdapter
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.owntracks.android.R
import org.owntracks.android.model.Contact
import timber.log.Timber

class ContactImageBindingAdapter
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val memoryCache: ContactBitmapAndNameMemoryCache,
) {
  @BindingAdapter(value = ["contact", "coroutineScope"])
  fun ImageView.displayFaceInViewAsync(contact: Contact?, scope: CoroutineScope) {
    contact?.also { scope.launch(Dispatchers.Main) { setImageBitmap(getBitmapFromCache(it)) } }
  }

  private val faceDimensions = (48 * (context.resources.displayMetrics.densityDpi / 160f)).toInt()
  private val cacheMutex = Mutex()

  @OptIn(ExperimentalEncodingApi::class)
  suspend fun getBitmapFromCache(contact: Contact): Bitmap {
    Timber.v("Getting face bitmap for ${contact.id}")
    return withContext(Dispatchers.IO) {
      cacheMutex.withLock {
        val contactBitMapAndName = memoryCache[contact.id]

        if (
            contactBitMapAndName != null &&
                contactBitMapAndName is ContactBitmapAndName.CardBitmap &&
                contactBitMapAndName.bitmap != null
        ) {
          Timber.v("Returning face bitmap for ${contact.id} from cache")
          return@withContext contactBitMapAndName.bitmap
        }

        return@withContext contact.face?.run {
          // There's a base64 face pic. Decode and cache it.
          toByteArray()
              .run {
                try {
                  Base64.decode(this)
                } catch (e: IllegalArgumentException) {
                  Timber.d("Failed to decode base64 face pic for ${contact.id}")
                  null
                }
              }
              ?.run { BitmapFactory.decodeByteArray(this, 0, size) }
              ?.run {
                getRoundedShape(
                    this.scale(faceDimensions, faceDimensions),
                )
              }
              ?.also { bitmap ->
                memoryCache.put(
                    contact.id,
                    ContactBitmapAndName.CardBitmap(contact.displayName, bitmap),
                )
              }
        }
            ?: run {
              // No face pic. Generate a fallback bitmap and cache it.
              memoryCache[contact.id]?.run {
                if (
                    this is ContactBitmapAndName.TrackerIdBitmap &&
                        this.trackerId == contact.trackerId
                ) {
                  this.bitmap
                } else {
                  null
                }
              }
                  ?: run {
                    getFallbackBitmap(contact.trackerId, contact.id).also { bitmap ->
                      memoryCache.put(
                          contact.id,
                          ContactBitmapAndName.TrackerIdBitmap(contact.trackerId, bitmap),
                      )
                    }
                  }
            }
      }
    }
  }

  /** Trailkeep person marker: `tk_ink` disc with initials in `tk_paper`, Barlow Semi Condensed. */
  @Suppress("UNUSED_PARAMETER")
  private fun getFallbackBitmap(text: String, colorKey: String): Bitmap {
    val size = faceDimensions.toFloat()
    val bitmap = Bitmap.createBitmap(faceDimensions, faceDimensions, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = context.getColor(R.color.tk_ink)
    canvas.drawCircle(size / 2, size / 2, size / 2, paint)
    paint.color = context.getColor(R.color.tk_paper)
    paint.typeface = ResourcesCompat.getFont(context, R.font.barlow_semi_condensed_bold)
    paint.textSize = size * 0.4f
    paint.textAlign = Paint.Align.CENTER
    canvas.drawText(text, size / 2, size / 2 - (paint.descent() + paint.ascent()) / 2, paint)
    return bitmap
  }

  /**
   * The marker as drawn on the map: the face/initials bitmap plus a ring. `tk_moving` (3dp) when
   * the person is driving, otherwise `tk_paper` (2dp) so the marker reads on any tiles.
   */
  suspend fun getMarkerBitmap(contact: Contact): Bitmap {
    val face = getBitmapFromCache(contact)
    val density = context.resources.displayMetrics.density
    val driving = contact.activity == "vehicle"
    val ring = (if (driving) 3 else 2) * density
    val size = (face.width + 2 * ring).toInt()
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = context.getColor(if (driving) R.color.tk_moving else R.color.tk_paper)
    canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
    canvas.drawBitmap(face, ring, ring, null)
    return out
  }

  private fun getRoundedShape(bitmap: Bitmap): Bitmap {
    val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    val color = -0xbdbdbe
    val paint = Paint()
    val rect = Rect(0, 0, bitmap.width, bitmap.height)
    val rectF = RectF(rect)
    val roundPx = bitmap.width.toFloat()
    paint.isAntiAlias = true
    canvas.drawARGB(0, 0, 0, 0)
    paint.color = color
    canvas.drawRoundRect(rectF, roundPx, roundPx, paint)
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    canvas.drawBitmap(bitmap, rect, rect, paint)
    return output
  }

  private fun drawableToBitmap(drawable: Drawable): Bitmap {
    if (drawable is BitmapDrawable) {
      return drawable.bitmap
    }
    var width = drawable.intrinsicWidth
    width = if (width > 0) width else faceDimensions
    var height = drawable.intrinsicHeight
    height = if (height > 0) height else faceDimensions
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
  }
}
