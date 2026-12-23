package org.owntracks.android.ui.map.history

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import kotlin.math.roundToInt

/** How history looks, whichever map it's drawn on. */
class HistoryMarkers(private val resources: Resources, private val color: Int) {
  val lineColor: Int
    get() = color

  val lineWidth: Float
    get() = dp(5f)

  val dashLength: Float
    get() = dp(8f)

  /** Space to leave around a track when showing the whole of it. */
  val fitPadding: Int
    get() = dp(48f).roundToInt()

  /** A numbered stop. */
  fun stop(number: Int): Bitmap =
      circle(diameter = 24f, fill = color, outline = Color.WHITE) { canvas, size ->
        val text =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
              color = Color.WHITE
              textAlign = Paint.Align.CENTER
              textSize = dp(12f)
              isFakeBoldText = true
            }
        canvas.drawText(
            number.toString(),
            size / 2,
            size / 2 - (text.ascent() + text.descent()) / 2,
            text,
        )
      }

  /** Where they were at the time that's selected. */
  fun cursor(): Bitmap = circle(diameter = 20f, fill = Color.WHITE, outline = color)

  private fun circle(
      diameter: Float,
      fill: Int,
      outline: Int,
      content: (Canvas, Float) -> Unit = { _, _ -> },
  ): Bitmap {
    val size = dp(diameter)
    val outlineWidth = dp(if (fill == Color.WHITE) 5f else 2f)
    return createBitmap(size.roundToInt(), size.roundToInt()).also { bitmap ->
      val canvas = Canvas(bitmap)
      val paint = Paint(Paint.ANTI_ALIAS_FLAG)
      canvas.drawCircle(size / 2, size / 2, size / 2, paint.apply { color = outline })
      canvas.drawCircle(size / 2, size / 2, size / 2 - outlineWidth, paint.apply { color = fill })
      content(canvas, size)
    }
  }

  private fun dp(value: Float) = value * resources.displayMetrics.density
}
