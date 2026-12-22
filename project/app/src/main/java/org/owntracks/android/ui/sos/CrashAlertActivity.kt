package org.owntracks.android.ui.sos

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.services.CrashAlert
import org.owntracks.android.services.ImpactKind
import timber.log.Timber

/** "Are you OK?" after a detected crash or fall. Shown over the lock screen. */
@AndroidEntryPoint
class CrashAlertActivity : AppCompatActivity() {
  @Inject lateinit var crashAlert: CrashAlert

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      setShowWhenLocked(true)
      setTurnScreenOn(true)
    } else {
      @Suppress("DEPRECATION")
      window.addFlags(
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
              WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
      )
    }
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    setContentView(R.layout.ui_crash_alert)

    val countdown = findViewById<TextView>(R.id.crashAlertCountdown)
    val body = findViewById<TextView>(R.id.crashAlertBody)
    findViewById<Button>(R.id.crashAlertImOk).setOnClickListener { crashAlert.imOk() }
    findViewById<Button>(R.id.crashAlertSendNow).setOnClickListener { crashAlert.sendSosNow() }
    // Opens the dialer with no number; Trailkeep never places a call itself
    findViewById<Button>(R.id.crashAlertCall).setOnClickListener {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
      }
      try {
        startActivity(Intent(Intent.ACTION_DIAL))
      } catch (e: ActivityNotFoundException) {
        Timber.w(e, "No dialer")
      }
    }
    // Back must not dismiss it unanswered: only the buttons (or the countdown) do
    onBackPressedDispatcher.addCallback(this) {}

    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        crashAlert.alert.collectLatest { alert ->
          if (alert == null) {
            finish()
            return@collectLatest
          }
          val text =
              getString(
                  if (alert.kind == ImpactKind.CRASH) R.string.crashCheckBodyCrash
                  else R.string.crashCheckBodyFall,
              )
          body.text = if (alert.test) getString(R.string.crashTestBody, text) else text
          var shown = -1L
          while (true) {
            val left =
                ((alert.deadlineElapsedMs - SystemClock.elapsedRealtime() + 999) / 1000)
                    .coerceAtLeast(0)
            if (left != shown) {
              shown = left
              countdown.text = left.toString()
              countdown.contentDescription =
                  getString(R.string.crashCheckSecondsLeft, left.toInt())
            }
            delay(200)
          }
        }
      }
    }
  }
}
