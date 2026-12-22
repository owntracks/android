package org.owntracks.android.ui.sos

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.services.SosReason
import org.owntracks.android.services.SosState

/**
 * The SOS countdown, as in Life360: one tap anywhere (map button, app shortcut, Quick Settings tile)
 * opens it, it sends after [COUNTDOWN_MS] unless cancelled. "Send now" skips the wait. Cancelling
 * takes a slide, so a panicked tap can't undo it. Shows over the lock screen, without the map.
 */
@AndroidEntryPoint
class SosCountdownActivity : AppCompatActivity() {
  @Inject lateinit var sosState: SosState
  private var deadline = 0L
  private var job: Job? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (sosState.reason != null) return finish() // already sending: the map shows the banner
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      setShowWhenLocked(true)
      setTurnScreenOn(true)
    } else {
      @Suppress("DEPRECATION")
      window.addFlags(
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
      )
    }
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    setContentView(R.layout.ui_sos_countdown)
    if (intent.getBooleanExtra(EXTRA_DISCREET, false)) goDiscreet()
    // Survives rotation: count to the same moment
    deadline = savedInstanceState?.getLong(KEY_DEADLINE) ?: (SystemClock.elapsedRealtime() + COUNTDOWN_MS)

    val seconds = findViewById<TextView>(R.id.sosCountdownSeconds)
    findViewById<Button>(R.id.sosSendNow).setOnClickListener { send() }
    val slider = findViewById<SeekBar>(R.id.sosSlideToCancel)
    slider.setOnSeekBarChangeListener(
        object : SeekBar.OnSeekBarChangeListener {
          override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
            if (fromUser && progress >= bar.max) cancel()
          }

          override fun onStartTrackingTouch(bar: SeekBar) = Unit

          override fun onStopTrackingTouch(bar: SeekBar) {
            if (bar.progress < bar.max) bar.progress = 0 // not all the way: snap back
          }
        },
    )
    // Screen readers: a plain action instead of the slide
    ViewCompat.addAccessibilityAction(slider, getString(R.string.sosCancel)) { _, _ ->
      cancel()
      true
    }
    // Back doesn't cancel: in a panic it's too easy to hit. Only the slide does.
    onBackPressedDispatcher.addCallback(this) {}

    job =
        lifecycleScope.launch {
          var shown = -1L
          while (true) {
            val left = ((deadline - SystemClock.elapsedRealtime() + 999) / 1000).coerceAtLeast(0)
            if (left == 0L) return@launch send()
            if (left != shown) {
              shown = left
              seconds.text = left.toString()
              seconds.contentDescription = getString(R.string.sosCountdown, left.toInt())
            }
            delay(200)
          }
        }
  }

  /**
   * From the tile or the shortcut: a dark, plain screen instead of the full red one, so it doesn't
   * catch the eye of someone nearby. Same buttons, same timing.
   */
  private fun goDiscreet() {
    val dim = ContextCompat.getColor(this, R.color.tk_discreet_text)
    findViewById<android.view.View>(R.id.sosCountdownRoot).setBackgroundColor(android.graphics.Color.BLACK)
    listOf(R.id.sosCountdownTitle, R.id.sosCountdownSeconds, R.id.sosCountdownBodyText, R.id.sosSlideLabel).forEach {
      findViewById<TextView>(it).setTextColor(dim)
    }
    findViewById<com.google.android.material.button.MaterialButton>(R.id.sosSendNow).apply {
      setTextColor(dim)
      backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this@SosCountdownActivity, R.color.tk_discreet_surface))
    }
    findViewById<SeekBar>(R.id.sosSlideToCancel).apply {
      setBackgroundResource(R.drawable.tk_slide_track_discreet)
      thumb = ContextCompat.getDrawable(this@SosCountdownActivity, R.drawable.tk_slide_thumb_discreet)
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    outState.putLong(KEY_DEADLINE, deadline)
  }

  private fun send() {
    job?.cancel()
    if (sosState.reason == null) sosState.start(SosReason.MANUAL)
    finish()
  }

  private fun cancel() {
    job?.cancel()
    finish()
  }

  companion object {
    const val COUNTDOWN_MS = 10_000L
    private const val KEY_DEADLINE = "deadline"
    private const val EXTRA_DISCREET = "discreet"

    fun intent(context: Context, discreet: Boolean = false): Intent =
        Intent(context, SosCountdownActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_DISCREET, discreet)

    fun start(context: Context) = context.startActivity(intent(context))

    /** Long-press the app icon: "Send SOS". Registered from code so it follows the package (debug too). */
    fun publishShortcut(context: Context) {
      val shortcut =
          ShortcutInfoCompat.Builder(context, "sos")
              .setShortLabel(context.getString(R.string.sosShortcut))
              .setLongLabel(context.getString(R.string.sosShortcutLong))
              .setIcon(IconCompat.createWithResource(context, R.drawable.tk_shortcut_sos))
              .setIntent(intent(context, discreet = true).setAction(Intent.ACTION_VIEW))
              .build()
      ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
    }
  }
}
