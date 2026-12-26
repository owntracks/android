package org.owntracks.android.net.http

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.owntracks.android.data.EndpointState
import org.owntracks.android.data.EndpointStatus
import org.owntracks.android.data.repos.EndpointStateRepo
import org.owntracks.android.model.EncryptionProvider
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageBase
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageCmd
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.preferences.types.MqttQos
import org.owntracks.android.services.MessageProcessor
import org.owntracks.android.support.interfaces.ConfigurationIncompleteException

class HttpMessageProcessorEndpointTest {
  @get:Rule val instantExecutorRule = InstantTaskExecutorRule()

  @Mock private lateinit var testPreferences: Preferences

  @Mock private lateinit var messageProcessor: MessageProcessor

  @Mock private lateinit var encryptionProvider: EncryptionProvider

  @Mock private lateinit var application: Application

  private val endpointStateRepo = EndpointStateRepo()

  @Mock private lateinit var parser: Parser
  private lateinit var messageLocation: MessageLocation
  private val mockWebServer = MockWebServer()

  @Before
  fun setupPreferences() {
    mockWebServer.start()
    testPreferences = mock {
      on { encryptionKey } doReturn "testEncryptionKey"
      on { tlsClientCrt } doReturn ""
      on { username } doReturn ""
      on { deviceId } doReturn ""
      on { password } doReturn ""
      on { url } doReturn "http://example.com/owntracks/test"
      on { pubTopicLocations } doReturn "owntracks/test/phone"
      on { pubQosLocations } doReturn MqttQos.Zero
      on { pubRetainLocations } doReturn false
    }
    encryptionProvider = mock { on { isPayloadEncryptionEnabled } doReturn false }
    messageProcessor = mock {}
    messageLocation = MessageLocation()
    messageLocation.accuracy = 10
    messageLocation.altitude = 20
    messageLocation.battery = 30
    messageLocation.conn = "TestConn"
    messageLocation.latitude = 50.1
    messageLocation.longitude = 60.2
    messageLocation.timestamp = 123456789
    messageLocation.velocity = 5.6.toInt()
    messageLocation.verticalAccuracy = 1.7.toInt()
    parser = Parser(encryptionProvider)
    application = mock {}
  }

  @After
  fun tearDown() {
    mockWebServer.shutdown()
  }

  @Test
  fun `Given a simple request, the auth headers are not set`() = runTest {
    val httpMessageProcessorEndpoint =
        HttpMessageProcessorEndpoint(
            messageProcessor,
            parser,
            testPreferences,
            application,
            endpointStateRepo,
            mock {},
            this,
            StandardTestDispatcher(),
        )
    val configuration = httpMessageProcessorEndpoint.getEndpointConfiguration()
    configuration.validate()
    val request = httpMessageProcessorEndpoint.getRequest(configuration, messageLocation)
    assertNotNull(request)
    assertNull(request.header(HttpMessageProcessorEndpoint.HEADER_AUTHORIZATION))
    assertNull(request.header(HttpMessageProcessorEndpoint.HEADER_USERNAME))
    assertNull(request.header(HttpMessageProcessorEndpoint.HEADER_DEVICE))
    assertEquals("POST", request.method)
    assertEquals("http://example.com/owntracks/test", request.url.toString())
  }

  @Test
  fun `Given a username and deviceId, correct HTTP headers are set`() = runTest {
    `when`(testPreferences.username).thenReturn("username")
    `when`(testPreferences.deviceId).thenReturn("device")
    val httpMessageProcessorEndpoint =
        HttpMessageProcessorEndpoint(
            messageProcessor,
            parser,
            testPreferences,
            application,
            endpointStateRepo,
            mock {},
            this,
            StandardTestDispatcher(),
        )
    val configuration = httpMessageProcessorEndpoint.getEndpointConfiguration()
    configuration.validate()
    val request = httpMessageProcessorEndpoint.getRequest(configuration, messageLocation)
    assertNotNull(request)
    assertEquals(request.header(HttpMessageProcessorEndpoint.HEADER_USERNAME), "username")
    assertEquals(request.header(HttpMessageProcessorEndpoint.HEADER_DEVICE), "device")
  }

  @Test
  fun `Given HTTP mode, when deviceId changes, then X-Limit-D uses the new id`() = runTest {
    val serverUrl = mockWebServer.url("/owntracks/test").toString()
    `when`(testPreferences.mode).thenReturn(ConnectionMode.HTTP)
    `when`(testPreferences.url).thenReturn(serverUrl)
    `when`(testPreferences.username).thenReturn("pawel")
    `when`(testPreferences.password).thenReturn("")
    `when`(testPreferences.deviceId).thenReturn("pixel7a")
    `when`(testPreferences.pubTopicLocations).thenReturn("owntracks/pawel/pixel7a")
    val endpoint =
        HttpMessageProcessorEndpoint(
            messageProcessor,
            parser,
            testPreferences,
            application,
            endpointStateRepo,
            mock {},
            this,
            StandardTestDispatcher(testScheduler),
        )
    // Activation cached the previous device id. The topic preference already reflects the new
    // one, which is the mismatch Recorder sees until the cache is refreshed.
    endpoint.httpClientAndConfiguration =
        HttpMessageProcessorEndpoint.HttpClientAndConfiguration(
            OkHttpClient(),
            HttpConfiguration(serverUrl, "pawel", "", "lynx"),
        )

    mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
    assertTrue(endpoint.sendMessage(messageLocation).isSuccess)
    val beforeChange = mockWebServer.takeRequest()
    assertEquals("lynx", beforeChange.getHeader(HttpMessageProcessorEndpoint.HEADER_DEVICE))
    assertTrue(
        beforeChange.body.readUtf8().contains("\"topic\":\"owntracks/pawel/pixel7a\""),
    )

    endpoint.onPreferenceChanged(setOf(Preferences::deviceId.name))

    mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
    assertTrue(endpoint.sendMessage(messageLocation).isSuccess)
    val afterChange = mockWebServer.takeRequest()
    assertEquals("pixel7a", afterChange.getHeader(HttpMessageProcessorEndpoint.HEADER_DEVICE))
    assertEquals("pawel", afterChange.getHeader(HttpMessageProcessorEndpoint.HEADER_USERNAME))
    assertTrue(afterChange.body.readUtf8().contains("\"topic\":\"owntracks/pawel/pixel7a\""))
  }

  @Test
  fun `Given a username and password, the correct auth HTTP headers are set`() = runTest {
    `when`(testPreferences.username).thenReturn("username")
    `when`(testPreferences.password).thenReturn("password")
    val httpMessageProcessorEndpoint =
        HttpMessageProcessorEndpoint(
            messageProcessor,
            parser,
            testPreferences,
            application,
            endpointStateRepo,
            mock {},
            this,
            StandardTestDispatcher(),
        )
    val configuration = httpMessageProcessorEndpoint.getEndpointConfiguration()
    configuration.validate()
    val request = httpMessageProcessorEndpoint.getRequest(configuration, messageLocation)
    assertNotNull(request)
    assertEquals(
        "Basic dXNlcm5hbWU6cGFzc3dvcmQ=",
        request.header(HttpMessageProcessorEndpoint.HEADER_AUTHORIZATION),
    )
    assertEquals("username", request.header(HttpMessageProcessorEndpoint.HEADER_USERNAME))
  }

  @Test
  @Throws(ConfigurationIncompleteException::class)
  fun `Given a URL with embedded auth, the correct HTTP headers are set`() = runTest {
    `when`(testPreferences.deviceId).thenReturn("device_preferences")
    `when`(testPreferences.username).thenReturn("username_ignored")
    `when`(testPreferences.password).thenReturn("password_ignored")
    `when`(testPreferences.url)
        .thenReturn("http://username_url:password_url@example.com/owntracks/test")
    val httpMessageProcessorEndpoint =
        HttpMessageProcessorEndpoint(
            messageProcessor,
            parser,
            testPreferences,
            application,
            endpointStateRepo,
            mock {},
            this,
            StandardTestDispatcher(),
        )
    val configuration = httpMessageProcessorEndpoint.getEndpointConfiguration()
    configuration.validate()
    val request = httpMessageProcessorEndpoint.getRequest(configuration, messageLocation)
    assertNotNull(request)
    assertEquals(
        "Basic dXNlcm5hbWVfdXJsOnBhc3N3b3JkX3VybA==",
        request.header(HttpMessageProcessorEndpoint.HEADER_AUTHORIZATION),
    )
    assertEquals("username_url", request.header(HttpMessageProcessorEndpoint.HEADER_USERNAME))
    assertEquals("device_preferences", request.header(HttpMessageProcessorEndpoint.HEADER_DEVICE))
    assertEquals(
        "http://username_url:password_url@example.com/owntracks/test",
        request.url.toString(),
    )
  }

  @Test
  fun `Given no auth details, the auth HTTP header is not set`() = runTest {
    val httpMessageProcessorEndpoint =
        HttpMessageProcessorEndpoint(
            messageProcessor,
            parser,
            testPreferences,
            application,
            endpointStateRepo,
            mock {},
            this,
            StandardTestDispatcher(),
        )
    val configuration = httpMessageProcessorEndpoint.getEndpointConfiguration()
    configuration.validate()
    val request = httpMessageProcessorEndpoint.getRequest(configuration, messageLocation)
    assertNotNull(request)
    assertNull(request.header(HttpMessageProcessorEndpoint.HEADER_AUTHORIZATION))
  }

  @Test(expected = ConfigurationIncompleteException::class)
  fun `Given an invalid URL, the messageProcessor throws the right exception`() = runTest {
    val urls = arrayOf("htt://example.com/owntracks/test", "tt://example", "example.com")
    for (url in urls) {
      `when`(testPreferences.url).thenReturn(url)
      val httpMessageProcessorEndpoint =
          HttpMessageProcessorEndpoint(
              messageProcessor,
              parser,
              testPreferences,
              application,
              endpointStateRepo,
              mock {},
              this,
              StandardTestDispatcher(),
          )
      httpMessageProcessorEndpoint.getEndpointConfiguration()
    }
  }

  @Test
  fun `Given a received MessageCard, when processing the message, then it is parsed with the correct topic`() =
      runTest {
        val httpMessageProcessorEndpoint =
            HttpMessageProcessorEndpoint(
                messageProcessor,
                parser,
                testPreferences,
                application,
                endpointStateRepo,
                mock {},
                this,
                StandardTestDispatcher(),
            )
        val messageCard = MessageCard().apply { trackerId = "testTrackerId" }
        httpMessageProcessorEndpoint.onMessageReceived(messageCard)
        assertEquals("owntracks/http/testTrackerId", messageCard.getContactId())
      }

  @Test
  fun `Given a received MessageLocation, when processing the message, then it is parsed with the correct topic`() =
      runTest {
        val httpMessageProcessorEndpoint =
            HttpMessageProcessorEndpoint(
                messageProcessor,
                parser,
                testPreferences,
                application,
                endpointStateRepo,
                mock {},
                this,
                StandardTestDispatcher(),
            )
        val messageLocation = MessageLocation().apply { trackerId = "testTrackerId" }
        httpMessageProcessorEndpoint.onMessageReceived(messageLocation)
        assertEquals("owntracks/http/testTrackerId", messageLocation.getContactId())
      }

  @Test
  fun `Given a received MessageCmd, when processing the message, then it is parsed with the correct topic`() =
      runTest {
        val httpMessageProcessorEndpoint =
            HttpMessageProcessorEndpoint(
                messageProcessor,
                parser,
                testPreferences,
                application,
                endpointStateRepo,
                mock {},
                this,
                StandardTestDispatcher(),
            )
        val messageCmd = MessageCmd()
        httpMessageProcessorEndpoint.onMessageReceived(messageCmd)
        assertEquals("NOKEY", messageCmd.getContactId())
      }

  @Test
  fun `Given a 200 OK response with an unparsable body, sendMessage returns success and does not fail delivery`() =
      runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("this is not valid json"))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val endpoint =
            HttpMessageProcessorEndpoint(
                messageProcessor,
                parser,
                testPreferences,
                application,
                endpointStateRepo,
                mock {},
                this,
                dispatcher,
            )
        endpoint.httpClientAndConfiguration =
            HttpMessageProcessorEndpoint.HttpClientAndConfiguration(
                OkHttpClient(),
                HttpConfiguration(mockWebServer.url("/owntracks/test").toString(), "", "", ""),
            )
        val result = endpoint.sendMessage(messageLocation)
        assertTrue(result.isSuccess)
        verify(messageProcessor, never()).onMessageDeliveryFailed(messageLocation)
      }

  @Test
  fun `Given a Recorder response, each friend's card and location are for the contact named by the location's topic`() =
      runTest {
        // As the Recorder sends friends: each card just before its location, which has a topic
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    [
                      {"_type": "card", "tid": "ab", "name": "Jane"},
                      {"_type": "location", "tid": "ab", "lat": 1.0, "lon": 2.0, "tst": 1700000000,
                       "topic": "owntracks/jane/phone"}
                    ]
                    """
                        .trimIndent(),
                ),
        )
        val endpoint =
            HttpMessageProcessorEndpoint(
                messageProcessor,
                Parser(null),
                testPreferences,
                application,
                endpointStateRepo,
                mock {},
                this,
                StandardTestDispatcher(testScheduler),
            )
        endpoint.httpClientAndConfiguration =
            HttpMessageProcessorEndpoint.HttpClientAndConfiguration(
                OkHttpClient(),
                HttpConfiguration(mockWebServer.url("/owntracks/test").toString(), "", "", ""),
            )

        assertTrue(endpoint.sendMessage(messageLocation).isSuccess)
        advanceUntilIdle()

        val received = argumentCaptor<MessageBase>()
        verify(messageProcessor, times(2)).processIncomingMessage(received.capture())
        assertEquals(
            listOf("owntracks/jane/phone", "owntracks/jane/phone"),
            received.allValues.map { it.getContactId() },
        )
      }

  @Test
  fun `Given a 200 OK response with no body, sendMessage returns success`() = runTest {
    mockWebServer.enqueue(MockResponse().setResponseCode(200))
    val dispatcher = StandardTestDispatcher(testScheduler)
    val endpoint =
        HttpMessageProcessorEndpoint(
            messageProcessor,
            parser,
            testPreferences,
            application,
            endpointStateRepo,
            mock {},
            this,
            dispatcher,
        )
    endpoint.httpClientAndConfiguration =
        HttpMessageProcessorEndpoint.HttpClientAndConfiguration(
            OkHttpClient(),
            HttpConfiguration(mockWebServer.url("/owntracks/test").toString(), "", "", ""),
        )
    val result = endpoint.sendMessage(messageLocation)
    assertTrue(result.isSuccess)
    verify(messageProcessor, never()).onMessageDeliveryFailed(messageLocation)
  }

  @Test
  fun `A deactivated endpoint does not overwrite the endpoint state`() = runTest {
    mockWebServer.enqueue(MockResponse().setResponseCode(500))
    val endpoint =
        HttpMessageProcessorEndpoint(
            messageProcessor,
            parser,
            testPreferences,
            application,
            endpointStateRepo,
            mock {},
            this,
            StandardTestDispatcher(testScheduler),
        )
    endpoint.httpClientAndConfiguration =
        HttpMessageProcessorEndpoint.HttpClientAndConfiguration(
            OkHttpClient(),
            HttpConfiguration(mockWebServer.url("/owntracks/test").toString(), "", "", ""),
        )
    endpoint.deactivate()
    endpointStateRepo.setState(EndpointState.INITIAL)

    // A send already in flight when the endpoint was replaced, failing afterwards
    endpoint.sendMessage(messageLocation)

    assertEquals(EndpointStatus(EndpointState.INITIAL), endpointStateRepo.endpointState.value)
  }
}
