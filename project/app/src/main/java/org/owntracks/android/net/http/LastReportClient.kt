package org.owntracks.android.net.http

import android.content.Context
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.conscrypt.Conscrypt
import org.owntracks.android.di.CoroutineScopes
import org.owntracks.android.net.CALeafCertMatchingHostnameVerifier
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.support.SocketFactory
import timber.log.Timber

/** A battery level, and the time in epoch seconds of the location it was reported with. */
data class BatteryReport(val timestamp: Long, val battery: Int)

/**
 * Asks the Recorder we publish to for the last thing a contact reported.
 *
 * In HTTP mode the Recorder responds to each location with those of our contacts, but only with
 * some of what they reported: the battery level isn't there. Its API does have it.
 */
@Singleton
class LastReportClient
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
    private val preferences: Preferences,
    @param:Named("CAKeyStore") private val caKeyStore: Lazy<KeyStore>,
    @param:CoroutineScopes.IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
  /** @return null if it wasn't reported, or it isn't possible to find out */
  suspend fun getBattery(topic: String): BatteryReport? {
    val url = lastReportUrl(topic) ?: return null
    return withContext(ioDispatcher) {
      try {
        clientFor(url).newCall(request(url)).await()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        // Besides IOException, building the TLS configuration can fail in a number of ways
        Timber.w(e, "Unable to get last report from recorder")
        null
      }
    }
  }

  /** A Recorder takes locations at `/pub`, next to its API. Other endpoints don't have one. */
  private fun lastReportUrl(topic: String): HttpUrl? {
    if (preferences.mode != ConnectionMode.HTTP) return null
    val url = preferences.url.toHttpUrlOrNull() ?: return null
    val path = url.pathSegments.dropLastWhile { it.isEmpty() }
    if (path.lastOrNull() != "pub") return null
    if (topic.startsWith(HttpMessageProcessorEndpoint.HTTPTOPIC)) return null
    // Picks out the user and device the same way as the Recorder does when it stores a message
    val parts = topic.removePrefix("/").split('/')
    if (parts.size < 3 || parts[1].isEmpty() || parts[2].isEmpty()) return null
    return url.newBuilder()
        .query(null)
        .fragment(null)
        .encodedPath("/")
        .apply { path.dropLast(1).forEach(::addPathSegment) }
        .addPathSegments("api/0/last")
        .addQueryParameter("user", parts[1])
        .addQueryParameter("device", parts[2])
        .addQueryParameter("fields", "tst,batt")
        .build()
  }

  private fun request(url: HttpUrl): Request {
    val username = url.username.ifEmpty { preferences.username }
    val password = url.password.ifEmpty { preferences.password }
    return Request.Builder()
        .url(url)
        .header(
            HttpMessageProcessorEndpoint.HEADER_USERAGENT,
            HttpMessageProcessorEndpoint.USERAGENT,
        )
        .apply {
          if (username.isNotEmpty() && password.isNotEmpty()) {
            header(
                HttpMessageProcessorEndpoint.HEADER_AUTHORIZATION,
                Credentials.basic(username, password),
            )
          }
        }
        .build()
  }

  private data class ClientOptions(val https: Boolean, val clientCrt: String, val timeout: Int)

  private var client: Pair<ClientOptions, OkHttpClient>? = null

  /** Kept for as long as the settings stay the same, so that connections can be reused. */
  @Synchronized
  private fun clientFor(url: HttpUrl): OkHttpClient {
    val options =
        ClientOptions(url.isHttps, preferences.tlsClientCrt, preferences.connectionTimeoutSeconds)
    client?.let { (current, client) -> if (current == options) return client }
    return createClient(options).also { client = options to it }
  }

  private fun createClient(options: ClientOptions): OkHttpClient =
      httpClient
          .newBuilder()
          .callTimeout(options.timeout.toLong(), TimeUnit.SECONDS)
          .apply {
            // The same leniency about names on self-signed certificates as when publishing
            if (options.https) {
              hostnameVerifier(CALeafCertMatchingHostnameVerifier(caKeyStore.get()))
            }
            // Only needed to present a client certificate. The default client otherwise already
            // trusts what the rest of the app does, user-installed CAs included.
            if (options.https && options.clientCrt.isNotBlank()) {
              sslSocketFactory(
                  SocketFactory(
                      SocketFactory.SocketFactoryOptions(options.clientCrt),
                      caKeyStore.get(),
                      context,
                  ),
                  Conscrypt.getDefaultX509TrustManager(),
              )
            }
          }
          .build()

  private suspend fun Call.await(): BatteryReport? = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
          override fun onFailure(call: Call, e: IOException) {
            Timber.w(e, "Unable to reach recorder")
            continuation.resume(null)
          }

          override fun onResponse(call: Call, response: Response) {
            continuation.resume(response.use(::readResponse))
          }
        },
    )
  }

  private fun readResponse(response: Response): BatteryReport? {
    if (!response.isSuccessful) {
      Timber.w("Recorder returned HTTP ${response.code}")
      return null
    }
    return try {
      val report =
          (Json.parseToJsonElement(response.body.string()) as? JsonArray)?.singleOrNull()
              as? JsonObject
      BatteryReport(
          timestamp = report?.number("tst")?.toLong() ?: return null,
          battery = report.number("batt")?.toInt() ?: return null,
      )
    } catch (e: IOException) {
      Timber.w(e, "Recorder response was cut short")
      null
    } catch (e: SerializationException) {
      Timber.w(e, "Recorder response wasn't JSON")
      null
    }
  }

  private fun JsonObject.number(key: String): Double? = (get(key) as? JsonPrimitive)?.doubleOrNull
}
