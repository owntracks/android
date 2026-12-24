package org.owntracks.android.services.worker

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkRequest
import androidx.work.impl.WorkManagerImpl
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.owntracks.android.preferences.Preferences

class SchedulerLocationPingTest {
  private val workManager: WorkManagerImpl = mock()
  private val context: Context = mock()
  private val preferences: Preferences = mock { on { ping } doReturn 30 }

  private fun scheduler(): Scheduler =
      mockStatic(WorkManagerImpl::class.java).use {
        it.`when`<WorkManagerImpl> { WorkManagerImpl.getInstance(any()) }.thenReturn(workManager)
        Scheduler(preferences, context)
      }

  @Test
  fun `scheduling the ping again updates the existing work rather than enqueueing it anew`() {
    val scheduler = scheduler()

    scheduler.scheduleLocationPing()
    scheduler.scheduleLocationPing()

    verify(workManager, never()).enqueue(any<WorkRequest>())
    verify(workManager, times(2))
        .enqueueUniquePeriodicWork(any(), eq(ExistingPeriodicWorkPolicy.UPDATE), any())
  }

  @Test
  fun `changing the ping preference updates the interval of the existing work`() {
    val scheduler = scheduler()
    whenever(preferences.ping).thenReturn(60)

    scheduler.onPreferenceChanged(setOf(Preferences::ping.name))

    val request = argumentCaptor<PeriodicWorkRequest>()
    verify(workManager)
        .enqueueUniquePeriodicWork(
            any(),
            eq(ExistingPeriodicWorkPolicy.UPDATE),
            request.capture(),
        )
    assertEquals(TimeUnit.MINUTES.toMillis(60), request.firstValue.workSpec.intervalDuration)
  }
}
