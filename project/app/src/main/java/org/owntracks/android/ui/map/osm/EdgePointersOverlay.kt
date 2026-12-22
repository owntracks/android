package org.owntracks.android.ui.map.osm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.view.MotionEvent
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.Insets
import kotlin.math.atan2
import kotlin.math.min
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import org.owntracks.android.R
import org.owntracks.android.location.toGeoPoint
import org.owntracks.android.model.Contact
import org.owntracks.android.model.ContactStatus

/**
 * People who are off screen, shown as small bubbles on the map edge in their direction (Life360
 * style). Tapping one selects that person. Drawn in screen space, so map rotation doesn't matter;
 * the area covered by the bottom sheet (viewport padding) is excluded.
 */
class EdgePointersOverlay(
    context: Context,
    private val contacts: () -> Collection<Contact>,
    private val viewportPadding: () -> Insets,
    private val onTap: (String) -> Unit,
) : Overlay() {
  private val density = context.resources.displayMetrics.density
  private val radius = 18 * density
  private val inkColor = context.getColor(R.color.tk_ink)
  private val movingColor = context.getColor(R.color.tk_moving)
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.tk_paper) }
  private val ring =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
      }
  private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
  private val text =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkColor
        textAlign = Paint.Align.CENTER
        textSize = 13 * density
        typeface = ResourcesCompat.getFont(context, R.font.barlow_semi_condensed_bold)
      }
  private val arrow = Path()
  private val mapPoint = Point()
  private val screenPoint = Point()
  private var hits: List<Pair<RectF, String>> = emptyList()

  override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
    if (shadow) return
    val pad = viewportPadding()
    val margin = radius + 10 * density
    val box =
        RectF(
            pad.left + margin,
            pad.top + margin,
            mapView.width - pad.right - margin,
            mapView.height - pad.bottom - margin,
        )
    if (box.width() <= 0 || box.height() <= 0) return
    val cx = box.centerX()
    val cy = box.centerY()
    val projection = mapView.projection
    val newHits = mutableListOf<Pair<RectF, String>>()

    projection.save(canvas, false, false) // draw unrotated, in screen pixels
    for (contact in contacts()) {
      val latLng = contact.latLng ?: continue
      projection.toPixels(latLng.toGeoPoint(), mapPoint)
      projection.rotateAndScalePoint(mapPoint.x, mapPoint.y, screenPoint)
      val px = screenPoint.x.toFloat()
      val py = screenPoint.y.toFloat()
      if (box.contains(px, py)) continue
      // Pin to the edge along the ray from the visible centre towards the person
      val dx = px - cx
      val dy = py - cy
      val tx = if (dx != 0f) ((if (dx > 0) box.right else box.left) - cx) / dx else Float.MAX_VALUE
      val ty = if (dy != 0f) ((if (dy > 0) box.bottom else box.top) - cy) / dy else Float.MAX_VALUE
      val t = min(tx, ty)
      val x = cx + dx * t
      val y = cy + dy * t
      val color =
          if (ContactStatus.isDriving(contact.activity, contact.locationTimestamp)) movingColor
          else inkColor

      canvas.save()
      canvas.rotate(Math.toDegrees(atan2(dy, dx).toDouble()).toFloat(), x, y)
      arrow.reset()
      arrow.moveTo(x + radius + 8 * density, y)
      arrow.lineTo(x + radius - density, y - 6 * density)
      arrow.lineTo(x + radius - density, y + 6 * density)
      arrow.close()
      arrowPaint.color = color
      canvas.drawPath(arrow, arrowPaint)
      canvas.restore()

      canvas.drawCircle(x, y, radius, fill)
      ring.color = color
      canvas.drawCircle(x, y, radius, ring)
      canvas.drawText(contact.trackerId, x, y - (text.descent() + text.ascent()) / 2, text)
      newHits += RectF(x - radius, y - radius, x + radius, y + radius) to contact.id
    }
    projection.restore(canvas, false)
    hits = newHits
  }

  override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
    val id = hits.firstOrNull { it.first.contains(e.x, e.y) }?.second ?: return false
    onTap(id)
    return true
  }
}
