package org.owntracks.android.data.history

import java.security.KeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.owntracks.android.net.CALeafCertMatchingHostnameVerifierTest
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode

class RecorderClientTest {
  private val server = MockWebServer()

  @Before fun start() = server.start()

  @After fun stop() = server.shutdown()

  private fun client(
      recorderUrl: String = "",
      mode: ConnectionMode = ConnectionMode.MQTT,
      url: String = "",
      username: String = "",
      password: String = "",
      httpClient: OkHttpClient = OkHttpClient(),
      caKeyStore: KeyStore = KeyStore.getInstance(KeyStore.getDefaultType()),
  ): RecorderClient {
    val preferences =
        mock<Preferences> {
          on { this.recorderUrl } doReturn recorderUrl
          on { this.mode } doReturn mode
          on { this.url } doReturn url
          on { this.username } doReturn username
          on { this.password } doReturn password
          on { connectionTimeoutSeconds } doReturn 5
          on { tlsClientCrt } doReturn ""
        }
    return RecorderClient(
        mock(),
        httpClient,
        preferences,
        { caKeyStore },
        Dispatchers.IO,
    )
  }

  private fun RecorderClient.get(topic: String = "owntracks/jane/phone") = runBlocking {
    getLocations(topic, FROM, FROM + 86400)
  }

  @Test
  fun `asks for the user, device and whole of the time range`() {
    server.enqueue(MockResponse().setBody("""{"data":[]}"""))
    assertEquals(
        RecorderResult.Success(emptyList()),
        client(server.url("/recorder/").toString()).get(),
    )
    val url = server.takeRequest().requestUrl!!
    assertEquals("/recorder/api/0/locations", url.encodedPath)
    assertEquals("jane", url.queryParameter("user"))
    assertEquals("phone", url.queryParameter("device"))
    // One second early, because the recorder leaves out its lower bound
    assertEquals("2026-02-28T23:59:59", url.queryParameter("from"))
    assertEquals("2026-03-02T00:00:00", url.queryParameter("to"))
  }

  @Test
  fun `finds the recorder from the endpoint in HTTP mode`() {
    server.enqueue(MockResponse().setBody("""{"data":[]}"""))
    val url = server.url("/owntracks/pub?u=me&d=mine").toString()
    client(mode = ConnectionMode.HTTP, url = url).get()
    assertEquals("/owntracks/api/0/locations", server.takeRequest().requestUrl!!.encodedPath)
  }

  @Test
  fun `accepts a self-signed certificate for another name only if it's installed as a CA`() {
    val certificate =
        HeldCertificate.Builder().addSubjectAlternativeName("recorder.example.com").build()
    server.useHttps(
        HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(),
        false,
    )
    val trusting =
        HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    val httpClient =
        OkHttpClient.Builder()
            .sslSocketFactory(trusting.sslSocketFactory(), trusting.trustManager)
            .build()
    CALeafCertMatchingHostnameVerifierTest.FakeAndroidKeyStoreProvider.setup()
    val caKeyStore = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
    val url = server.url("/").toString()
    val client = client(url, httpClient = httpClient, caKeyStore = caKeyStore)
    server.enqueue(MockResponse().setBody("""{"data":[]}"""))
    assertEquals(RecorderResult.Unreachable, client.get())
    caKeyStore.setCertificateEntry("recorder", certificate.certificate)
    assertEquals(RecorderResult.Success(emptyList()), client.get())
  }

  @Test
  fun `gives up on a response that's far too large`() {
    val size = RecorderClient.MAX_RESPONSE_BYTES.toInt() + 1
    server.enqueue(MockResponse().setBody("""{"data":[]}""".padEnd(size)))
    assertEquals(RecorderResult.NotARecorder, client(server.url("/").toString()).get())
  }

  @Test
  fun `asks nobody when there's no recorder to be found`() {
    assertEquals(RecorderResult.Unavailable, client().get())
    val webhook = server.url("/api/webhook/abc").toString()
    assertEquals(
        RecorderResult.Unavailable,
        client(mode = ConnectionMode.HTTP, url = webhook).get(),
    )
    assertEquals(
        RecorderResult.Unavailable,
        client(server.url("/").toString()).get("owntracks/http/ja"),
    )
    assertEquals(0, server.requestCount)
  }

  @Test
  fun `credentials in the recorder URL win over the connection's`() {
    repeat(3) { server.enqueue(MockResponse().setBody("""{"data":[]}""")) }
    val url = server.url("/")
    client(url.toString(), username = "me", password = "secret").get()
    assertEquals(
        Credentials.basic("me", "secret"),
        server.takeRequest().getHeader("Authorization"),
    )
    val own = url.newBuilder().username("reader").password("other").build()
    client(own.toString(), username = "me", password = "secret").get()
    assertEquals(
        Credentials.basic("reader", "other"),
        server.takeRequest().getHeader("Authorization"),
    )
    client(url.toString()).get()
    assertNull(server.takeRequest().getHeader("Authorization"))
  }

  @Test
  fun `reads points and skips ones that make no sense`() {
    server.enqueue(
        MockResponse()
            .setBody(
                """{"count":4,"data":[
                {"tst":100,"lat":48.5,"lon":2.5,"acc":12.7,"vel":30,"batt":80},
                {"tst":101,"lat":0,"lon":0},
                {"tst":102,"lat":148.5,"lon":2.5},
                {"lat":48.5,"lon":2.5}],"status":200}""",
            ),
    )
    assertEquals(
        RecorderResult.Success(
            listOf(
                HistoryPoint(100, 48.5, 2.5, accuracy = 12, velocity = 30, battery = 80),
                HistoryPoint(101, 0.0, 0.0),
            ),
        ),
        client(server.url("/").toString()).get(),
    )
  }

  @Test
  fun `says what went wrong`() {
    val client = client(server.url("/").toString())
    server.enqueue(MockResponse().setResponseCode(401))
    assertEquals(RecorderResult.HttpError(401), client.get())
    server.enqueue(MockResponse().setBody("<html>Welcome to nginx</html>"))
    assertEquals(RecorderResult.NotARecorder, client.get())
    server.shutdown()
    assertEquals(RecorderResult.Unreachable, client.get())
  }

  private companion object {
    const val FROM = 1772323200L // 2026-03-01T00:00:00Z
  }
}
