package org.owntracks.android.data.history

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeHistoryDao : HistoryDao {
  val rows = MutableStateFlow<List<HistoryEntity>>(emptyList())

  override suspend fun insert(entity: HistoryEntity) = rows.update { existing ->
    if (existing.any { it.topic == entity.topic && it.timestamp == entity.timestamp }) existing
    else existing + entity
  }

  override fun observe(topic: String, from: Long, until: Long): Flow<List<HistoryEntity>> =
      rows.map { rows ->
        rows.filter { it.topic == topic && it.timestamp in from..<until }.sortedBy { it.timestamp }
      }

  override suspend fun deleteOutside(from: Long, to: Long) = rows.update { rows ->
    rows.filter { it.timestamp in from..to }
  }

  override suspend fun deleteTopic(topic: String) = rows.update { rows ->
    rows.filter { it.topic != topic }
  }

  override suspend fun deleteAll() = rows.update { emptyList() }
}
