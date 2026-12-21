package org.owntracks.android.support

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
import android.net.NetworkCapabilities.TRANSPORT_CELLULAR
import android.net.NetworkCapabilities.TRANSPORT_VPN
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.owntracks.android.model.messages.MessageLocation

internal class DeviceMetricsProviderTest {
  @Test
  fun `given a connectivity Service with no active network, when calling connectionType getter then a Connection Type of Offline is returned`() {
    val connectivityManager: ConnectivityManager = mock {
      on { getNetworkCapabilities(null) } doReturn (null)
    }
    val mockContext: Context = mock {
      on { getSystemService(Context.CONNECTIVITY_SERVICE) } doReturn connectivityManager
    }
    assertEquals(
        MessageLocation.ConnectionType.OFFLINE,
        DeviceMetricsProvider(mockContext).connectionType,
    )
  }

  @Test
  fun `given a connectivity Service with an active network but no capabilities, when calling connectionType getter then a Connection Type of Offline is returned`() {
    val network: Network = mock {}
    val connectivityManager: ConnectivityManager = mock {
      on { getNetworkCapabilities(network) } doReturn (null)
    }
    val mockContext: Context = mock {
      on { getSystemService(Context.CONNECTIVITY_SERVICE) } doReturn connectivityManager
    }
    assertEquals(
        MessageLocation.ConnectionType.OFFLINE,
        DeviceMetricsProvider(mockContext).connectionType,
    )
  }

  @Test
  fun `given a connectivity Service with an active network, internet capability and wifi transport, when calling connectionType getter then a Connection Type of Wifi is returned`() {
    val network: Network = mock {}
    val networkCapabilities: NetworkCapabilities = mock {
      on { hasCapability(NET_CAPABILITY_INTERNET) } doReturn (true)
      on { hasTransport(TRANSPORT_WIFI) } doReturn (true)
    }
    val connectivityManager: ConnectivityManager = mock {
      on { activeNetwork } doReturn (network)
      on { getNetworkCapabilities(network) } doReturn (networkCapabilities)
    }
    val mockContext: Context = mock {
      on { getSystemService(Context.CONNECTIVITY_SERVICE) } doReturn connectivityManager
    }
    assertEquals(
        MessageLocation.ConnectionType.WIFI,
        DeviceMetricsProvider(mockContext).connectionType,
    )
  }

  @Test
  fun `given a connectivity Service with an active network, internet capability and cellular transport, when calling connectionType getter then a Connection Type of Wifi is returned`() {
    val network: Network = mock {}
    val networkCapabilities: NetworkCapabilities = mock {
      on { hasCapability(NET_CAPABILITY_INTERNET) } doReturn (true)
      on { hasTransport(TRANSPORT_CELLULAR) } doReturn (true)
    }
    val connectivityManager: ConnectivityManager = mock {
      on { activeNetwork } doReturn (network)
      on { getNetworkCapabilities(network) } doReturn (networkCapabilities)
    }
    val mockContext: Context = mock {
      on { getSystemService(Context.CONNECTIVITY_SERVICE) } doReturn connectivityManager
    }
    assertEquals(
        MessageLocation.ConnectionType.MOBILE,
        DeviceMetricsProvider(mockContext).connectionType,
    )
  }

  @Test
  fun `given a connectivity Service with an active network but without internet capability, when calling connectionType getter then a Connection Type of Wifi is returned`() {
    val network: Network = mock {}
    val networkCapabilities: NetworkCapabilities = mock {
      on { hasCapability(NET_CAPABILITY_INTERNET) } doReturn (false)
    }
    val connectivityManager: ConnectivityManager = mock {
      on { activeNetwork } doReturn (network)
      on { getNetworkCapabilities(network) } doReturn (networkCapabilities)
    }
    val mockContext: Context = mock {
      on { getSystemService(Context.CONNECTIVITY_SERVICE) } doReturn connectivityManager
    }
    assertEquals(
        MessageLocation.ConnectionType.OFFLINE,
        DeviceMetricsProvider(mockContext).connectionType,
    )
  }

  @Test
  fun `given an active VPN with no network underneath, when calling connectionType getter then Offline is returned`() {
    assertEquals(MessageLocation.ConnectionType.OFFLINE, connectionTypeWithVpnOver())
  }

  @Test
  fun `given an active VPN over a mobile network, when calling connectionType getter then Mobile is returned`() {
    assertEquals(
        MessageLocation.ConnectionType.MOBILE,
        connectionTypeWithVpnOver(capabilities(TRANSPORT_CELLULAR)),
    )
  }

  @Test
  fun `given an active VPN with both wifi and mobile underneath, when calling connectionType getter then Wifi is returned`() {
    assertEquals(
        MessageLocation.ConnectionType.WIFI,
        connectionTypeWithVpnOver(capabilities(TRANSPORT_CELLULAR), capabilities(TRANSPORT_WIFI)),
    )
  }

  @Test
  fun `given an active VPN over a network without internet, when calling connectionType getter then Offline is returned`() {
    assertEquals(
        MessageLocation.ConnectionType.OFFLINE,
        connectionTypeWithVpnOver(capabilities(TRANSPORT_CELLULAR, internet = false)),
    )
  }

  private fun capabilities(transport: Int, internet: Boolean = true): NetworkCapabilities = mock {
    on { hasCapability(NET_CAPABILITY_INTERNET) } doReturn (internet)
    on { hasTransport(transport) } doReturn (true)
  }

  private fun connectionTypeWithVpnOver(
      vararg underlying: NetworkCapabilities,
  ): MessageLocation.ConnectionType {
    val vpn: Network = mock {}
    val vpnCapabilities = capabilities(TRANSPORT_VPN)
    val others = underlying.map { mock<Network>() to it }
    val connectivityManager: ConnectivityManager = mock {
      on { activeNetwork } doReturn (vpn)
      on { allNetworks } doReturn (arrayOf(vpn) + others.map { it.first })
      on { getNetworkCapabilities(vpn) } doReturn (vpnCapabilities)
      others.forEach { (network, caps) -> on { getNetworkCapabilities(network) } doReturn (caps) }
    }
    val mockContext: Context = mock {
      on { getSystemService(Context.CONNECTIVITY_SERVICE) } doReturn connectivityManager
    }
    return DeviceMetricsProvider(mockContext).connectionType
  }
}
