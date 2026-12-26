package org.owntracks.android.net.http

import android.content.Context
import androidx.core.net.toUri
import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.Credentials.basic
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.conscrypt.Conscrypt
import org.owntracks.android.BuildConfig
import org.owntracks.android.data.EndpointState
import org.owntracks.android.data.EndpointStatus
import org.owntracks.android.data.repos.EndpointStateRepo
import org.owntracks.android.di.ApplicationScope
import org.owntracks.android.di.CoroutineScopes
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageBase
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.net.CALeafCertMatchingHostnameVerifier
import org.owntracks.android.net.MessageProcessorEndpoint
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.services.MessageProcessor
import org.owntracks.android.support.SocketFactory
import org.owntracks.android.support.interfaces.ConfigurationIncompleteException
import timber.log.Timber

class HttpMessageProcessorEndpoint(
    messageProcessor: MessageProcessor,
    private val parser: Parser,
    private val preferences: Preferences,
    private val applicationContext: Context,
    private val endpointStateRepo: EndpointStateRepo,
    private val caKeyStore: KeyStore,
    @param:ApplicationScope private val scope: CoroutineScope,
    @param:CoroutineScopes.IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : MessageProcessorEndpoint(messageProcessor), Preferences.OnPreferenceChangeListener {
  override val modeId: ConnectionMode = ConnectionMode.HTTP
  @Volatile internal var httpClientAndConfiguration: HttpClientAndConfiguration? = null

  override fun activate() {
    Timber.v("HTTP Activate")
    preferences.registerOnPreferenceChangedListener(this)
    try {
      httpClientAndConfiguration = setClientAndConfiguration(applicationContext, preferences)
    } catch (e: ConfigurationIncompleteException) {
      Timber.e(e)
      scope.launch { setEndpointState(EndpointState.ERROR_CONFIGURATION.withError(e)) }
    }
  }

  private fun createHttpClient(
      socketFactory: SocketFactory,
      hostnameVerifier: HostnameVerifier?,
  ): OkHttpClient =
      OkHttpClient.Builder()
          .followRedirects(true)
          .sslSocketFactory(socketFactory, Conscrypt.getDefaultX509TrustManager())
          .followSslRedirects(true)
          .connectTimeout(preferences.connectionTimeoutSeconds.toLong(), TimeUnit.SECONDS)
          .retryOnConnectionFailure(false)
          .protocols(listOf(Protocol.HTTP_1_1))
          .cache(null)
          .apply {
            if (hostnameVerifier != null) {
              this.hostnameVerifier(hostnameVerifier)
            }
          }
          .build()

  fun getRequest(configuration: HttpConfiguration, message: MessageBase): Request =
      Request.Builder()
          .url(configuration.url)
          .header(HEADER_USERAGENT, USERAGENT)
          .method(
              "POST",
              message
                  .toJson(parser)
                  .also { Timber.d("Publishing Message JSON $it") }
                  ?.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()),
          )
          .apply {
            val url = configuration.url.toHttpUrl()
            val username = url.username.ifEmpty { configuration.username }
            val password = url.password.ifEmpty { configuration.password }
            if (username.isNotEmpty() && password.isNotEmpty()) {
              header(HEADER_AUTHORIZATION, basic(username, password))
            }
            if (username.isNotEmpty()) {
              header(HEADER_USERNAME, username)
            }
            if (configuration.deviceId.isNotEmpty()) {
              header(HEADER_DEVICE, configuration.deviceId)
            }
          }
          .build()

  override suspend fun sendMessage(message: MessageBase): Result<Unit> {
    if (httpClientAndConfiguration == null) {
      return Result.failure(NotReadyException())
    }
    message.annotateFromPreferences(preferences)
    // HTTP messages carry the topic field in the body of the message, rather than MQTT which
    // simply publishes the message to that topic.
    message.setTopicVisible()

    httpClientAndConfiguration!!.run {
      setEndpointState(EndpointState.CONNECTING)
      return try {
        client.newCall(getRequest(configuration, message)).execute().use { response ->
          Timber.d("HTTP response received: $response")
          if (!response.isSuccessful) {
            val httpException = Exception("HTTP request failed. Status: ${response.code}")
            Timber.e("HTTP request failed. Status: ${response.code}")
            setEndpointState(
                EndpointState.ERROR.withMessage(
                    String.format(Locale.ROOT, "HTTP code %d", response.code),
                ),
            )
            messageProcessor.onMessageDeliveryFailed(message)
            Result.failure(OutgoingMessageSendingException(httpException))
          } else {
            try {
              val responseString = response.body.string()
              Timber.d("HTTP response body: ${responseString.take(1000)}")
              val responseStream = ByteArrayInputStream(responseString.toByteArray())
              val result = parser.fromJson(responseStream)
              // TODO apply i18n here
              scope.launch {
                setEndpointState(
                    EndpointState.IDLE.withMessage(
                        String.format(
                            Locale.ROOT,
                            "Response %d, (%d msgs received)",
                            response.code,
                            result.size,
                        ),
                    ),
                )
                result.forEach { onMessageReceived(it) }
              }
              return Result.success(Unit)
            } catch (e: Exception) {
              // The server has accepted the message, so a response body that we can't parse or
              // decrypt must not cause it to be sent again.
              Timber.w(e, "HTTP response body could not be parsed, ignoring")
              setEndpointState(
                  EndpointState.IDLE.withMessage(
                      String.format(
                          Locale.ROOT,
                          "Response %d (response not parseable)",
                          response.code,
                      ),
                  ),
              )
              return Result.success(Unit)
            }
          }
        }
      } catch (e: Exception) {
        setEndpointState(EndpointState.ERROR.withError(e))
        Timber.d(e, "Execute call failed")
        // Sometimes we get an exception just on the execute() call
        Result.failure(OutgoingMessageSendingException(e))
      }
    }
  }

  /*
  Set when this endpoint is replaced. It may still be winding down (an MQTT disconnect finishes
  asynchronously) or get late callbacks, and none of that should overwrite the state of the endpoint
  that replaced it.
   */
  @Volatile private var deactivated = false

  private suspend fun setEndpointState(status: EndpointStatus) {
    if (deactivated) {
      Timber.v("Ignoring endpoint state $status from a deactivated endpoint")
      return
    }
    endpointStateRepo.setState(status)
  }

  private suspend fun setEndpointState(state: EndpointState) =
      setEndpointState(EndpointStatus(state))

  override fun deactivate() {
    deactivated = true
    preferences.unregisterOnPreferenceChangedListener(this)
  }

  override fun onPreferenceChanged(properties: Set<String>) {
    if (preferences.mode != ConnectionMode.HTTP) {
      return
    }
    Timber.v("HTTP preferences changed: [${properties.joinToString(",")}]")
    /*
    Device ID is stored in the cached HttpConfiguration and sent as X-Limit-D. The payload topic
    is built from live preferences at send time, and deviceId is not one of the preferences that
    reload this endpoint. Without refreshing the cache, the header keeps the previous device id
    until the process restarts. The HTTP client itself does not depend on device id.
     */
    if (properties.contains(Preferences::deviceId.name)) {
      refreshCachedConfiguration()
    }
    /* In HTTP mode, the *only* preference we care about wanting to trigger an immediate reprocessing
     * of the outgoing message queue is the password. The other properties that might change the
     * likelihood of message sends succeeding (e.g. URL, username etc.) will actually trigger a
     * queue wipe and full reset, and that's handled in the [MessageProcessor].
     */
    val propertiesWeCareAbout = setOf(Preferences::password.name)

    if (propertiesWeCareAbout.intersect(properties).isNotEmpty()) {
      scope.launch(ioDispatcher) {
        try {
          httpClientAndConfiguration = setClientAndConfiguration(applicationContext, preferences)
        } catch (e: ConfigurationIncompleteException) {
          Timber.d(
              e,
              "Configuration is incomplete, not doing anything with this preference change yet",
          )
        }
        messageProcessor.notifyOutgoingMessageQueue()
      }
    }
  }

  private fun refreshCachedConfiguration() {
    val current = httpClientAndConfiguration ?: return
    try {
      httpClientAndConfiguration = current.copy(configuration = getEndpointConfiguration())
    } catch (e: ConfigurationIncompleteException) {
      Timber.d(e, "Configuration is incomplete, not updating cached HTTP device id yet")
    }
  }

  private fun setClientAndConfiguration(
      context: Context,
      preferences: Preferences,
  ): HttpClientAndConfiguration {
    Timber.v("Creating new HTTP client and configuration")
    val httpConfiguration = getEndpointConfiguration()

    val hostnameVerifier = CALeafCertMatchingHostnameVerifier()
    val socketFactory =
        httpConfiguration.getSocketFactory(
            preferences.connectionTimeoutSeconds,
            preferences.url.toUri().scheme == "https",
            preferences.tlsClientCrt,
            context,
            caKeyStore,
        )

    return HttpClientAndConfiguration(
        createHttpClient(socketFactory, hostnameVerifier),
        httpConfiguration,
    )
  }

  override fun getEndpointConfiguration(): HttpConfiguration {
    val configuration =
        HttpConfiguration(
            preferences.url,
            preferences.username,
            preferences.password,
            preferences.deviceId,
        )
    configuration.validate()
    return configuration
  }

  override fun onFinalizeMessage(message: MessageBase): MessageBase {
    // Build pseudo topic based on tid
    when (message) {
      is MessageLocation -> {
        message.topic = HTTPTOPIC + message.trackerId
      }
      is MessageCard -> {
        message.topic = HTTPTOPIC + message.trackerId
      }
      else -> {
        message.topic = "NOKEY"
      }
    }
    return message
  }

  data class HttpClientAndConfiguration(
      val client: OkHttpClient,
      val configuration: HttpConfiguration,
  )

  companion object {
    // Headers according to https://github.com/owntracks/recorder#http-mode
    const val HEADER_AUTHORIZATION = "Authorization"
    const val HEADER_USERNAME = "X-Limit-U"
    const val HEADER_DEVICE = "X-Limit-D"
    const val HEADER_USERAGENT = "User-Agent"
    const val USERAGENT = "Owntracks-Android/${BuildConfig.FLAVOR}/${BuildConfig.VERSION_CODE}"
    private const val HTTPTOPIC = "owntracks/http/"
  }
}
