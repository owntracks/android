package org.owntracks.android.ui.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.max
import kotlin.math.min
import org.owntracks.android.R

/** Pure step logic, kept apart so it can be unit tested. */
internal object TourSteps {
  /** Index of the first visible step after [from], or -1 when none is left. */
  fun next(visible: List<Boolean>, from: Int): Int =
      (from + 1 until visible.size).firstOrNull { visible[it] } ?: -1

  /** 1-based position of [index] among the visible steps, and how many are visible. */
  fun position(visible: List<Boolean>, index: Int): Pair<Int, Int> =
      visible.take(index + 1).count { it } to visible.count { it }
}

/**
 * First-run coach marks: a dim scrim with a padded cut-out around one control at a time, and a
 * card explaining it. Taps on the scrim are swallowed so nobody skips by accident.
 */
@SuppressLint("ViewConstructor")
class TourOverlay(
    context: Context,
    private val steps: List<Step>,
    private val onFinish: () -> Unit,
) : FrameLayout(context) {
  class Step(val target: () -> View?, @StringRes val title: Int, @StringRes val body: Int)

  private val dp = resources.displayMetrics.density
  private val hole = RectF()
  private val path = Path().apply { fillType = Path.FillType.EVEN_ODD }
  private val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(179, 0, 0, 0) }
  private val card = LayoutInflater.from(context).inflate(R.layout.tour_card, this, false)
  private val text = card.findViewById<View>(R.id.tourText)
  private val next = card.findViewById<Button>(R.id.tourNext)
  private val animate =
      Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
  private var index = -1
  private var done = false
  private val tracker = ViewTreeObserver.OnPreDrawListener { track(); true }

  init {
    setWillNotDraw(false)
    addView(card, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
    next.setOnClickListener { advance() }
    card.findViewById<View>(R.id.tourSkip).setOnClickListener { finish() }
  }

  fun show(parent: ViewGroup) {
    parent.addView(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    if (animate) {
      alpha = 0f
      animate().alpha(1f).setDuration(200)
    }
    advance()
  }

  fun finish() {
    if (done) return
    done = true
    onFinish()
    if (animate) animate().alpha(0f).setDuration(150).withEndAction { removeSelf() } else removeSelf()
  }

  private fun removeSelf() = (parent as? ViewGroup)?.removeView(this)

  // Re-checked on every step: the group button appears only once the server answers
  private fun visibility() = steps.map { it.target()?.let { v -> v.isShown && v.width > 0 } == true }

  private fun advance() {
    val visible = visibility()
    val i = TourSteps.next(visible, index)
    if (i < 0) return finish()
    index = i
    val (pos, total) = TourSteps.position(visible, i)
    card.findViewById<TextView>(R.id.tourTitle).setText(steps[i].title)
    card.findViewById<TextView>(R.id.tourBody).setText(steps[i].body)
    card.findViewById<TextView>(R.id.tourCount).text =
        context.getString(R.string.tour_step_count, pos, total)
    next.setText(if (TourSteps.next(visible, i) < 0) R.string.tour_done else R.string.tour_next)
    hole.setEmpty()
    track()
    next.requestFocus()
    text.post { text.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
  }

  /** Follows the target through rotation, inset changes and the sheet settling. */
  private fun track() {
    val target = steps.getOrNull(index)?.target?.invoke() ?: return
    val me = IntArray(2).also { getLocationInWindow(it) }
    val at = IntArray(2).also { target.getLocationInWindow(it) }
    val pad = 8 * dp
    val left = at[0] - me[0] - pad
    val top = at[1] - me[1] - pad
    val r = RectF(left, top, left + target.width + 2 * pad, top + target.height + 2 * pad)
    if (!r.intersect(0f, 0f, width.toFloat(), height.toFloat())) r.setEmpty()
    if (r != hole) {
      hole.set(r)
      invalidate()
    }
    placeCard()
  }

  private fun placeCard() {
    val insets = insets()
    val margin = 16 * dp
    val h = card.height
    val minY = insets.top + margin
    val maxY = max(minY, height - insets.bottom - margin - h)
    val y =
        when {
          height - insets.bottom - hole.bottom >= h + 2 * margin -> hole.bottom + margin
          hole.top - insets.top >= h + 2 * margin -> hole.top - margin - h
          else -> minY
        }.coerceIn(minY, maxY)
    if (card.y != y) card.y = y
  }

  private fun insets(): Insets =
      ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.systemBars())
          ?: Insets.NONE

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val insets = insets()
    card.layoutParams.width =
        min(
            (360 * dp).toInt(),
            MeasureSpec.getSize(widthMeasureSpec) - insets.left - insets.right - (32 * dp).toInt(),
        )
    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
  }

  override fun dispatchDraw(canvas: Canvas) {
    path.rewind()
    path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
    if (!hole.isEmpty) {
      // Small controls get a circle-ish pill, big areas (the sheet) a gently rounded rect
      val radius = if (max(hole.width(), hole.height()) < 100 * dp) min(hole.width(), hole.height()) / 2 else 16 * dp
      path.addRoundRect(hole, radius, radius, Path.Direction.CW)
    }
    canvas.drawPath(path, scrim)
    super.dispatchDraw(canvas)
  }

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent) = true

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    viewTreeObserver.addOnPreDrawListener(tracker)
  }

  override fun onDetachedFromWindow() {
    viewTreeObserver.removeOnPreDrawListener(tracker)
    super.onDetachedFromWindow()
  }
}
