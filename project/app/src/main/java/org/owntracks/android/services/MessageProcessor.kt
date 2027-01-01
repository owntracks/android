package org.owntracks.android.services

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.owntracks.android.data.EndpointState
import org.owntracks.android.data.repos.AsyncDeQueue
import org.owntracks.android.data.repos.ContactsRepo
import org.owntracks.android.data.repos.EndpointStateRepo
import org.owntracks.android.data.repos.ToursRepo
import org.owntracks.android.data.waypoints.WaypointsRepo
import org.owntracks.android.di.ApplicationScope
import org.owntracks.android.di.CoroutineScopes.IoDispatcher
import org.owntracks.android.model.CommandAction
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageBase
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageClear
import org.owntracks.android.model.messages.MessageCmd
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.model.messages.MessageRequest
import org.owntracks.android.model.messages.MessageTransition
import org.owntracks.android.model.messages.MessageUnknown
import org.owntracks.android.model.messages.MessageWaypoint
import org.owntracks.android.net.MessageProcessorEndpoint
import org.owntracks.android.net.http.HttpMessageProcessorEndpoint
import org.owntracks.android.net.mqtt.MQTTMessageProcessorEndpoint
import org.owntracks.android.preferences.DefaultsProvider.Companion.DEFAULT_SUB_TOPIC
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.Preferences.Companion.PREFERENCES_THAT_WIPE_QUEUE_AND_CONTACTS
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.services.worker.Scheduler
import org.owntracks.android.support.interfaces.ConfigurationIncompleteException
import org.owntracks.android.support.interfaces.StatefulServiceMessageProcessor
import org.owntracks.android.test.IdlingResourceWithData
import org.owntracks.android.test.SimpleIdlingResource
import org.owntracks.android.test.ThresholdIdlingResourceInterface
import timber.log.Timber

@Singleton
class MessageProcessor
@Inject
constructor(
    @param:ApplicationContext private val applicationContext: Context,
    private val contactsRepo: ContactsRepo,
    private val preferences: Preferences,
    private val waypointsRepo: WaypointsRepo,
    private val toursRepo: ToursRepo,
    private val parser: Parser,
    private val scheduler: Scheduler,
    private val endpointStateRepo: EndpointStateRepo,
    @param:Named("outgoingQueueIdlingResource")
    private val outgoingQueueIdlingResource: ThresholdIdlingResourceInterface,
    @param:Named("importConfigurationIdlingResource")
    private val importConfigurationIdlingResource: SimpleIdlingResource,
    @param:Named("messageReceivedIdlingResource")
    private val messageReceivedIdlingResource: IdlingResourceWithData<MessageBase>,
    @param:Named("CAKeyStore") private val caKeyStore: KeyStore,
    private val locationProcessorLazy: Lazy<LocationProcessor>,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @param:ApplicationScope private val scope: CoroutineScope,
    @param:Named("mqttConnectionIdlingResource")
    private val mqttConnectionIdlingResource: SimpleIdlingResource,
    private val outgoingQueue: AsyncDeQueue,
) : Preferences.OnPreferenceChangeListener {
  private var messageProcessorEndpoint: MessageProcessorEndpoint? = null
  private val queueInitJob: Job =
      scope.launch(ioDispatcher) {
        outgoingQueue.initialize(applicationContext.filesDir)
        val initialSize = outgoingQueue.size()
        repeat(initialSize) { outgoingQueueIdlingResource.increment() }
        Timber.d("Initialized outgoingQueue with size: $initialSize")
      }
  private var dequeueAndSenderJob: Job? = null
  private var retryDelayJob: Job? = null
  private var initialized = false
  private var service: BackgroundService? = null

  private val serviceConnection =
      object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
          Timber.d("${this@MessageProcessor::class.simpleName} has connected to $name")
          this@MessageProcessor.service = (service as BackgroundService.LocalBinder).service
        }

        override fun onServiceDisconnected(name: ComponentName) {
          Timber.w("${this@MessageProcessor::class.simpleName} has disconnected from $name")
          service = null
        }
      }

  init {
    preferences.registerOnPreferenceChangedListener(this)
    // Collect queue size changes and propagate to endpoint state repo
    scope.launch(ioDispatcher) {
      outgoingQueue.queueSize.collect { size -> endpointStateRepo.setQueueLength(size) }
    }
  }

  /**
   * Initialize is called by the background service when its started. This should bind back to the
   * service, and then try and connect to the endpoint.
   */
  fun initialize() {
    if (claimInitialization()) {
      Timber.d("Initializing MessageProcessor")
      scope.launch {
        bindToBackgroundService()
        reconnect() // which arms the sender loop for us
      }
    } else {
      /*
      This class is a @Singleton, but the BackgroundService that calls us is not: the service can
      be destroyed and recreated while the process (and therefore this instance) survives. onDestroy
      cancels the sender loop via stopSendingMessages, so a subsequent service start has to re-arm
      it. Without this the outgoing queue grows forever and nothing is ever published again until
      the process is killed.
       */
      Timber.d("MessageProcessor already initialized, re-arming the sender loop")
      startSendingMessages()
    }
  }

  /**
   * Makes this process capable of holding a connection, then connects.
   *
   * For workers, which is the one place that cannot assume any of that has happened yet:
   * WorkManager starts the process to run a job, so a reconnect job can be the very first thing to
   * run in it, with nothing bound to the background service and no endpoint built. Both are
   * normally the work of [initialize], which only the background service calls, so a worker that
   * skips this connects nowhere and — having never bound anything — is in a process the system is
   * free to kill the moment the job returns.
   *
   * Everything it does is idempotent, so the common case of a process that is already up and merely
   * disconnected costs nothing beyond the reconnect itself.
   */
  suspend fun initializeAndReconnect(): Result<Unit> {
    if (claimInitialization()) {
      Timber.d("Initializing MessageProcessor from a worker")
      bindToBackgroundService()
    }
    return reconnect()
  }

  /**
   * Marks initialization as ours to perform, returning whether it was.
   *
   * Synchronized and claim-then-act, because the background service starting and a worker running
   * are unrelated events that can land on this at the same time, and initializing twice would bind
   * the service twice.
   */
  @Synchronized
  private fun claimInitialization(): Boolean =
      if (initialized) {
        false
      } else {
        initialized = true
        true
      }

  /**
   * Binds the background service into this process and waits for the outgoing queue to be usable.
   */
  private suspend fun bindToBackgroundService() {
    applicationContext.bindService(
        Intent(applicationContext, BackgroundService::class.java),
        serviceConnection,
        Context.BIND_AUTO_CREATE,
    )
    endpointStateRepo.setState(EndpointState.INITIAL)
    queueInitJob.join()
  }

  /** Called either by the connection activity user button, or by receiving a RECONNECT message */
  suspend fun reconnect(): Result<Unit> {
    Timber.v("reconnect")
    val result =
        try {
          when (messageProcessorEndpoint) {
            null -> {
              // The processor should take care of the reconnect on init
              loadOutgoingMessageProcessor()
              Result.success(Unit)
            }
            is MQTTMessageProcessorEndpoint -> {
              (messageProcessorEndpoint as MQTTMessageProcessorEndpoint).reconnect()
            }
            else -> {
              Result.success(Unit)
            }
          }
        } catch (e: Exception) {
          Result.failure(e)
        }
    /*
    A reconnect is only useful if something is alive to drain the queue afterwards. Deliberately
    *after* the branch above: loadOutgoingMessageProcessor() launches (and takes ownership of) the
    sender job itself, so starting one first would leave that loop orphaned, still holding
    outboundMessageQueueMutex but no longer reachable by stopSendingMessages. It also runs
    regardless of the result, because a failed endpoint reconnect is exactly when the loop most
    needs to be alive to keep re-queueing and backing off.
     */
    startSendingMessages()
    return result
  }

  /**
   * Whether the endpoint's connection is genuinely usable, as opposed to merely believed to be.
   *
   * Endpoints that hold no persistent connection have nothing to verify and always report healthy;
   * for them a failure is a per-message concern rather than a connection-wide one.
   */
  suspend fun checkConnection(): Boolean =
      when (val endpoint = messageProcessorEndpoint) {
        is StatefulServiceMessageProcessor ->
            withContext(ioDispatcher) { endpoint.checkConnection() }
        else -> true
      }

  /**
   * Whether there is an endpoint with a complete configuration.
   *
   * Note that this is false when no endpoint has been *loaded* yet, which is the normal state of a
   * process that has only just been started to run a worker, and says nothing about whether the
   * configuration is complete. Anything that wants to connect should just call
   * [initializeAndReconnect] and let it report what happened.
   */
  val isEndpointReady: Boolean
    get() {
      try {
        if (messageProcessorEndpoint != null) {
          messageProcessorEndpoint!!.getEndpointConfiguration()
          return true
        }
      } catch (_: ConfigurationIncompleteException) {
        return false
      }
      return false
    }

  private fun loadOutgoingMessageProcessor() {
    runBlocking { queueInitJob.join() }
    Timber.d("Reloading outgoing message processor")
    messageProcessorEndpoint?.deactivate().also { Timber.d("Destroying previous endpoint") }
    // Whatever the previous endpoint last reported (an error, say) is no longer about this one.
    runBlocking { endpointStateRepo.setState(EndpointState.INITIAL) }
    messageProcessorEndpoint = getEndpoint(preferences.mode)

    // Activation is launched separately from the sender loop. The loop coping with an endpoint that
    // isn't ready is a normal, handled case (it re-queues and backs off), so it must not be
    // prevented from starting just because activation threw.
    scope.launch(ioDispatcher) { messageProcessorEndpoint?.activate() }
    startSendingMessages()
  }

  /**
   * Launches the outbound message loop, unless one is already running.
   *
   * The sole launcher of that loop, so that [dequeueAndSenderJob] is always a truthful record of
   * whether one is alive and [stopSendingMessages] can always reach it. Safe and cheap to call from
   * any path that wants messages flowing again.
   */
  @Synchronized
  private fun startSendingMessages() {
    if (dequeueAndSenderJob?.isActive == true) {
      Timber.v("Outbound message loop already running")
      return
    }
    Timber.i("Starting outbound message loop job")
    dequeueAndSenderJob = scope.launch(ioDispatcher) { sendAvailableMessages() }
  }

  private fun getEndpoint(mode: ConnectionMode): MessageProcessorEndpoint {
    Timber.v("Creating endpoint for mode: $mode")
    return when (mode) {
      ConnectionMode.MQTT ->
          MQTTMessageProcessorEndpoint(
              this,
              endpointStateRepo,
              scheduler,
              preferences,
              parser,
              caKeyStore,
              scope,
              ioDispatcher,
              applicationContext,
              mqttConnectionIdlingResource,
          )
      ConnectionMode.HTTP ->
          HttpMessageProcessorEndpoint(
              this,
              parser,
              preferences,
              applicationContext,
              endpointStateRepo,
              caKeyStore,
              scope,
              ioDispatcher,
              knownContactForTrackerId = { trackerId ->
                // Best effort: the repo's map can change under us, and then we just don't know
                runCatching { contactsRepo.all.values.toList() }
                    .getOrDefault(emptyList())
                    .singleOrNull { it.trackerId == trackerId }
                    ?.id
              },
          )
    }
  }

  fun queueMessageForSending(message: MessageBase) {
    outgoingQueueIdlingResource.increment()
    scope.launch(ioDispatcher) {
      val currentSize = outgoingQueue.size()
      Timber.d("Queueing message=$message, current queueLength:$currentSize")
      if (!outgoingQueue.enqueue(message)) {
        val droppedMessage = outgoingQueue.dequeue()
        Timber.e("Outgoing queue full. Dropping oldest message: $droppedMessage")
        if (!outgoingQueue.enqueue(message)) {
          Timber.e("Still can't put message onto the queue. Dropping: $message")
        }
      }
    }
  }

  /**
   * Shows the result of the last message send operation
   *
   * @constructor Create empty Last message status
   */
  private sealed class LastMessageStatus {
    data object Success : LastMessageStatus()

    data object PermanentFailure : LastMessageStatus()

    data class RetryableFailure(val numberOfRetries: Int, val nextTimeWaitFor: Duration) :
        LastMessageStatus()
  }

  private val outboundMessageQueueMutex = Mutex(false)

  // Should be on the background thread here, because we block
  private suspend fun sendAvailableMessages() {
    outboundMessageQueueMutex.withLock {
      // The loop can be started before the queue has finished loading off disk.
      queueInitJob.join()
      try {
        Timber.d("Starting outbound message loop.")
        var lastMessageStatus: LastMessageStatus = LastMessageStatus.Success
        var retriesToGo = 0
        var retryWait: Duration
        while (true) {
          try {
            // Suspends efficiently until a message is available - no polling
            val message: MessageBase = outgoingQueue.awaitMessage()
            Timber.d("Taken message off queue: $message")
            // reset the retry logic if the last message succeeded
            if (
                lastMessageStatus is LastMessageStatus.Success ||
                    lastMessageStatus is LastMessageStatus.PermanentFailure
            ) {
              retriesToGo = message.numberOfRetries
              retryWait = SEND_FAILURE_BACKOFF_INITIAL_WAIT
            } else {
              retryWait = (lastMessageStatus as LastMessageStatus.RetryableFailure).nextTimeWaitFor
            }
            // Let's try to send the message
            try {
              messageProcessorEndpoint.let { it ->
                if (it == null) {
                  Timber.d("Endpoint not ready yet. Re-queueing")
                  reQueueMessage(message)
                  resendDelayWait(SEND_FAILURE_NOT_READY_WAIT)
                  lastMessageStatus =
                      LastMessageStatus.RetryableFailure(
                          message.numberOfRetries,
                          SEND_FAILURE_BACKOFF_INITIAL_WAIT,
                      )
                } else {
                  it.sendMessage(message).exceptionOrNull()?.run {
                    when (this) {
                      is MessageProcessorEndpoint.NotReadyException -> {
                        Timber.d("Endpoint not ready yet. Re-queueing")
                        reQueueMessage(message)
                        resendDelayWait(SEND_FAILURE_NOT_READY_WAIT)
                        lastMessageStatus =
                            LastMessageStatus.RetryableFailure(
                                message.numberOfRetries,
                                SEND_FAILURE_BACKOFF_INITIAL_WAIT,
                            )
                      }

                      is MessageProcessorEndpoint.OutgoingMessageSendingException,
                      is ConfigurationIncompleteException,
                      is MQTTMessageProcessorEndpoint.NotConnectedException -> {
                        when (this) {
                          is MessageProcessorEndpoint.OutgoingMessageSendingException ->
                              Timber.w(this, "Error sending message $message. Re-queueing")
                          is ConfigurationIncompleteException ->
                              Timber.e("Configuration incomplete for message $message. Re-queueing")
                          is MQTTMessageProcessorEndpoint.NotConnectedException ->
                              Timber.w("MQTT not connected for message $message. Re-queueing")
                        }
                        reQueueMessage(message)
                        resendDelayWait(retryWait)

                        lastMessageStatus =
                            if (retriesToGo <= 0) {
                              Timber.e("Ran out of retries for sending. Dropping message")
                              LastMessageStatus.PermanentFailure
                            } else {
                              LastMessageStatus.RetryableFailure(
                                  retriesToGo - 1,
                                  (retryWait * 2).coerceAtMost(SEND_FAILURE_BACKOFF_MAX_WAIT).also {
                                    Timber.v("Increasing failure retry wait to $it")
                                  },
                              )
                            }
                      }

                      else -> {
                        Timber.e(this, "Couldn't send message $message. Dropping")
                        lastMessageStatus = LastMessageStatus.PermanentFailure
                      }
                    }
                  }
                      ?: run {
                        Timber.d("Message sent successfully: $message")
                        lastMessageStatus = LastMessageStatus.Success
                        // Neither comes back on the device's subscription
                        if (message !is MessageWaypoint && message !is MessageRequest) {
                          messageReceivedIdlingResource.add(message)
                        }
                      }
                }
              }
            } catch (e: Exception) {
              // Who knows why we're here. We didn't plan to be.
              Timber.e(e, "Error sending message $message. Dropping.")
              lastMessageStatus = LastMessageStatus.PermanentFailure
            }

            if (
                lastMessageStatus is LastMessageStatus.Success ||
                    lastMessageStatus is LastMessageStatus.PermanentFailure
            ) {
              try {
                if (!outgoingQueueIdlingResource.isIdleNow) {
                  Timber.v("Decrementing outgoingQueueIdlingResource")
                  outgoingQueueIdlingResource.decrement()
                }
              } catch (e: IllegalStateException) {
                Timber.w(e, "outgoingQueueIdlingResource is invalid")
              }
            }
          } catch (e: CancellationException) {
            Timber.w(e, "Outgoing message loop cancelled")
            break
          }
        }
      } catch (e: Exception) {
        Timber.e(e, "Outgoing message loop failed")
      } finally {
        Timber.i("finishing outbound message loop")
      }
    }
  }

  /**
   * Launches a delay job, and then blocks waiting for it to either finish or be cancelled
   *
   * IO, not the shared Default pool: the loop waits on this job's join, and a starved Default pool
   * would stall all publishing.
   *
   * @param waitFor how long to wait for
   * @return whether the wait job was cancelled
   */
  private suspend fun resendDelayWait(waitFor: Duration): Boolean =
      scope
          .launch(ioDispatcher) {
            Timber.d("Waiting for $waitFor before retrying send")
            delay(waitFor)
          }
          .run {
            Timber.v("Joining on backoff delay job")
            retryDelayJob = this
            measureTime { join() }
                .run { Timber.d("Retry wait finished after $this. Cancelled=${isCancelled}}") }
            return isCancelled
          }

  // Takes a message and sticks it on the head of the queue
  private suspend fun reQueueMessage(message: MessageBase) {
    if (!outgoingQueue.requeue(message)) {
      val tailMessage = outgoingQueue.dequeue()
      Timber.w(
          "Queue full when trying to re-queue failed message. " +
              "Dropping oldest message: $tailMessage",
      )
      if (!outgoingQueue.requeue(message)) {
        Timber.e(
            "Couldn't restore failed message $message back onto the queue, dropping: ",
        )
      }
    }
  }

  /**
   * Resets the retry backoff timer back to the initial value, because we've most likely had a
   * reconnection event.
   */
  fun notifyOutgoingMessageQueue() {
    retryDelayJob?.run {
      cancel(CancellationException("Connectivity changed"))
      Timber.d("Resetting message send loop wait.")
    }
    // Wake up any suspended awaitMessage() call to retry immediately
    outgoingQueue.signalMessageAvailable()
  }

  fun onMessageDeliveryFailedFinal(message: MessageBase) {
    scope.launch { Timber.e("Message delivery failed, not retryable. $message") }
  }

  fun onMessageDeliveryFailed(message: MessageBase) {
    scope.launch {
      Timber.e(
          "Message delivery failed. queueLength: ${outgoingQueue.size() + 1}, message=$message",
      )
    }
  }

  fun processIncomingMessage(message: MessageBase) {
    Timber.d(
        "Received incoming message: ${message.javaClass.simpleName} on ${message.topic} with id=${message.messageId}",
    )
    when (message) {
      is MessageClear -> {
        processIncomingMessage(message)
      }
      is MessageLocation -> {
        processIncomingMessage(message)
      }
      is MessageCard -> {
        processIncomingMessage(message)
      }
      is MessageCmd -> {
        processIncomingMessage(message)
      }
      is MessageTransition -> {
        processIncomingMessage(message)
      }
      is MessageUnknown -> {
        Timber.w("Unknown message type received")
        messageReceivedIdlingResource.remove(message)
      }
      // Such as another device's request, with a subscription to all of owntracks/#
      else -> {
        Timber.d("Ignoring incoming ${message.javaClass.simpleName}")
        messageReceivedIdlingResource.remove(message)
      }
    }
  }

  /*
  Incoming messages are processed one at a time, in the order they arrived. Each used to be launched
  as its own coroutine on a multi-threaded scope, so two arriving together could be processed in
  either order - e.g. a contact's transition processed before the location that precedes it, so the
  event notification is titled before the contact has its name.
   */
  private val incomingMessageHandlers = Channel<suspend () -> Unit>(Channel.UNLIMITED)

  private val incomingMessageConsumer by lazy {
    scope.launch {
      for (handler in incomingMessageHandlers) {
        try {
          handler()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          // Don't let one bad message stop every later one from being processed.
          Timber.e(e, "Error processing incoming message")
        }
      }
    }
  }

  private fun processInOrder(handler: suspend () -> Unit) {
    incomingMessageConsumer.start()
    incomingMessageHandlers.trySend(handler)
  }

  private fun processIncomingMessage(message: MessageClear) {
    processInOrder {
      Timber.d("Received clear message for ${message.getContactId()}")
      contactsRepo.remove(message.getContactId())
      messageReceivedIdlingResource.remove(message)
    }
  }

  private fun processIncomingMessage(message: MessageLocation) {
    // do not use TimeUnit.DAYS.toMillis to avoid long/double conversion issues...
    if (
        preferences.ignoreStaleLocations > 0 &&
            System.currentTimeMillis() - message.timestamp * 1000 >
                preferences.ignoreStaleLocations.toDouble().days.inWholeMilliseconds
    ) {
      Timber.d("discarding stale location from ${message.getContactId()} at ${message.timestamp}")
      messageReceivedIdlingResource.remove(message)
    } else {
      processInOrder {
        if (message.topic == preferences.pubTopicLocations) {
          Timber.d(
              "Received our own location update ${message.latitude},${message.longitude} at ${message.timestamp}",
          )
        } else {
          Timber.d(
              "Contact ${message.getContactId()} moved to ${message.latitude},${message.longitude} at ${message.timestamp}",
          )
        }
        contactsRepo.update(message.getContactId(), message)
        /*
        We need to idle the selfMessageReceivedIdlingResource synchronously after we call update, because
        the update method will trigger a change event, which will cause the UI to update, which needs to happen
        before we trigger any clear all contacts events. Otherwise, we have a race, and the clear all may happen
        before the contactsRepo gets updated with this location.
         */
        messageReceivedIdlingResource.remove(message)
      }
    }
  }

  private fun processIncomingMessage(message: MessageTransition) {
    if (
        preferences.ignoreStaleLocations > 0 &&
            System.currentTimeMillis() - message.timestamp * 1000 >
                preferences.ignoreStaleLocations.toDouble().days.inWholeMilliseconds
    ) {
      Timber.d("discarding stale transition from $message.topic at $message.timestamp")
      messageReceivedIdlingResource.remove(message)
    } else {
      processInOrder {
        Timber.d(
            "Contact ${message.getContactId()} transitioned waypoint ${message.description} (${message.event}) at ${message.timestamp}",
        )
        contactsRepo.update(message.getContactId(), message)
        service?.sendEventNotification(message)
        messageReceivedIdlingResource.remove(message)
      }
    }
  }

  private fun processIncomingMessage(message: MessageCard) {
    processInOrder {
      Timber.d("Received card message from ${message.topic}")
      contactsRepo.update(message.getContactId(), message)
      messageReceivedIdlingResource.remove(message)
    }
  }

  private fun processIncomingMessage(message: MessageCmd) {
    if (message.action == CommandAction.RESPONSE) {
      processIncomingResponse(message)
    } else if (!preferences.cmd) {
      Timber.w("remote commands are disabled")
      messageReceivedIdlingResource.remove(message)
    } else if (
        message.modeId !== ConnectionMode.HTTP &&
            preferences.receivedCommandsTopic != message.topic &&
            preferences.subTopic ==
                DEFAULT_SUB_TOPIC // If we're not using the default subtopic, we receive commands
    // from
    // anywhere
    ) {
      Timber.e("cmd message received on wrong topic")
      messageReceivedIdlingResource.remove(message)
    } else if (!message.isValidMessage()) {
      Timber.e("Invalid action message received")
      messageReceivedIdlingResource.remove(message)
    } else {
      processInOrder {
        when (message.action) {
          CommandAction.REPORT_LOCATION -> {
            service?.requestOnDemandLocationUpdate(MessageLocation.ReportType.RESPONSE)
          }
          CommandAction.WAYPOINTS -> locationProcessorLazy.get().publishWaypointsMessage()
          CommandAction.SET_WAYPOINTS ->
              message.waypoints?.run { waypointsRepo.importFromMessage(waypoints) }
          CommandAction.SET_CONFIGURATION -> {
            if (!preferences.remoteConfiguration) {
              Timber.w(
                  "Received a remote configuration command but remote config setting is disabled",
              )
            } else {
              if (message.configuration != null) {
                preferences.importConfiguration(message.configuration!!)
              } else {
                Timber.i("No remote configuration provided")
              }
              if (message.waypoints != null) {
                waypointsRepo.importFromMessage(message.waypoints!!.waypoints)
              } else {
                Timber.d("No remote waypoints provided")
              }
            }
            importConfigurationIdlingResource.setIdleState(true)
          }
          CommandAction.CLEAR_WAYPOINTS -> {
            waypointsRepo.clearAll()
          }
          CommandAction.STATUS -> locationProcessorLazy.get().publishStatusMessage()
          // Handled before, whether remote commands are allowed or not
          CommandAction.RESPONSE,
          null -> {}
        }
        messageReceivedIdlingResource.remove(message)
      }
    }
  }

  /**
   * A server's reply to one of this device's requests. Unlike a command it asks nothing of the
   * device, so it's taken whether remote commands are allowed or not, as long as it came to the
   * device's own commands topic.
   */
  private fun processIncomingResponse(message: MessageCmd) {
    if (
        message.modeId !== ConnectionMode.HTTP && preferences.receivedCommandsTopic != message.topic
    ) {
      Timber.e("response received on wrong topic: ${message.topic}")
    } else {
      processInOrder { toursRepo.onResponse(message) }
    }
    messageReceivedIdlingResource.remove(message)
  }

  suspend fun publishLocationMessage(trigger: MessageLocation.ReportType) {
    locationProcessorLazy.get().publishLocationMessage(trigger)
  }

  fun stopSendingMessages() {
    Timber.d("Interrupting background sending thread")
    dequeueAndSenderJob?.also { job ->
      job.cancel()
      runBlocking { job.join() }
    }
  }

  override fun onPreferenceChanged(properties: Set<String>) {
    if (properties.intersect(PREFERENCES_THAT_WIPE_QUEUE_AND_CONTACTS).isNotEmpty()) {
      Timber.v("Preferences changed: [${properties.joinToString(",")}] triggering queue wipe")
      runBlocking {
        queueInitJob.join()
        outgoingQueue.clear()
        Timber.i("Cleared outgoing message queue")
      }
      while (!outgoingQueueIdlingResource.isIdleNow) {
        Timber.v("Decrementing outgoingQueueIdlingResource")
        try {
          outgoingQueueIdlingResource.decrement()
        } catch (e: IllegalStateException) {
          Timber.w(e, "outgoingQueueIdlingResource is invalid")
        }
      }
      loadOutgoingMessageProcessor()
    }
  }

  companion object {
    private val SEND_FAILURE_NOT_READY_WAIT = 10.seconds
    private val SEND_FAILURE_BACKOFF_INITIAL_WAIT = 1.seconds
    private val SEND_FAILURE_BACKOFF_MAX_WAIT = 2.minutes
  }
}
