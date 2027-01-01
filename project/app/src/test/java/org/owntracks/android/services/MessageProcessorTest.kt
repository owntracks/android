package org.owntracks.android.services

import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import dagger.Lazy
import java.io.File
import java.security.KeyStore
import java.util.Collections
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.owntracks.android.data.repos.AsyncDeQueue
import org.owntracks.android.data.repos.ContactsRepo
import org.owntracks.android.data.repos.EndpointStateRepo
import org.owntracks.android.data.repos.ToursRepo
import org.owntracks.android.model.CommandAction
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageBase
import org.owntracks.android.model.messages.MessageCmd
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.model.messages.MessageRequest
import org.owntracks.android.model.messages.MessageTransition
import org.owntracks.android.model.messages.Tour
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.services.worker.Scheduler
import org.owntracks.android.test.IdlingResourceWithData
import org.owntracks.android.test.SimpleIdlingResource
import org.owntracks.android.test.ThresholdIdlingResourceInterface

/**
 * Tests for the lifecycle of [MessageProcessor]'s outbound sender loop.
 *
 * [MessageProcessor] is a `@Singleton`, but the `BackgroundService` that drives it is not: the
 * service can be destroyed and recreated while the process survives. `onDestroy` cancels the sender
 * loop via [MessageProcessor.stopSendingMessages], so every subsequent service start has to re-arm
 * it. Failing to do so is what left users with a queue growing for hours and nothing ever published
 * until the app was force-stopped (see issue #2294).
 *
 * The loop itself is private, so these tests observe it through the queue: a live loop parks in
 * [AsyncDeQueue.awaitMessage] waiting for work, so reaching that call is the signal that the loop
 * is running.
 *
 * Every detector must be armed *before* the action that's expected to trigger it, never after:
 * `awaitMessage` is called once per loop start and then parks forever on an empty channel, so a
 * detector armed too late can miss a loop that reaches it first on its own dispatcher thread —
 * nothing will ever call `awaitMessage` again to satisfy a detector that showed up afterwards. This
 * bit the setup steps in several tests here, not just the assertion under test, because a lost race
 * in setup still fails the test — just with a less obvious message.
 */
class MessageProcessorTest {

  /**
   * A queue that never yields a message, so a running loop parks in [awaitMessage] exactly as it
   * does against a real empty queue, and reports when it gets there.
   */
  private class LoopDetectingQueue : AsyncDeQueue {
    override val queueSize: StateFlow<Int> = MutableStateFlow(0)

    /** Never receives anything; parks the caller until it is cancelled. */
    private val neverAnyMessages = Channel<MessageBase>()

    @Volatile private var loopReachedAwait: CompletableDeferred<Unit>? = null

    /**
     * Arms a fresh detector. Awaiting the returned deferred completes once a sender loop reaches
     * [awaitMessage]; it timing out means no loop is running.
     */
    fun armLoopDetector(): CompletableDeferred<Unit> =
        CompletableDeferred<Unit>().also { loopReachedAwait = it }

    override suspend fun awaitMessage(): MessageBase {
      loopReachedAwait?.complete(Unit)
      return neverAnyMessages.receive()
    }

    override suspend fun initialize(legacyStoragePath: File) {}

    override suspend fun enqueue(message: MessageBase): Boolean = true

    override suspend fun requeue(message: MessageBase): Boolean = true

    override suspend fun dequeue(): MessageBase? = null

    override fun signalMessageAvailable() {}

    override suspend fun size(): Int = 0

    override suspend fun clear() {}

    override fun close() {}
  }

  /*
  A real multi-threaded dispatcher rather than an unconfined test one. Under UnconfinedTestDispatcher
  the nested `scope.launch` inside loadOutgoingMessageProcessor runs on the enclosing coroutine's
  unconfined event loop, so a failure there propagates into its caller instead of going to the
  scope's handler — which is not how these independently-dispatched jobs behave in the app. The
  tests here are about liveness rather than ordering, and each one waits on an outcome with a
  timeout, so real dispatch costs nothing in determinism.
   */
  private val testDispatcher = Dispatchers.Default

  // SupervisorJob + a swallowing handler mirrors the real application scope. Activating an endpoint
  // against mocked Preferences throws, which is deliberate: the sender loop is supposed to run
  // regardless of whether the endpoint came up, and these tests assert exactly that.
  private val testScope =
      CoroutineScope(SupervisorJob() + testDispatcher + CoroutineExceptionHandler { _, _ -> })

  private lateinit var queue: LoopDetectingQueue
  private val toursRepo = ToursRepo()
  private lateinit var applicationContext: Context
  private lateinit var messageProcessor: MessageProcessor

  @Before
  fun setUp() {
    queue = LoopDetectingQueue()
    applicationContext = mock<Context> { on { filesDir } doReturn File("/tmp") }
    messageProcessor = buildMessageProcessor()
  }

  private fun buildMessageProcessor(contactsRepo: ContactsRepo = mock {}) =
      MessageProcessor(
          applicationContext = applicationContext,
          contactsRepo = contactsRepo,
          preferences = mock { on { mode } doReturn ConnectionMode.HTTP },
          waypointsRepo = mock {},
          toursRepo = toursRepo,
          parser = mock<Parser> {},
          scheduler = mock<Scheduler> {},
          endpointStateRepo = EndpointStateRepo(),
          outgoingQueueIdlingResource =
              mock<ThresholdIdlingResourceInterface> { on { isIdleNow } doReturn true },
          importConfigurationIdlingResource = SimpleIdlingResource("import", true),
          messageReceivedIdlingResource = mock<IdlingResourceWithData<MessageBase>> {},
          caKeyStore = KeyStore.getInstance(KeyStore.getDefaultType()).also { it.load(null) },
          locationProcessorLazy = mock<Lazy<LocationProcessor>> {},
          ioDispatcher = testDispatcher,
          scope = testScope,
          mqttConnectionIdlingResource = SimpleIdlingResource("mqtt", true),
          outgoingQueue = queue,
      )

  /** Fails the test if no sender loop reaches [AsyncDeQueue.awaitMessage] in time. */
  private fun assertLoopRunning(detector: CompletableDeferred<Unit>, message: String) =
      runBlocking {
        assertNotNull(message, withTimeoutOrNull(TIMEOUT) { detector.await() })
      }

  /**
   * Gets a sender loop running with nothing left in flight, for tests about what happens to it
   * next.
   *
   * Deliberately not [MessageProcessor.initialize], which returns before its background coroutine
   * has finished. That coroutine starts the loop part way through [MessageProcessor.reconnect] and
   * tries to start it again at the very end, so stopping the loop as soon as it's seen running can
   * let that second start land after the stop, bringing back a loop the test thinks is dead.
   * [MessageProcessor.initializeAndReconnect] does the same work but only returns once it's done,
   * and leaves the processor initialized, so a later `initialize()` still takes the re-arming path.
   */
  private fun startLoopAndSettle() {
    val detector = queue.armLoopDetector()
    runBlocking { messageProcessor.initializeAndReconnect() }
    assertLoopRunning(detector, "sender loop should be running after initializeAndReconnect")
  }

  @Test
  fun `initialize starts the outbound sender loop`() {
    val detector = queue.armLoopDetector()

    messageProcessor.initialize()

    assertLoopRunning(detector, "sender loop should be running after initialize")
  }

  @Test
  fun `stopSendingMessages stops the outbound sender loop`() {
    startLoopAndSettle()

    messageProcessor.stopSendingMessages()

    // A fresh detector must not fire: nothing should be re-entering awaitMessage any more.
    val detector = queue.armLoopDetector()
    runBlocking {
      assertNull(
          "sender loop should be stopped",
          withTimeoutOrNull(SETTLE) { detector.await() },
      )
    }
  }

  /**
   * The regression test for issue #2294. Before the fix, `initialized` was a one-shot flag that was
   * never reset, so the second `initialize()` was a complete no-op and the loop stayed dead for the
   * remaining life of the process.
   */
  @Test
  fun `initialize re-arms the sender loop after the background service is destroyed and recreated`() {
    startLoopAndSettle() // service starts

    messageProcessor.stopSendingMessages() // BackgroundService.onDestroy

    val detector = queue.armLoopDetector()
    messageProcessor.initialize() // service is recreated within the surviving process

    assertLoopRunning(detector, "sender loop should have been re-armed by the second initialize")
  }

  /** Whatever triggered the reconnect, the queue still needs something alive to drain it. */
  @Test
  fun `reconnect re-arms the sender loop`() {
    startLoopAndSettle()

    messageProcessor.stopSendingMessages()

    val detector = queue.armLoopDetector()
    runBlocking { messageProcessor.reconnect() }

    assertLoopRunning(detector, "sender loop should have been re-armed by reconnect")
  }

  /**
   * The loop guards itself with a mutex so that concurrent starts cannot produce two loops racing
   * for the same queue. Repeated starts must therefore be harmless no-ops rather than duplicates.
   */
  @Test
  fun `repeated initialize calls do not start a second loop`() {
    val startDetector = queue.armLoopDetector()
    messageProcessor.initialize()
    assertLoopRunning(startDetector, "sender loop should be running after initialize")

    // Already-running loop is parked in awaitMessage; a second loop would have to call it again.
    val detector = queue.armLoopDetector()
    messageProcessor.initialize()
    messageProcessor.initialize()

    runBlocking {
      assertNull(
          "a second sender loop should not have been started",
          withTimeoutOrNull(SETTLE) { detector.await() },
      )
    }
  }

  /**
   * The watchdog asks this on every run, including in HTTP mode where there is no persistent
   * connection to check. Reporting unhealthy there would have it reconnect an endpoint that was
   * never connected in the first place, every fifteen minutes, forever.
   */
  @Test
  fun `checkConnection reports healthy for an endpoint with no persistent connection`() {
    val startDetector = queue.armLoopDetector()
    messageProcessor.initialize() // preferences.mode is HTTP
    assertLoopRunning(startDetector, "sender loop should be running after initialize")

    runBlocking { assertTrue(messageProcessor.checkConnection()) }
  }

  /**
   * The regression behind connections that stayed dead for hours: a worker runs in whatever process
   * WorkManager started for it, which for a reconnect after a process death is a brand new one
   * where nothing has loaded an endpoint. Asking [MessageProcessor.isEndpointReady] there answers
   * "no" — not because the configuration is incomplete, but because nothing has built anything yet
   * — so every attempt rescheduled itself and none ever connected.
   */
  @Test
  fun `initializeAndReconnect loads an endpoint in a process that has never initialized`() {
    val detector = queue.armLoopDetector()

    runBlocking { messageProcessor.initializeAndReconnect() }

    assertLoopRunning(
        detector,
        "a worker's reconnect should have loaded the endpoint and armed the sender loop",
    )
  }

  /**
   * A worker and the background service starting are unrelated events, and either can be first in a
   * given process. Whichever gets there, the process ends up bound exactly once.
   */
  @Test
  fun `initializeAndReconnect and initialize bind the background service once between them`() {
    // Armed before initializeAndReconnect runs, not after: awaitMessage is only ever called once
    // per loop start and then parks forever on the empty channel, so a detector armed afterwards
    // can miss it entirely if the loop reaches awaitMessage first — a real race, not a hypothetical
    // one, since the loop starts on a separate dispatcher thread than this one.
    val detector = queue.armLoopDetector()
    runBlocking { messageProcessor.initializeAndReconnect() }
    assertLoopRunning(detector, "sender loop should be running after initializeAndReconnect")

    messageProcessor.initialize() // the background service starts later in the same process

    verify(applicationContext, times(1))
        .bindService(any<Intent>(), any<ServiceConnection>(), any<Int>())
  }

  companion object {
    /** Generous: only reached when a test is about to fail anyway. */
    private val TIMEOUT = 10.seconds
    /** Time given to a loop that should *not* start, to prove it doesn't. */
    private val SETTLE = 500.milliseconds
  }

  @Test
  fun `incoming messages are processed in the order they arrived`() {
    val processed = Collections.synchronizedList(mutableListOf<String>())
    val contactsRepo =
        mock<ContactsRepo> {
          // Slow enough that, processed concurrently, the transition would overtake the location.
          onBlocking { update(any(), any<MessageLocation>()) } doSuspendableAnswer
              {
                delay(200)
                processed.add("location")
                Unit
              }
          onBlocking { update(any(), any<MessageTransition>()) } doSuspendableAnswer
              {
                processed.add("transition")
                Unit
              }
        }
    val messageProcessor = buildMessageProcessor(contactsRepo)

    messageProcessor.processIncomingMessage(MessageLocation().apply { topic = "owntracks/a/b" })
    messageProcessor.processIncomingMessage(MessageTransition().apply { topic = "owntracks/a/b" })

    runBlocking { withTimeoutOrNull(TIMEOUT) { while (processed.size < 2) delay(10) } }
    assertEquals(listOf("location", "transition"), processed.toList())
  }

  private fun toursResponse(mode: ConnectionMode, topic: String) =
      MessageCmd().apply {
        action = CommandAction.RESPONSE
        request = MessageRequest.TOURS
        tours =
            listOf(Tour(label = "Trip", from = "2026-01-01T00:00:00Z", to = "2026-01-02T00:00:00Z"))
        modeId = mode
        this.topic = topic
      }

  @Test
  fun `a server's response is taken even with remote commands off`() {
    // The mocked preferences have remote commands off
    messageProcessor.processIncomingMessage(toursResponse(ConnectionMode.HTTP, ""))

    val tours = runBlocking {
      withTimeoutOrNull(TIMEOUT) { toursRepo.tours.first { it != null } }
    }
    assertEquals(listOf("Trip"), tours?.map { it.label })
  }

  @Test
  fun `a response on another topic than the device's commands topic is ignored`() {
    messageProcessor.processIncomingMessage(
        toursResponse(ConnectionMode.MQTT, "owntracks/someone/else/cmd"),
    )

    runBlocking { delay(SETTLE) }
    assertNull(toursRepo.tours.value)
  }
}
