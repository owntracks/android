package org.owntracks.android.services

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.bundleOf
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.owntracks.android.R
import org.owntracks.android.data.repos.ContactsRepoChange
import org.owntracks.android.model.Contact
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.ui.map.MapActivity
import org.owntracks.android.ui.sos.CrashAlertActivity
import timber.log.Timber

const val NOTIFICATION_CHANNEL_SOS = "sos_alerts"
const val NOTIFICATION_CHANNEL_CRASH_CHECK = "crash_check"
private const val NOTIFICATION_ID_FRIEND_SOS = 3
private const val NOTIFICATION_ID_CRASH_CHECK = 4

private fun Context.canPostNotifications() =
    (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) &&
        NotificationManagerCompat.from(this).areNotificationsEnabled()

/** Android 14+ lets the user (or the store) revoke full-screen intents; without, heads-up only */
private fun Context.canUseFullScreenIntent() =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
        getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

/**
 * The 30 second "Are you OK?" check after a detected crash or fall. Owns the countdown, the alarm and
 * the notification, so it runs whether or not [CrashAlertActivity] is on screen.
 */
@Singleton
class CrashAlert
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val sosState: SosState,
) {
  /** @param test from the debug crash test: everything as real, except no SOS is sent */
  data class Alert(val kind: ImpactKind, val deadlineElapsedMs: Long, val test: Boolean = false)

  private val mutableAlert = MutableStateFlow<Alert?>(null)
  val alert: StateFlow<Alert?>
    get() = mutableAlert

  private val handler = Handler(Looper.getMainLooper())
  private val timeout = Runnable { sendSosNow() }
  private var player: MediaPlayer? = null
  private var wakeLock: PowerManager.WakeLock? = null
  private val vibrator: Vibrator? by lazy {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
      context.getSystemService(Vibrator::class.java)
    }
  }

  /** Safe from any thread */
  fun show(kind: ImpactKind, test: Boolean = false) =
      handler.post {
        if (mutableAlert.value != null || sosState.reason != null) return@post
        Timber.w("Possible $kind detected, asking the user")
        mutableAlert.value = Alert(kind, SystemClock.elapsedRealtime() + COUNTDOWN_MS, test)
        // The countdown must finish even if the CPU wants to sleep
        wakeLock =
            context
                .getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "trailkeep:crashcheck")
                .apply { acquire(COUNTDOWN_MS + 5_000) }
        handler.postDelayed(timeout, COUNTDOWN_MS)
        startAlarm()
        postNotification(kind)
        // Works when the app is in the foreground; otherwise the full-screen intent opens it
        try {
          context.startActivity(dialogIntent())
        } catch (e: Exception) {
          Timber.w(e, "Could not open the crash check directly")
        }
      }

  fun imOk() = handler.post { stop() }

  fun sendSosNow() =
      handler.post {
        val alert = mutableAlert.value ?: return@post
        stop()
        if (alert.test) {
          Toast.makeText(context, R.string.crashTestWouldSend, Toast.LENGTH_LONG).show()
        } else {
          sosState.start(alert.kind.sosReason)
        }
      }

  private fun stop() {
    handler.removeCallbacks(timeout)
    mutableAlert.value = null
    player?.run {
      try {
        stop()
      } catch (_: IllegalStateException) {}
      release()
    }
    player = null
    vibrator?.cancel()
    wakeLock?.takeIf { it.isHeld }?.release()
    wakeLock = null
    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_CRASH_CHECK)
  }

  private fun startAlarm() {
    val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM) // alarm stream: sounds in silent mode
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    try {
      val uri =
          RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
              ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
      player =
          MediaPlayer().apply {
            setAudioAttributes(attributes)
            setDataSource(context, uri)
            isLooping = true
            prepare()
            start()
          }
    } catch (e: Exception) {
      Timber.e(e, "Could not play the crash alarm")
    }
    val pattern = longArrayOf(0, 800, 400)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0), attributes)
    } else {
      @Suppress("DEPRECATION") vibrator?.vibrate(pattern, 0)
    }
  }

  private fun dialogIntent() =
      Intent(context, CrashAlertActivity::class.java)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

  @SuppressLint("MissingPermission") // checked by canPostNotifications
  private fun postNotification(kind: ImpactKind) {
    if (!context.canPostNotifications()) return
    val open =
        PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_CRASH_CHECK,
            dialogIntent(),
            BackgroundService.UPDATE_CURRENT_INTENT_FLAGS,
        )
    NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_CRASH_CHECK)
        .setSmallIcon(R.drawable.ic_owntracks_80)
        .setContentTitle(context.getString(R.string.crashCheckTitle))
        .setContentText(
            context.getString(
                if (kind == ImpactKind.CRASH) R.string.crashCheckBodyCrash
                else R.string.crashCheckBodyFall,
            ),
        )
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setColor(context.getColor(R.color.tk_alert))
        .setOngoing(true)
        .setContentIntent(open)
        .apply { if (context.canUseFullScreenIntent()) setFullScreenIntent(open, true) }
        .build()
        .let { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_CRASH_CHECK, it) }
  }

  companion object {
    const val COUNTDOWN_MS = 10_000L
  }
}

/** Tells the user when someone they follow starts or ends an SOS. */
@Singleton
class FriendSosNotifier
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val preferences: Preferences,
) {
  private val inSos = mutableSetOf<String>()

  // shortcut: SOS state per friend lives in memory, so a friend still in SOS is announced again
  // after the app restarts or contacts are reloaded; persist the set if that proves noisy.
  @Synchronized
  fun onChange(change: ContactsRepoChange) {
    when (change) {
      is ContactsRepoChange.ContactAdded -> check(change.contact)
      is ContactsRepoChange.ContactLocationUpdated -> check(change.contact)
      is ContactsRepoChange.ContactRemoved -> inSos.remove(change.contact.id)
      is ContactsRepoChange.AllCleared -> inSos.clear()
      is ContactsRepoChange.ContactCardUpdated -> {}
    }
  }

  private fun check(contact: Contact) {
    if (contact.id == preferences.pubTopicLocations) return // our own location coming back
    if (contact.sos && inSos.add(contact.id)) {
      notify(
          contact,
          context.getString(
              when (contact.sosReason) {
                SosReason.CRASH.value -> R.string.friendSosTitleCrash
                SosReason.FALL.value -> R.string.friendSosTitleFall
                else -> R.string.friendSosTitle
              },
              contact.displayName,
          ),
          context.getString(R.string.friendSosBody),
          urgent = true,
      )
    } else if (!contact.sos && inSos.remove(contact.id)) {
      notify(contact, context.getString(R.string.friendSafeTitle, contact.displayName), null, false)
    }
  }

  @SuppressLint("MissingPermission") // checked by canPostNotifications
  private fun notify(contact: Contact, title: String, text: String?, urgent: Boolean) {
    if (!context.canPostNotifications()) return
    val open =
        PendingIntent.getActivity(
            context,
            contact.id.hashCode(),
            Intent(context, MapActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("_args", bundleOf(MapActivity.BUNDLE_KEY_CONTACT_ID to contact.id)),
            BackgroundService.UPDATE_CURRENT_INTENT_FLAGS,
        )
    NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_SOS)
        .setSmallIcon(R.drawable.ic_owntracks_80)
        .setContentTitle(title)
        .setContentText(text)
        .setAutoCancel(true)
        .setContentIntent(open)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .apply {
          if (urgent) {
            setColor(context.getColor(R.color.tk_alert))
            setPriority(NotificationCompat.PRIORITY_MAX)
            setCategory(NotificationCompat.CATEGORY_ALARM)
            if (context.canUseFullScreenIntent()) setFullScreenIntent(open, true)
          } else {
            setPriority(NotificationCompat.PRIORITY_DEFAULT)
          }
        }
        .build()
        // Same tag and id per person, so "is safe" replaces their SOS
        .let {
          NotificationManagerCompat.from(context).notify(contact.id, NOTIFICATION_ID_FRIEND_SOS, it)
        }
  }
}
