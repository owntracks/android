package org.owntracks.android.data.history

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.preferences.Preferences

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryRepoTest {
  private val dao = FakeHistoryDao()
  private val recorderClient = mock<RecorderClient>()
  private val preferences = mock<Preferences> { on { historyRetentionDays } doReturn 30 }
  private val now = System.currentTimeMillis() / 1000

  private fun TestScope.repo() = HistoryRepo(dao, recorderClient, preferences, backgroundScope)

  private fun location(tst: Long, topic: String = TOPIC, bodyTopic: String = "") =
      MessageLocation().apply {
        this.topic = topic
        visibleTopic = bodyTopic
        timestamp = tst
        latitude = 1.0
        longitude = 2.0
        trackerId = "ja"
      }

  @Test
  fun `a redelivered location is only stored once`() = runTest {
    val repo = repo()
    repeat(2) { repo.record(location(now)) }
    assertEquals(1, dao.rows.value.size)
  }

  @Test
  fun `locations past their retention are neither stored nor kept`() = runTest {
    dao.insert(location(now - 31 * DAY).toHistoryEntity())
    repo().record(location(now - 40 * DAY))
    assertEquals(emptyList<HistoryEntity>(), dao.rows.value)
  }

  @Test
  fun `turning retention off deletes what's stored and stores nothing more`() =
      runTest(UnconfinedTestDispatcher()) {
        val repo = repo()
        repo.record(location(now))
        whenever(preferences.historyRetentionDays).doReturn(0)
        repo.onPreferenceChanged(setOf("historyRetentionDays"))
        testScheduler.runCurrent()
        assertEquals(emptyList<HistoryEntity>(), dao.rows.value)
        repo.record(location(now + 1))
        assertEquals(emptyList<HistoryEntity>(), dao.rows.value)
      }

  @Test
  fun `over HTTP the topic comes from the body, over MQTT it can't be spoofed`() {
    assertEquals(
        "owntracks/jane/phone",
        location(1, "owntracks/http/ja", "owntracks/jane/phone").historyTopic(),
    )
    assertEquals(TOPIC, location(1, TOPIC, "owntracks/someone/else").historyTopic())
  }

  @Test
  fun `shows what's stored straight away, then adds what the recorder has`() = runTest {
    whenever(recorderClient.getLocations(any(), any(), any()))
        .thenReturn(
            RecorderResult.Success(
                listOf(HistoryPoint(200, 5.0, 5.0), HistoryPoint(100, 9.0, 9.0)),
            ),
        )
    dao.insert(location(200).toHistoryEntity())
    dao.insert(location(300).toHistoryEntity())
    val (first, second) = repo().observe(TOPIC, 0, 1000).take(2).toList()
    assertNull(first.recorder)
    assertEquals(listOf(200L, 300L), first.points.map { it.timestamp })
    assertEquals(listOf(100L, 200L, 300L), second.points.map { it.timestamp })
    assertEquals(HistoryPoint(200, 5.0, 5.0), second.points[1])
  }

  private companion object {
    const val TOPIC = "owntracks/jane/phone"
    const val DAY = 86400L
  }
}
