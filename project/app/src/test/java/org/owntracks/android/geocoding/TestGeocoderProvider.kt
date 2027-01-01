package org.owntracks.android.geocoding

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions
import org.owntracks.android.location.LatLng
import org.owntracks.android.preferences.InMemoryPreferencesStore
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ReverseGeocodeProvider
import org.owntracks.android.services.BackgroundService
import org.owntracks.android.test.SimpleIdlingResource

@OptIn(ExperimentalCoroutinesApi::class)
class TestGeocoderProvider {
  private val mockIdlingResource = SimpleIdlingResource("mock", true)

  @Test
  fun `Given a preference for the None Geocoder, when resolving a location via the GeocoderProvider, then the LatLng is returned`() =
      runTest {
        val mockContext: Context = mock {}
        val notificationManager: NotificationManagerCompat = mock {}
        val preferences = Preferences(InMemoryPreferencesStore(), mockIdlingResource)
        preferences.reverseGeocodeProvider = ReverseGeocodeProvider.None
        val provider =
            GeocoderProvider(
                mockContext,
                preferences,
                notificationManager,
                this,
                UnconfinedTestDispatcher(),
                OkHttpClient(),
            )
        val result = provider.resolve(LatLng(50.0, 0.0))
        advanceUntilIdle()
        assertEquals("50.0000, 0.0000", result)
      }

  @Test
  fun `Given a preference for the None Geocoder, when resolving a location with a BackgroundService via the GeocoderProvider, then the background service is notified`() =
      runTest {
        val mockContext: Context = mock {}
        val notificationManager: NotificationManagerCompat = mock {}
        val preferences = Preferences(InMemoryPreferencesStore(), mockIdlingResource)
        preferences.reverseGeocodeProvider = ReverseGeocodeProvider.None
        val provider =
            GeocoderProvider(
                mockContext,
                preferences,
                notificationManager,
                this,
                UnconfinedTestDispatcher(),
                OkHttpClient(),
            )
        val backgroundService: BackgroundService = mock {}
        val latLng = LatLng(50.0, 0.0)
        provider.resolve(latLng, backgroundService)
        advanceUntilIdle()
        verify(backgroundService, times(1)).onGeocodingProviderResult(latLng, "50.0000, 0.0000")
      }

  @Test
  fun `Given a preference for the OpenCage Geocoder, when resolving a location via the GeocoderProvider, then the LatLng is returned`() =
      runTest {
        val openCageJSON = this.javaClass.getResource("/openCage/opencageResult.json")!!.readText()
        val httpResponse =
            Response.Builder()
                .body(openCageJSON.toResponseBody("application/json".toMediaTypeOrNull()))
                .request(Request.Builder().url("https://example.com").build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("Ok")
                .build()

        val httpCall: Call = mock { on { execute() } doReturn httpResponse }
        val mockHttpClient: OkHttpClient = mock { on { newCall(any()) } doReturn httpCall }

        val mockContext: Context = mock {}
        val notificationManager: NotificationManagerCompat = mock {}
        val preferences = Preferences(InMemoryPreferencesStore(), mockIdlingResource)
        preferences.reverseGeocodeProvider = ReverseGeocodeProvider.OpenCage
        val provider =
            GeocoderProvider(
                mockContext,
                preferences,
                notificationManager,
                this,
                UnconfinedTestDispatcher(),
                mockHttpClient,
            )
        val result = provider.resolve(LatLng(50.0, 0.0))
        advanceUntilIdle()
        assertEquals("Friedrich-Ebert-Straße 7, 48153 Münster, Germany", result)
      }

  private fun openCageHttpClient(): OkHttpClient {
    val openCageJSON = this.javaClass.getResource("/openCage/opencageResult.json")!!.readText()
    val httpResponse =
        Response.Builder()
            .body(openCageJSON.toResponseBody("application/json".toMediaTypeOrNull()))
            .request(Request.Builder().url("https://example.com").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("Ok")
            .build()
    val httpCall: Call = mock { on { execute() } doReturn httpResponse }
    return mock { on { newCall(any()) } doReturn httpCall }
  }

  @Test
  fun `Given the location is not shown in the notification, when resolving a location with a BackgroundService, then no geocode request is made`() =
      runTest {
        val httpClient = openCageHttpClient()
        val notificationManager: NotificationManagerCompat = mock {}
        val preferences = Preferences(InMemoryPreferencesStore(), mockIdlingResource)
        preferences.reverseGeocodeProvider = ReverseGeocodeProvider.OpenCage
        preferences.notificationLocation = false
        val provider =
            GeocoderProvider(
                mock {},
                preferences,
                notificationManager,
                this,
                UnconfinedTestDispatcher(),
                httpClient,
            )
        val backgroundService: BackgroundService = mock {}
        val latLng = LatLng(50.0, 0.0)
        provider.resolve(latLng, backgroundService)
        advanceUntilIdle()
        verify(httpClient, never()).newCall(any())
        verify(backgroundService, times(1)).onGeocodingProviderResult(latLng, "50.0000, 0.0000")
        verifyNoInteractions(notificationManager)
        // Contacts are geocoded whatever the notification shows
        assertEquals(
            "Friedrich-Ebert-Straße 7, 48153 Münster, Germany",
            provider.resolve(latLng),
        )
      }

  @Test
  fun `Given the location is shown in the notification, when resolving a location with a BackgroundService, then the address is passed to the service`() =
      runTest {
        val httpClient = openCageHttpClient()
        val preferences = Preferences(InMemoryPreferencesStore(), mockIdlingResource)
        preferences.reverseGeocodeProvider = ReverseGeocodeProvider.OpenCage
        preferences.notificationLocation = true
        val provider =
            GeocoderProvider(
                mock {},
                preferences,
                mock {},
                this,
                UnconfinedTestDispatcher(),
                httpClient,
            )
        val backgroundService: BackgroundService = mock {}
        val latLng = LatLng(50.0, 0.0)
        provider.resolve(latLng, backgroundService)
        advanceUntilIdle()
        verify(httpClient, times(1)).newCall(any())
        verify(backgroundService, times(1))
            .onGeocodingProviderResult(latLng, "Friedrich-Ebert-Straße 7, 48153 Münster, Germany")
      }
}
