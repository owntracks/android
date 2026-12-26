package org.owntracks.android.data.history

import android.database.sqlite.SQLiteException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.owntracks.android.di.ApplicationScope
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode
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
  // Keeps a location from being stored just after it should have been deleted
  private val mutex = Mutex()
  private var source = currentSource()

  init {
    preferences.registerOnPreferenceChangedListener(this)
    scope.launch {
      while (true) {
        prune()
        delay(PRUNE_INTERVAL)
      }
    }
  }

  /**
   * Whose locations we're getting. On another server, or as another user, the same topic can be
   * somebody else.
   */
  private fun currentSource() = preferences.run {
    listOf(mode, if (mode == ConnectionMode.HTTP) url else host, username)
  }

  override fun onPreferenceChanged(properties: Set<String>) {
    // Importing a configuration reports everything in it as changed, even what's still the same
    val newSource = currentSource()
    if (newSource != source) {
      source = newSource
      scope.launch { forgetAll() }
    }
    if (Preferences::historyRetentionDays.name in properties) scope.launch { prune() }
  }

  /**
   * Stores a location received from a contact. Never fails: history isn't worth losing a message.
   */
  suspend fun record(message: MessageLocation) = change {
    if (preferences.historyRetentionDays > 0 && message.timestamp in timesToKeep()) {
      insert(message.toHistoryEntity())
    }
  }

  /** Deletes everything stored for one contact. */
  suspend fun forget(topic: String) = change { deleteTopic(topic) }

  /** Deletes everything stored for all contacts. */
  suspend fun forgetAll() = change { deleteAll() }

  private suspend fun prune() = change {
    if (preferences.historyRetentionDays <= 0) deleteAll()
    else timesToKeep().run { deleteOutside(first, last) }
  }

  private suspend fun change(block: suspend HistoryDao.() -> Unit) {
    try {
      mutex.withLock { dao.block() }
    } catch (e: SQLiteException) {
      Timber.e(e, "Unable to change stored history")
    }
  }

  /** Observes the half-open range [[from], [until]), in epoch seconds. */
  fun observe(topic: String, from: Long, until: Long): Flow<History> =
      combine(
          dao.observe(topic, maxOf(from, timesToKeep().first), until),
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

  /**
   * Leaves some room for clocks that are ahead. Later than that is a mistake, and never expires.
   */
  private fun timesToKeep(): LongRange {
    val now = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis())
    val days = preferences.historyRetentionDays.toLong()
    return now - TimeUnit.DAYS.toSeconds(days)..now + TimeUnit.DAYS.toSeconds(1)
  }

  private companion object {
    val PRUNE_INTERVAL = 6.hours
  }
}
