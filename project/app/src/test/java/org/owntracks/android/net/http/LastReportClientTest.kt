package org.owntracks.android.net.http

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

class LastReportClientTest {
  private val server = MockWebServer()

  @Before fun start() = server.start()

  @After fun stop() = server.shutdown()

  private fun getBattery(
      path: String = "/owntracks/pub?u=me&d=mine",
      topic: String = "owntracks/jane/phone",
      mode: ConnectionMode = ConnectionMode.HTTP,
      httpClient: OkHttpClient = OkHttpClient(),
      caKeyStore: KeyStore = KeyStore.getInstance(KeyStore.getDefaultType()),
  ): BatteryReport? {
    val endpoint = server.url(path).toString()
    val preferences =
        mock<Preferences> {
          on { this.mode } doReturn mode
          on { url } doReturn endpoint
          on { username } doReturn "me"
          on { password } doReturn "secret"
          on { connectionTimeoutSeconds } doReturn 5
          on { tlsClientCrt } doReturn ""
        }
    val client =
        LastReportClient(
            mock(),
            httpClient,
            preferences,
            { caKeyStore },
            Dispatchers.IO,
        )
    return runBlocking { client.getBattery(topic) }
  }

  @Test
  fun `asks the recorder next to the endpoint`() {
    server.enqueue(MockResponse().setBody("""[{"tst":100,"batt":80}]"""))
    assertEquals(BatteryReport(100, 80), getBattery())
    val request = server.takeRequest()
    assertEquals("/owntracks/api/0/last", request.requestUrl!!.encodedPath)
    assertEquals("jane", request.requestUrl!!.queryParameter("user"))
    assertEquals("phone", request.requestUrl!!.queryParameter("device"))
    assertNull(request.requestUrl!!.queryParameter("u"))
    assertEquals(Credentials.basic("me", "secret"), request.getHeader("Authorization"))
  }

  @Test
  fun `asks nobody when there's no recorder, or no real topic`() {
    assertNull(getBattery(path = "/api/webhook/abc"))
    assertNull(getBattery(mode = ConnectionMode.MQTT))
    assertNull(getBattery(topic = "owntracks/http/ja"))
    assertEquals(0, server.requestCount)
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
    server.enqueue(MockResponse().setBody("""[{"tst":100,"batt":80}]"""))
    assertNull(getBattery(httpClient = httpClient, caKeyStore = caKeyStore))
    caKeyStore.setCertificateEntry("recorder", certificate.certificate)
    assertEquals(
        BatteryReport(100, 80),
        getBattery(httpClient = httpClient, caKeyStore = caKeyStore),
    )
  }

  @Test
  fun `no answer is no battery level`() {
    listOf("[]", """[{"tst":100}]""", "<html>").forEach {
      server.enqueue(MockResponse().setBody(it))
      assertNull(getBattery())
    }
    server.enqueue(MockResponse().setResponseCode(401))
    assertNull(getBattery())
  }
}
