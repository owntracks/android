package org.owntracks.android.data.history

import android.database.sqlite.SQLiteException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import org.owntracks.android.di.ApplicationScope
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.preferences.Preferences
import timber.log.Timber

/**
 * What's known about where a contact was.
 *
 * @property points from both sources, oldest first, one per timestamp
 * @property recorder what the Recorder said, or null while still waiting for it
 */
data class History(val points: List<HistoryPoint>, val recorder: RecorderResult?)

/**
 * Where contacts have been. Combines the locations this device received, which work offline and
 * need no setup, with those in the Recorder, which also has what was published while this device
 * wasn't connected.
 */
@Singleton
class HistoryRepo
@Inject
constructor(
    private val dao: HistoryDao,
    private val recorderClient: RecorderClient,
    private val preferences: Preferences,
    @param:ApplicationScope private val scope: CoroutineScope,
) : Preferences.OnPreferenceChangeListener {
  @Volatile private var lastPruned = 0L

  init {
    preferences.registerOnPreferenceChangedListener(this)
  }

  override fun onPreferenceChanged(properties: Set<String>) {
    if (Preferences::historyRetentionDays.name in properties) {
      scope.launch { prune(nowSeconds()) }
    }
  }

  /**
   * Stores a location received from a contact. Never fails: history isn't worth losing a message.
   */
  suspend fun record(message: MessageLocation) {
    val now = nowSeconds()
    if (now - lastPruned >= PRUNE_INTERVAL_SECONDS) prune(now)
    val days = preferences.historyRetentionDays
    if (days <= 0 || message.timestamp < oldestToKeep(now, days)) return
    try {
      dao.insert(message.toHistoryEntity())
    } catch (e: SQLiteException) {
      Timber.e(e, "Unable to store location in history")
    }
  }

  private suspend fun prune(now: Long) {
    lastPruned = now
    try {
      val days = preferences.historyRetentionDays
      if (days <= 0) dao.deleteAll() else dao.deleteBefore(oldestToKeep(now, days))
    } catch (e: SQLiteException) {
      Timber.e(e, "Unable to prune history")
    }
  }

  /** Observes the half-open range [[from], [until]), in epoch seconds. */
  fun observe(topic: String, from: Long, until: Long): Flow<History> =
      combine(
          dao.observe(topic, from, until),
          flow {
            emit(null)
            emit(recorderClient.getLocations(topic, from, until))
          },
      ) { stored, recorder ->
        val fetched = (recorder as? RecorderResult.Success)?.points.orEmpty()
        History(
            // The Recorder's come first because, in HTTP mode, what it has is more complete
            (fetched.filter { it.timestamp in from..<until } + stored.map { it.toPoint() })
                .distinctBy { it.timestamp }
                .sortedBy { it.timestamp },
            recorder,
        )
      }

  private fun nowSeconds() = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis())

  private fun oldestToKeep(now: Long, days: Int) = now - TimeUnit.DAYS.toSeconds(days.toLong())

  private companion object {
    val PRUNE_INTERVAL_SECONDS = TimeUnit.HOURS.toSeconds(6)
  }
}
