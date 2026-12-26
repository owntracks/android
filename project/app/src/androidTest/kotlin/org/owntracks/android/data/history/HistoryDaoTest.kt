package org.owntracks.android.data.history

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryDaoTest {
  private val database =
      Room.inMemoryDatabaseBuilder(
              ApplicationProvider.getApplicationContext<Context>(),
              HistoryDatabase::class.java,
          )
          .build()
  private val dao = database.historyDao()

  @After fun close() = database.close()

  private suspend fun insert(topic: String, vararg timestamps: Long) = timestamps.forEach {
    dao.insert(HistoryEntity(topic, it, 1.0, 2.0, 5, 0, null))
  }

  private suspend fun timestamps(topic: String, from: Long = 0, until: Long = 1000) =
      dao.observe(topic, from, until).first().map { it.timestamp }

  @Test
  fun pointsAreStoredOnceAndReadInOrderFromAHalfOpenRange() = runBlocking {
    insert("jane", 300, 100, 200, 200)
    assertEquals(listOf(100L, 200L, 300L), timestamps("jane"))
    assertEquals(listOf(100L, 200L), timestamps("jane", 100, 300))
  }

  @Test
  fun deletingLeavesWhatWasNotAskedFor() = runBlocking {
    insert("jane", 100, 200, 300, 400)
    insert("joe", 200)
    dao.deleteOutside(200, 300)
    assertEquals(listOf(200L, 300L), timestamps("jane"))
    dao.deleteTopic("jane")
    assertEquals(emptyList<Long>(), timestamps("jane"))
    assertEquals(listOf(200L), timestamps("joe"))
    dao.deleteAll()
    assertEquals(emptyList<Long>(), timestamps("joe"))
  }
}
