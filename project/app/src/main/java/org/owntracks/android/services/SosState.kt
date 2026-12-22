package org.owntracks.android.services

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.owntracks.android.model.messages.MessageLocation
import timber.log.Timber

enum class SosReason(val value: String) {
  MANUAL("manual"),
  CRASH("crash"),
  FALL("fall");

  companion object {
    fun fromValue(value: String?): SosReason? = entries.firstOrNull { it.value == value }
  }
}

/**
 * The sos fields an outgoing location carries: `sos: true` while active, a single `sos: false` (with
 * the reason that ended) once "I'm safe" is pressed, and nothing at all otherwise.
 *
 * @return (sos, reason), or null to omit both fields
 */
internal fun sosFields(active: SosReason?, ending: SosReason?): Pair<Boolean, SosReason>? =
    when {
      active != null -> true to active
      ending != null -> false to ending
      else -> null
    }

/**
 * Whether this device is in SOS. Persisted, so an SOS survives the app being killed or the phone
 * restarting, and only "I'm safe" ends it.
 */
@Singleton
class SosState
@Inject
constructor(@param:ApplicationContext private val context: Context) {
  private val prefs: SharedPreferences by lazy {
    context.getSharedPreferences("sos", Context.MODE_PRIVATE)
  }
  private val mutableActive by lazy {
    MutableStateFlow(SosReason.fromValue(prefs.getString(KEY_ACTIVE, null)))
  }

  /** The active SOS reason, or null */
  val active: StateFlow<SosReason?>
    get() = mutableActive

  val reason: SosReason?
    get() = mutableActive.value

  /** An SOS that has ended but whose `sos: false` has not been published yet */
  val pendingSafe: Boolean
    get() = prefs.getString(KEY_ENDING, null) != null

  @Synchronized
  fun start(reason: SosReason) {
    if (mutableActive.value != null) return
    Timber.w("SOS started: ${reason.value}")
    prefs.edit {
      putString(KEY_ACTIVE, reason.value)
      remove(KEY_ENDING)
    }
    mutableActive.value = reason
  }

  @Synchronized
  fun end() {
    val reason = mutableActive.value ?: return
    Timber.w("SOS ended by the user")
    prefs.edit {
      remove(KEY_ACTIVE)
      putString(KEY_ENDING, reason.value)
    }
    mutableActive.value = null
  }

  /** Adds the sos fields to an outgoing location, consuming a pending `sos: false`. */
  @Synchronized
  fun stamp(message: MessageLocation) {
    val ending = SosReason.fromValue(prefs.getString(KEY_ENDING, null))
    val (sos, reason) = sosFields(mutableActive.value, ending) ?: return
    message.sos = sos
    message.sosReason = reason.value
    if (!sos) prefs.edit { remove(KEY_ENDING) }
  }

  private companion object {
    const val KEY_ACTIVE = "active"
    const val KEY_ENDING = "ending"
  }
}
