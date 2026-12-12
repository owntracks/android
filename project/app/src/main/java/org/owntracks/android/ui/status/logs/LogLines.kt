package org.owntracks.android.ui.status.logs

import org.owntracks.android.logging.LogEntry

/** A shown log entry. [id] is unique among the entries a [LogLines] has held. */
data class LogRow(val id: Long, val entry: LogEntry)

/** The most recent log entries, and the rows of those that [filter] shows. */
class LogLines(private val maxEntries: Int, filter: LogFilter) {
  private val entries = ArrayDeque<LogRow>()
  private val mutableRows = ArrayDeque<LogRow>()
  private var nextId = 0L

  val rows: List<LogRow> = mutableRows

  /** Whether there are log entries, but [filter] hides all of them. */
  val allEntriesHidden: Boolean
    get() = entries.isNotEmpty() && mutableRows.isEmpty()

  var filter: LogFilter = filter
    set(value) {
      field = value
      mutableRows.clear()
      mutableRows.addAll(entries.filter { value.matches(it.entry) })
    }

  fun add(logEntry: LogEntry) {
    if (entries.size == maxEntries && filter.matches(entries.removeFirst().entry)) {
      mutableRows.removeFirst()
    }
    val row = LogRow(nextId++, logEntry)
    entries.addLast(row)
    if (filter.matches(logEntry)) {
      mutableRows.addLast(row)
    }
  }

  fun clear() {
    entries.clear()
    mutableRows.clear()
  }
}
