package org.owntracks.android.data.history

import android.content.Context
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.KeyStore
import java.time.Instant
import java.time.temporal.ChronoUnit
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
import org.owntracks.android.net.http.HttpMessageProcessorEndpoint
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.support.SocketFactory
import timber.log.Timber

sealed interface RecorderResult {
  data class Success(val points: List<HistoryPoint>) : RecorderResult

  /** There's no Recorder to ask, or no way to name this contact to it. */
  data object Unavailable : RecorderResult

  sealed interface Failure : RecorderResult

  data class HttpError(val code: Int) : Failure

  data object Unreachable : Failure

  /** Something answered, but not with what a Recorder says. */
  data object NotARecorder : Failure
}

/** Reads locations from the [Recorder's API](https://github.com/owntracks/recorder). */
@Singleton
class RecorderClient
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
    private val preferences: Preferences,
    @param:Named("CAKeyStore") private val caKeyStore: Lazy<KeyStore>,
    @param:CoroutineScopes.IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
  /** Fetches the points in the half-open range [[from], [until]), in epoch seconds. */
  suspend fun getLocations(topic: String, from: Long, until: Long): RecorderResult =
      get(topic, "locations") {
        // The recorder leaves out points that fall exactly on either bound
        addQueryParameter("from", formatTime(from - 1))
        addQueryParameter("to", formatTime(until))
      }

  private suspend fun get(
      topic: String,
      endpoint: String,
      parameters: HttpUrl.Builder.() -> Unit = {},
  ): RecorderResult {
    val base = baseUrl() ?: return RecorderResult.Unavailable
    val (user, device) = userAndDevice(topic) ?: return RecorderResult.Unavailable
    val url =
        base
            .newBuilder()
            .addPathSegments("api/0/$endpoint")
            .addQueryParameter("user", user)
            .addQueryParameter("device", device)
            .addQueryParameter("fields", "lat,lon,tst,acc,vel,batt")
            .apply(parameters)
            .build()
    return withContext(ioDispatcher) {
      try {
        clientFor(url).newCall(request(url)).await()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        // Besides IOException, building the TLS configuration can fail in a number of ways
        Timber.w(e, "Unable to read from recorder")
        RecorderResult.Unreachable
      }
    }
  }

  /**
   * The configured Recorder or, failing that, the one we're already publishing to in HTTP mode: a
   * Recorder takes locations at `/pub`, next to its API.
   */
  private fun baseUrl(): HttpUrl? {
    if (preferences.recorderUrl.isNotBlank()) {
      return preferences.recorderUrl
          .trim()
          .toHttpUrlOrNull()
          ?.newBuilder()
          ?.query(null)
          ?.fragment(null)
          ?.withoutTrailingSlash()
          ?.build()
    }
    if (preferences.mode != ConnectionMode.HTTP) return null
    val url = preferences.url.toHttpUrlOrNull() ?: return null
    val segments = url.pathSegments.dropLastWhile { it.isEmpty() }
    if (segments.lastOrNull() != "pub") return null
    return url.newBuilder()
        .query(null)
        .fragment(null)
        .encodedPath("/")
        .apply { segments.dropLast(1).forEach(::addPathSegment) }
        .build()
  }

  private fun HttpUrl.Builder.withoutTrailingSlash(): HttpUrl.Builder = apply {
    val segments = build().pathSegments.filter { it.isNotEmpty() }
    encodedPath("/")
    segments.forEach(::addPathSegment)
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

  private fun clientFor(url: HttpUrl): OkHttpClient =
      httpClient
          .newBuilder()
          .connectTimeout(preferences.connectionTimeoutSeconds.toLong(), TimeUnit.SECONDS)
          .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
          .apply {
            // The same leniency about names on self-signed certificates as when publishing
            if (url.isHttps) {
              hostnameVerifier(CALeafCertMatchingHostnameVerifier(caKeyStore.get()))
            }
            // Only needed to present a client certificate. The default client otherwise already
            // trusts what the rest of the app does, user-installed CAs included.
            if (url.isHttps && preferences.tlsClientCrt.isNotBlank()) {
              sslSocketFactory(
                  SocketFactory(
                      SocketFactory.SocketFactoryOptions(preferences.tlsClientCrt),
                      caKeyStore.get(),
                      context,
                  ),
                  Conscrypt.getDefaultX509TrustManager(),
              )
            }
          }
          .build()

  private suspend fun Call.await(): RecorderResult = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
          override fun onFailure(call: Call, e: IOException) {
            Timber.w(e, "Unable to reach recorder")
            continuation.resume(RecorderResult.Unreachable)
          }

          override fun onResponse(call: Call, response: Response) {
            continuation.resume(response.use(::readResponse))
          }
        },
    )
  }

  private fun readResponse(response: Response): RecorderResult {
    if (!response.isSuccessful) return RecorderResult.HttpError(response.code)
    return try {
      if (response.body.source().request(MAX_RESPONSE_BYTES + 1)) {
        Timber.w("Recorder response was too large")
        return RecorderResult.NotARecorder
      }
      parse(response.body.string())
    } catch (e: IOException) {
      Timber.w(e, "Recorder response was cut short")
      RecorderResult.Unreachable
    }
  }

  companion object {
    private const val CALL_TIMEOUT_SECONDS = 60L

    /** More than a point every second for a whole day. */
    internal const val MAX_RESPONSE_BYTES = 16L * 1024 * 1024

    /** The Recorder takes UTC times without a zone. */
    internal fun formatTime(epochSeconds: Long): String =
        Instant.ofEpochSecond(epochSeconds).truncatedTo(ChronoUnit.SECONDS).toString().trimEnd('Z')

    /** Picks out the user and device the same way as the Recorder does when it stores a message. */
    internal fun userAndDevice(topic: String): Pair<String, String>? {
      if (topic.startsWith(HttpMessageProcessorEndpoint.HTTPTOPIC)) return null
      val parts = topic.removePrefix("/").split('/')
      if (parts.size < 3 || parts[1].isEmpty() || parts[2].isEmpty()) return null
      return parts[1] to parts[2]
    }

    internal fun parse(body: String): RecorderResult {
      val data =
          try {
            (Json.parseToJsonElement(body) as? JsonObject)?.get("data") as? JsonArray
          } catch (e: SerializationException) {
            Timber.w(e, "Recorder response wasn't JSON")
            null
          } ?: return RecorderResult.NotARecorder
      return RecorderResult.Success(data.mapNotNull { (it as? JsonObject)?.toPoint() })
    }

    private fun JsonObject.toPoint(): HistoryPoint? {
      return HistoryPoint(
          timestamp = number("tst")?.toLong() ?: return null,
          latitude = number("lat")?.takeIf { it in -90.0..90.0 } ?: return null,
          longitude = number("lon")?.takeIf { it in -180.0..180.0 } ?: return null,
          accuracy = number("acc")?.toInt() ?: 0,
          velocity = number("vel")?.toInt() ?: 0,
          battery = number("batt")?.toInt(),
      )
    }

    private fun JsonObject.number(key: String): Double? = (get(key) as? JsonPrimitive)?.doubleOrNull
  }
}
