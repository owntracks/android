package org.owntracks.android.data.history

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {
  @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(entity: HistoryEntity)

  /** Points in the half-open range [[from], [until]), oldest first. */
  @Query(
      "SELECT * FROM history WHERE topic = :topic AND timestamp >= :from AND timestamp < :until " +
          "ORDER BY timestamp",
  )
  fun observe(topic: String, from: Long, until: Long): Flow<List<HistoryEntity>>

  @Query("DELETE FROM history WHERE timestamp < :from OR timestamp > :to")
  suspend fun deleteOutside(from: Long, to: Long)

  @Query("DELETE FROM history WHERE topic = :topic") suspend fun deleteTopic(topic: String)

  @Query("DELETE FROM history") suspend fun deleteAll()
}

@Database(entities = [HistoryEntity::class], version = 1)
abstract class HistoryDatabase : RoomDatabase() {
  abstract fun historyDao(): HistoryDao
}

@InstallIn(SingletonComponent::class)
@Module
object HistoryModule {
  @Provides
  @Singleton
  fun provideHistoryDao(@ApplicationContext context: Context): HistoryDao =
      Room.databaseBuilder(context, HistoryDatabase::class.java, "history").build().historyDao()
}
