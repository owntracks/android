package org.owntracks.android.net

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import org.owntracks.android.model.messages.MessageStatus
import timber.log.Timber

@Singleton
class WifiInfoProvider @Inject constructor(@ApplicationContext context: Context) {
  @SuppressLint("WifiManagerPotentialLeak")
  private val wifiManager: WifiManager =
      context.getSystemService(Context.WIFI_SERVICE) as WifiManager

  private val connectivityManager: ConnectivityManager? =
      context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager?

  private data class WifiDetails(val ssid: String?, val bssid: String)

  /** Currently connected Wi-Fi networks, as reported by the network callback (API 31+). */
  private val wifiNetworks = ConcurrentHashMap<Network, WifiDetails>()

  init {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && connectivityManager != null) {
      // Track Wi-Fi networks directly rather than the default network: when a VPN is active the
      // default network is the VPN, whose transportInfo is a VpnTransportInfo and not a WifiInfo,
      // even though its capabilities still report TRANSPORT_WIFI as the underlying transport.
      connectivityManager.registerNetworkCallback(
          NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
          object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
              val wifiInfo = networkCapabilities.transportInfo as? WifiInfo
              Timber.d(
                  "Wi-Fi capabilities changed for $network: ssid=${wifiInfo?.ssid} bssid=${wifiInfo?.bssid}",
              )
              val details = wifiInfo?.toWifiDetails()
              if (details != null) {
                wifiNetworks[network] = details
              } else {
                wifiNetworks.remove(network)
              }
            }

            override fun onLost(network: Network) {
              Timber.d("Wi-Fi network lost: $network")
              wifiNetworks.remove(network)
            }
          },
      )
    }
  }

  private fun currentWifiDetails(): WifiDetails? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val fromCallback =
          connectivityManager?.activeNetwork?.let { wifiNetworks[it] }
              ?: wifiNetworks.values.firstOrNull()
      if (fromCallback != null) return fromCallback
    }
    // Pre-S, or the callback hasn't (yet) delivered unredacted info. The deprecated API still
    // returns location-sensitive fields to apps holding fine location permission.
    @Suppress("DEPRECATION")
    return wifiManager.connectionInfo?.toWifiDetails()
  }

  fun getBSSID(): String? = currentWifiDetails()?.bssid

  fun getSSID(): String? = currentWifiDetails()?.ssid

  fun isConnected(): Boolean = currentWifiDetails() != null

  fun isWiFiEnabled(): Int =
      if (wifiManager.isWifiEnabled) {
        MessageStatus.STATUS_WIFI_ENABLED
      } else {
        MessageStatus.STATUS_WIFI_DISABLED
      }

  companion object {
    /** Placeholder BSSID Android returns when location-sensitive fields are redacted */
    private const val REDACTED_BSSID = "02:00:00:00:00:00"

    /** Same as [WifiManager.UNKNOWN_SSID], which is only exposed from API 30 */
    private const val UNKNOWN_SSID = "<unknown ssid>"

    /** Returns null if not connected or if Android redacted the BSSID */
    private fun WifiInfo.toWifiDetails(): WifiDetails? {
      val bssid = bssid?.takeUnless { it == REDACTED_BSSID } ?: return null
      val ssid = ssid?.takeUnless { it == UNKNOWN_SSID }?.let { getUnquotedSSID() }
      return WifiDetails(ssid, bssid)
    }
  }
}

fun WifiInfo.getUnquotedSSID(): String = this.ssid.replace(Regex("^\"(.*)\"$"), "$1")
